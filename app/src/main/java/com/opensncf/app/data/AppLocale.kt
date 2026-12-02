package com.opensncf.app.data

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Язык приложения: как в системе или выбранный вручную (en / ru / fr).
 * Работает на всех версиях Android: Activity оборачивает свой контекст через [wrap],
 * а виджет и фоновые задачи берут тексты через [Txt].
 */
object AppLocale {
    const val SYSTEM = ""
    val SUPPORTED = listOf("en", "ru", "fr")

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("locale", Context.MODE_PRIVATE)

    /** "" = как в системе, иначе код языка. */
    fun get(context: Context): String = prefs(context).getString("lang", SYSTEM) ?: SYSTEM

    fun set(context: Context, tag: String) {
        prefs(context).edit().putString("lang", tag).commit()
        Txt.reset()
    }

    /** Фактический язык интерфейса (для выбранного вручную или системного). */
    fun locale(context: Context): Locale {
        val tag = get(context)
        if (tag.isNotEmpty()) return Locale.forLanguageTag(tag)
        val sys = Resources.getSystem().configuration.locales[0]
        return if (sys.language in SUPPORTED) sys else Locale.ENGLISH
    }

    /** Контекст с выбранным языком (для Activity.attachBaseContext). */
    fun wrap(base: Context): Context {
        val tag = get(base)
        if (tag.isEmpty()) return base
        val cfg = Configuration(base.resources.configuration)
        cfg.setLocale(Locale.forLanguageTag(tag))
        return base.createConfigurationContext(cfg)
    }
}

/** Тексты вне экранов (виджет, фоновые задачи, сообщения об ошибках) на языке приложения. */
object Txt {
    private lateinit var app: Context

    private class Cache(val tag: String, val context: Context, val locale: Locale)
    @Volatile private var cached: Cache? = null

    fun init(context: Context) {
        app = context.applicationContext
    }

    /** Сбросить после смены языка (и при смене языка системы — см. OpenSncfApp). */
    fun reset() {
        cached = null
    }

    private fun cache(): Cache {
        cached?.let { return it }
        val tag = AppLocale.get(app)
        return Cache(tag, AppLocale.wrap(app), AppLocale.locale(app)).also { cached = it }
    }

    fun s(@StringRes id: Int, vararg args: Any): String {
        val c = cache().context
        return if (args.isEmpty()) c.getString(id) else c.getString(id, *args)
    }

    val locale: Locale get() = cache().locale
}
