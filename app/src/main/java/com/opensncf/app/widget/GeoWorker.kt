package com.opensncf.app.widget

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.opensncf.app.data.Journey
import com.opensncf.app.data.Locator
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.catching
import java.util.concurrent.TimeUnit

/**
 * Авто-режим:
 *  - у каждого ближайшего поезда своя проверка «прибытие + 2 мин»: где ты, и если у другого
 *    вокзала маршрута, маршрут разворачивается. Не зависит от виджета и будильников;
 *  - раз в 20 минут запасная проверка, но только когда ни в одну сторону не идёт поездка.
 */
object GeoScheduler {
    private const val PERIODIC = "geo_periodic"
    private const val ARRIVAL_PREFIX = "geo_after_"
    private const val ARRIVAL_TAG = "geo_after"
    const val KEY_NOT_BEFORE = "not_before"

    /** Проверки ставим для поездов, отправляющихся в ближайшие полтора часа. */
    private const val PLAN_AHEAD_MS = 90 * 60_000L
    private const val AFTER_ARRIVAL_MS = 2 * 60_000L
    /** Сколько поездов вперёд получают проверку (меньше запросов GPS). */
    private const val MAX_PLANNED = 2
    /** Не проверять место чаще, чем раз в столько (поезда идут плотно, а место за минуты не меняется). */
    const val MIN_INTERVAL_MS = 8 * 60_000L

    fun apply(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (Prefs(context).autoGeo) {
            wm.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<GeoWorker>(20, TimeUnit.MINUTES).build(),
            )
            TrainRepository.cached(context)?.let { scheduleArrivals(context, it.journeys) }
        } else {
            wm.cancelUniqueWork(PERIODIC)
            wm.cancelAllWorkByTag(ARRIVAL_TAG)
        }
    }

    /**
     * Поставить проверку на прибытие каждого ближайшего поезда.
     * Имя работы по плановому отправлению: при задержке время проверки просто сдвигается (REPLACE),
     * а проверки разных поездов друг друга не отменяют.
     */
    fun scheduleArrivals(context: Context, journeys: List<Journey>) {
        if (!Prefs(context).autoGeo) return
        val wm = WorkManager.getInstance(context)
        val now = System.currentTimeMillis()
        journeys
            .filter { !it.cancelled && it.arrival + AFTER_ARRIVAL_MS > now && it.departure < now + PLAN_AHEAD_MS }
            .sortedBy { it.departure }
            .take(MAX_PLANNED) // после следующих поездов проверки переставятся при обновлении
            .forEach { j ->
                val at = j.arrival + AFTER_ARRIVAL_MS
                wm.enqueueUniqueWork(
                    ARRIVAL_PREFIX + j.baseDeparture,
                    ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<GeoWorker>()
                        .setInitialDelay((at - now).coerceAtLeast(0), TimeUnit.MILLISECONDS)
                        .setInputData(workDataOf(KEY_NOT_BEFORE to at))
                        .addTag(ARRIVAL_TAG)
                        .build(),
                )
            }
    }
}

class GeoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = Prefs(ctx)
        if (!prefs.autoGeo || !prefs.isConfigured || !Locator.hasPermission(ctx) || !Locator.hasBackground(ctx)) {
            return Result.success()
        }
        val notBefore = inputData.getLong(GeoScheduler.KEY_NOT_BEFORE, 0L)
        val afterArrival = notBefore > 0
        if (afterArrival && System.currentTimeMillis() < notBefore) {
            return Result.retry() // поезд ещё не прибыл — рано
        }
        // Запасная проверка не трогает маршрут, пока идёт поездка в любую сторону
        if (!afterArrival && catching { TrainRepository.inTripEitherWay(ctx) }.getOrDefault(true)) {
            return Result.success()
        }

        // Запасная проверка: если место недавно уже проверяли, GPS лишний раз не включаем
        // (проверку после прибытия не пропускаем — она главная)
        val now = System.currentTimeMillis()
        if (!afterArrival && now - prefs.lastGeoCheckAt < GeoScheduler.MIN_INTERVAL_MS) return Result.success()
        prefs.lastGeoCheckAt = now

        val res = catching { TrainRepository.locateAndApply(ctx, explicit = false) }.getOrNull()
        if (res is TrainRepository.LocateResult.Changed) {
            WidgetUpdater.renderAll(ctx)
            catching { TrainRepository.refreshHome(ctx) }
        }
        return Result.success()
    }
}
