package com.opensncf.app.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class CachedJourneys(val routeKey: String, val fetchedAt: Long, val journeys: List<Journey>)

/** Простое хранилище настроек и кэша расписания (SharedPreferences). */
class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("opensncf", Context.MODE_PRIVATE)

    /** Откуда (текущее направление). */
    var from: Station?
        get() = readStation("home_from")
        set(v) { writeStation("home_from", v); v?.let(::remember) }

    /** Куда (текущее направление). */
    var to: Station?
        get() = readStation("home_to")
        set(v) { writeStation("home_to", v); v?.let(::remember) }

    /** Недавние вокзалы — быстрый выбор и «мои места» для авто-режима по GPS. */
    val recents: List<Station>
        get() = runCatching {
            val arr = JSONArray(sp.getString("recents", "[]"))
            (0 until arr.length()).map { Station.fromJson(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())

    /** Авто-режим: сам определять по геолокации, откуда ты едешь. */
    var autoGeo: Boolean
        get() = sp.getBoolean("auto_geo", false)
        set(v) = sp.edit().putBoolean("auto_geo", v).apply()

    /** Виджету можно качать платформы (~14 МБ) через мобильный интернет. */
    var platformsOnMobile: Boolean
        get() = sp.getBoolean("platforms_mobile", false)
        set(v) = sp.edit().putBoolean("platforms_mobile", v).apply()

    /** Мастер первого запуска пройден. */
    var onboardingDone: Boolean
        get() = sp.getBoolean("onboarding_done", false)
        set(v) = sp.edit().putBoolean("onboarding_done", v).apply()

    /** Шаг мастера (чтобы после смены языка и перезапуска экрана вернуться туда же). */
    var onboardingStep: Int
        get() = sp.getInt("onboarding_step", 0)
        set(v) = sp.edit().putInt("onboarding_step", v).apply()

    /** Предупреждения, которые пользователь скрыл крестиком. */
    var dismissedIssues: Set<String>
        get() = sp.getStringSet("dismissed_issues", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("dismissed_issues", v).apply()

    var lastError: String?
        get() = sp.getString("last_error", null)
        set(v) = sp.edit().putString("last_error", v).putLong("last_error_at", System.currentTimeMillis()).apply()

    /** Ошибка, только если она свежая: через несколько часов «Нет соединения» уже неправда. */
    val recentError: String?
        get() = lastError?.takeIf { System.currentTimeMillis() - sp.getLong("last_error_at", 0L) < 30 * 60_000L }

    val isConfigured: Boolean
        get() = from != null && to != null

    /** Обновить вокзал (например, дописать координаты), не трогая список недавних. */
    fun setFromSilently(s: Station) = writeStation("home_from", s)
    fun setToSilently(s: Station) = writeStation("home_to", s)

    fun swap() {
        val a = from
        val b = to
        writeStation("home_from", b)
        writeStation("home_to", a)
    }

    private fun remember(s: Station) {
        val list = (listOf(s) + recents.filter { it.id != s.id }).take(8)
        sp.edit().putString("recents", JSONArray(list.map { it.toJson() }).toString()).apply()
    }

    fun saveCache(routeKey: String, fetchedAt: Long, journeys: List<Journey>) {
        val o = JSONObject()
            .put("route", routeKey)
            .put("at", fetchedAt)
            .put("j", JSONArray(journeys.map { it.toJson() }))
        sp.edit().putString("cache", o.toString()).commit()
    }

    fun readCache(): CachedJourneys? = runCatching {
        val o = JSONObject(sp.getString("cache", null) ?: return null)
        val arr = o.getJSONArray("j")
        CachedJourneys(
            routeKey = o.getString("route"),
            fetchedAt = o.getLong("at"),
            journeys = (0 until arr.length()).map { Journey.fromJson(arr.getJSONObject(it)) },
        )
    }.getOrNull()

    /** Когда в последний раз проверяли место по GPS в фоне (чтобы не дёргать GPS слишком часто). */
    var lastGeoCheckAt: Long
        get() = sp.getLong("last_geo_check", 0L)
        set(v) = sp.edit().putLong("last_geo_check", v).apply()

    /**
     * Плановые поезда обратного направления (отправление, прибытие) — для проверки «в пути»
     * без чтения индекса расписания в фоне.
     */
    fun saveReverse(routeKey: String, trips: List<Pair<Long, Long>>) {
        val arr = JSONArray()
        for ((d, a) in trips) arr.put(JSONArray().put(d).put(a))
        sp.edit().putString("reverse", JSONObject().put("route", routeKey).put("t", arr).toString()).apply()
    }

    fun readReverse(routeKey: String): List<Pair<Long, Long>>? = runCatching {
        val o = JSONObject(sp.getString("reverse", null) ?: return null)
        if (o.getString("route") != routeKey) return null
        val arr = o.getJSONArray("t")
        (0 until arr.length()).map { arr.getJSONArray(it).let { p -> p.getLong(0) to p.getLong(1) } }
    }.getOrNull()

    fun clearCache() {
        sp.edit().remove("cache").remove("last_error").commit()
    }

    private fun readStation(key: String): Station? =
        sp.getString(key, null)?.let { runCatching { Station.fromJson(JSONObject(it)) }.getOrNull() }

    private fun writeStation(key: String, s: Station?) {
        sp.edit().apply { if (s == null) remove(key) else putString(key, s.toJson().toString()) }.commit()
    }
}
