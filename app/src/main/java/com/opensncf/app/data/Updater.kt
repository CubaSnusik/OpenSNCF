package com.opensncf.app.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import com.opensncf.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Обновление приложения из релизов GitHub.
 *
 * Как выпустить обновление: поднять versionCode/versionName в app/build.gradle.kts,
 * собрать release-APK и создать на GitHub релиз с тегом "v<versionName>" (например v2.2),
 * приложив к нему .apk-файл.
 */
object Updater {
    private const val REPO = "CubaSnusik/OpenSNCF"
    private const val API_LATEST = "https://api.github.com/repos/$REPO/releases/latest"
    private const val CHECK_EVERY_MS = 6 * 3_600_000L // GitHub без токена: 60 запросов в час на IP

    data class Release(val version: String, val notes: String, val apkUrl: String, val size: Long) {
        fun toJson(): JSONObject = JSONObject()
            .put("version", version).put("notes", notes).put("url", apkUrl).put("size", size)

        companion object {
            fun fromJson(o: JSONObject) = Release(
                o.getString("version"), o.optString("notes"), o.getString("url"), o.optLong("size"),
            )
        }
    }

    val currentVersion: String get() = BuildConfig.VERSION_NAME

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("updater", Context.MODE_PRIVATE)

    /** Последний найденный релиз новее установленной версии (без сети). */
    fun cached(context: Context): Release? {
        val json = prefs(context).getString("release", null) ?: return null
        return runCatching { Release.fromJson(JSONObject(json)) }.getOrNull()
            ?.takeIf { isNewer(it.version, currentVersion) }
    }

    /**
     * Спросить GitHub о последнем релизе.
     * @param force проверить сейчас, не дожидаясь 6 часов (кнопка «Проверить обновления»)
     * @return релиз новее установленного или null
     */
    suspend fun check(context: Context, force: Boolean = false): Release? = withContext(Dispatchers.IO) {
        val p = prefs(context)
        val now = System.currentTimeMillis()
        if (!force && now - p.getLong("checked_at", 0L) < CHECK_EVERY_MS) return@withContext cached(context)

        val c = URL(API_LATEST).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 20_000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "OpenSNCF-Android")
            val code = c.responseCode
            if (code == 404) { // релизов ещё нет
                p.edit().putLong("checked_at", now).remove("release").apply()
                return@withContext null
            }
            if (code !in 200..299) throw IOException("GitHub ответил $code")
            val o = JSONObject(c.inputStream.bufferedReader().use { it.readText() })

            val version = o.optString("tag_name").removePrefix("v").removePrefix("V")
            val assets = o.optJSONArray("assets")
            val apk = assets?.let { arr ->
                (0 until arr.length()).map { arr.getJSONObject(it) }
                    .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) }
            }
            val release = if (version.isNotEmpty() && apk != null) {
                Release(
                    version = version,
                    notes = o.optString("body").trim(),
                    apkUrl = apk.getString("browser_download_url"),
                    size = apk.optLong("size"),
                )
            } else null

            p.edit().putLong("checked_at", now).apply {
                if (release != null) putString("release", release.toJson().toString()) else remove("release")
            }.apply()
            release?.takeIf { isNewer(it.version, currentVersion) }
        } finally {
            c.disconnect()
        }
    }

    /** Скачать APK релиза в кэш. [onProgress] от 0 до 1 (или -1, если размер неизвестен). */
    suspend fun download(context: Context, release: Release, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() } // старые загрузки не копим
            val file = File(dir, "OpenSNCF-${release.version}.apk")

            val c = URL(release.apkUrl).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.instanceFollowRedirects = true // GitHub отдаёт файл через редирект
                c.setRequestProperty("User-Agent", "OpenSNCF-Android")
                if (c.responseCode !in 200..299) throw IOException("Не удалось скачать: HTTP ${c.responseCode}")
                val total = c.contentLengthLong.takeIf { it > 0 } ?: release.size
                c.inputStream.use { input ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(1 shl 16)
                        var done = 0L
                        var lastReport = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (done - lastReport > 64 * 1024) {
                                lastReport = done
                                withContext(Dispatchers.Main) { onProgress(if (total > 0) done.toFloat() / total else -1f) }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                file.delete()
                throw e
            } finally {
                c.disconnect()
            }
            verify(context, file, release)
            file
        }

    /**
     * Проверка до установки: это наше приложение, версия та, что заявлена,
     * и подписано тем же ключом (иначе Android всё равно откажет, но с непонятной ошибкой).
     */
    private fun verify(context: Context, file: File, release: Release) {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES else 0
        val apk: PackageInfo = pm.getPackageArchiveInfo(file.path, flags)
            ?: fail(file, "Скачанный файл повреждён")
        if (apk.packageName != context.packageName) fail(file, "Это APK другого приложения")
        if (apk.versionName != release.version) {
            fail(file, "Версия в файле (${apk.versionName}) не совпадает с релизом (${release.version})")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val installed = pm.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            val a = installed.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
            val b = apk.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
            if (a != null && b != null && a != b) {
                fail(
                    file,
                    "Эта версия подписана новым ключом, поверх старой её не поставить. " +
                        "Удалите приложение и установите заново со страницы github.com/$REPO/releases",
                )
            }
        }
    }

    private fun fail(file: File, message: String): Nothing {
        file.delete()
        throw IOException(message)
    }

    /** Разрешено ли приложению ставить APK (системная настройка «Установка неизвестных приложений»). */
    fun canInstall(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /** Открыть системный экран установки. */
    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    /** "2.10" > "2.9", "2.1.1" > "2.1". Нечисловые части игнорируются. */
    fun isNewer(candidate: String, current: String): Boolean {
        val a = candidate.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val b = current.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }
}
