package com.opensncf.app.data

import android.content.Context
import android.net.ConnectivityManager
import com.opensncf.app.R
import com.opensncf.app.widget.GeoScheduler
import com.opensncf.app.widget.WidgetUpdater
import java.time.LocalDateTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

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
     * Идёт ли сейчас поездка в любую сторону маршрута. Текущее направление — по кэшу
     * (с задержками), обратное — по локальному расписанию (без сети) с запасом 5 минут
     * на возможную задержку. Нужно, чтобы запасная GPS-проверка не развернула маршрут
     * посреди поездки, когда человек едет «против» текущего направления.
     */
    suspend fun inTripEitherWay(context: Context): Boolean {
        val now = System.currentTimeMillis()
        if (inTrip(context, now)) return true
        val route = homeRoute(Prefs(context)) ?: return false
        val idx = Timetable.index(context)
        val back = idx.stationOf(route.second.id) ?: return false
        val forth = idx.stationOf(route.first.id) ?: return false
        return idx.direct(back, forth, now - 3 * 3_600_000L, now + 60_000L).any { h ->
            val arr = idx.dayBase(h.day) + idx.evArr[h.evB] * 1000L
            now < arr + 5 * 60_000L
        }
    }

    /**
     * Загрузить свежее расписание, сохранить в кэш и перерисовать виджеты.
     *
     * Сначала отдаём список без ожидания платформ ([onFirst]), потом, если нужно и можно,
     * качаем ленту платформ (~14 МБ) и пересобираем список уже с ними.
     * @param forcePlatforms пользователь сам попросил платформу (кнопка), качаем даже по мобильной сети
     */
    suspend fun refreshHome(
        context: Context,
        forcePlatforms: Boolean = false,
        onFirst: ((List<Journey>) -> Unit)? = null,
    ): List<Journey> {
        val prefs = Prefs(context)
        val route = homeRoute(prefs) ?: throw ApiException(Txt.s(R.string.err_no_route))

        suspend fun query() = Timetable.journeys(
            context = context,
            fromId = route.first.id,
            toId = route.second.id,
            at = LocalDateTime.now(Fmt.PARIS),
            count = 8,
        )

        // Запись на диск, виджет и планирование — в фоне, чтобы не дёргать анимации
        suspend fun save(list: List<Journey>) = withContext(Dispatchers.IO) {
            // Пока грузили, маршрут могли поменять: тогда результат не сохраняем
            if (homeRoute(prefs) == route) {
                prefs.saveCache(routeKey(route), System.currentTimeMillis(), list)
                prefs.lastError = null
                WidgetUpdater.renderAll(context)
                // Авто-режим: проверить место после прибытия каждого ближайшего поезда
                GeoScheduler.scheduleArrivals(context, list)
            }
        }

        var list = query()
        save(list)
        onFirst?.invoke(list)

        if (Timetable.platformsWanted(list) && (forcePlatforms || platformsAutoAllowed(context))) {
            if (Timetable.fetchPlatforms()) {
                list = query()
                save(list)
            }
        }
        return list
    }

    /** Ленту платформ (~14 МБ) можно качать без спроса: Wi-Fi или включено в настройках. */
    fun platformsAutoAllowed(context: Context): Boolean =
        Prefs(context).platformsOnMobile || isUnmetered(context)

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
     *
     * Авто-режим (explicit = false) только разворачивает текущий маршрут: выбирает между его
     * двумя вокзалами и никогда не подставляет третий (иначе старый «недавний» вокзал мог
     * испортить маршрут).
     * Кнопка «Я здесь» (explicit = true) смотрит ещё и недавние вокзалы, а если своих рядом
     * нет, берёт ближайший любой.
     */
    suspend fun locateAndApply(context: Context, explicit: Boolean): LocateResult {
        if (!Locator.hasPermission(context)) return LocateResult.NoPermission
        val loc = Locator.current(context) ?: return LocateResult.NoLocation
        val idx = Timetable.index(context)
        val prefs = Prefs(context)

        val routeStations = listOfNotNull(prefs.from, prefs.to)
        val mine = (if (explicit) routeStations + prefs.recents else routeStations).distinctBy { it.id }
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
