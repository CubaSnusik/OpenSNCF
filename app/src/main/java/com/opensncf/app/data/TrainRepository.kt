package com.opensncf.app.data

import android.content.Context
import android.net.ConnectivityManager
import com.opensncf.app.widget.WidgetUpdater
import java.time.LocalDateTime

/** Общая логика «моего маршрута» для приложения и виджета. */
object TrainRepository {

    /** «Свои» вокзалы ближе этого расстояния считаются местом, где ты сейчас. */
    private const val MY_PLACE_RADIUS_M = 3_000.0

    fun homeRoute(prefs: Prefs): Pair<Station, Station>? {
        val a = prefs.from ?: return null
        val b = prefs.to ?: return null
        return a to b
    }

    private fun routeKey(r: Pair<Station, Station>) = "${r.first.id}|${r.second.id}"

    /** Кэш, только если он относится к текущему маршруту. */
    fun cached(context: Context): CachedJourneys? {
        val prefs = Prefs(context)
        val route = homeRoute(prefs) ?: return null
        return prefs.readCache()?.takeIf { it.routeKey == routeKey(route) }
    }

    /** Поезда, которые ещё не уехали. */
    fun upcoming(list: List<Journey>, now: Long): List<Journey> =
        list.filter { it.departure > now }.sortedBy { it.departure }

    /**
     * Главный поезд = первый неотменённый. Отменённые перед ним показываем отдельно
     * («поезд 12:34 отменён — вот следующий»).
     */
    class NextPick(val main: Journey?, val cancelledBefore: List<Journey>, val later: List<Journey>)

    fun pickNext(upcoming: List<Journey>): NextPick {
        val i = upcoming.indexOfFirst { !it.cancelled }
        if (i < 0) return NextPick(null, upcoming, emptyList())
        return NextPick(upcoming[i], upcoming.take(i), upcoming.drop(i + 1))
    }

    /**
     * Сейчас идёт поездка (между отправлением и прибытием одного из поездов маршрута)?
     * В это время место по GPS не проверяем: человек ещё в пути, а не у вокзала.
     */
    fun inTrip(context: Context, now: Long = System.currentTimeMillis()): Boolean =
        cached(context)?.journeys?.any { !it.cancelled && now >= it.departure - 60_000L && now < it.arrival + 60_000L } == true

    /**
     * Загрузить свежее расписание, сохранить в кэш и перерисовать виджеты.
     * @param foreground true — приложение открыто: платформы грузим всегда;
     * в фоне — только по Wi-Fi или если разрешено в настройках (лента ~14 МБ).
     */
    suspend fun refreshHome(context: Context, foreground: Boolean = true): List<Journey> {
        val prefs = Prefs(context)
        val route = homeRoute(prefs) ?: throw ApiException("Маршрут не настроен")
        val list = Timetable.journeys(
            context = context,
            fromId = route.first.id,
            toId = route.second.id,
            at = LocalDateTime.now(Fmt.PARIS),
            count = 8,
            withPlatforms = foreground || prefs.platformsOnMobile || isUnmetered(context),
        )
        // Пока грузили, маршрут могли поменять — тогда результат не сохраняем.
        if (homeRoute(prefs) == route) {
            prefs.saveCache(routeKey(route), System.currentTimeMillis(), list)
            prefs.lastError = null
            WidgetUpdater.renderAll(context)
        }
        return list
    }

    private fun isUnmetered(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        return !cm.isActiveNetworkMetered
    }

    sealed class LocateResult {
        data class Changed(val from: Station) : LocateResult()
        data class Same(val from: Station) : LocateResult()
        object NoPermission : LocateResult()
        object NoLocation : LocateResult()
        object FarFromMyPlaces : LocateResult()
    }

    /** Ближайший вокзал по GPS (для диалога выбора). */
    suspend fun nearestStation(context: Context): Pair<Station, Double>? {
        val loc = Locator.current(context) ?: return null
        val idx = Timetable.index(context)
        val (i, d) = idx.nearest(loc.latitude, loc.longitude) ?: return null
        return Station(idx.stationCode[i], idx.stationName[i]) to d
    }

    /**
     * Определить, где ты, и поставить этот вокзал в «Откуда».
     * Сначала ищем среди своих вокзалов (маршрут + недавние) в радиусе 3 км:
     * в городе рядом может быть несколько станций, а ездишь ты со «своей».
     * @param explicit true — пользователь сам нажал 📍: если своих рядом нет, берём ближайший любой.
     */
    suspend fun locateAndApply(context: Context, explicit: Boolean): LocateResult {
        if (!Locator.hasPermission(context)) return LocateResult.NoPermission
        val loc = Locator.current(context) ?: return LocateResult.NoLocation
        val idx = Timetable.index(context)
        val prefs = Prefs(context)

        val mine = (listOfNotNull(prefs.from, prefs.to) + prefs.recents).distinctBy { it.id }
        val nearMine = mine.mapNotNull { s ->
            idx.stationOf(s.id)?.takeIf { idx.hasCoords(it) }?.let { i -> s to idx.distanceTo(i, loc.latitude, loc.longitude) }
        }.minByOrNull { it.second }

        val chosen: Station = when {
            nearMine != null && nearMine.second <= MY_PLACE_RADIUS_M -> nearMine.first
            explicit -> idx.nearest(loc.latitude, loc.longitude)
                ?.let { (i, _) -> Station(idx.stationCode[i], idx.stationName[i]) }
                ?: return LocateResult.NoLocation
            else -> return LocateResult.FarFromMyPlaces
        }

        val from = prefs.from
        val to = prefs.to
        return when (chosen.id) {
            from?.id -> LocateResult.Same(chosen)
            to?.id -> {
                prefs.swap()   // ты у пункта назначения — едем обратно
                LocateResult.Changed(chosen)
            }
            else -> {
                prefs.from = chosen
                if (to == null && from != null) prefs.to = from
                LocateResult.Changed(chosen)
            }
        }
    }
}
