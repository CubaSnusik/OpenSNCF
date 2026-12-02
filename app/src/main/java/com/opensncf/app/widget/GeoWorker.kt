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
import com.opensncf.app.data.Locator
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.catching
import java.util.concurrent.TimeUnit

/**
 * Авто-режим:
 *  - после ПРИБЫТИЯ поезда (+2 мин) смотрим, где ты, и разворачиваем маршрут;
 *  - раз в 20 минут — то же самое, но только если ты сейчас не в пути.
 */
object GeoScheduler {
    private const val PERIODIC = "geo_periodic"
    private const val AFTER_TRIP = "geo_after_trip"
    const val KEY_NOT_BEFORE = "not_before"

    fun apply(context: Context) {
        val wm = WorkManager.getInstance(context)
        if (Prefs(context).autoGeo) {
            wm.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<GeoWorker>(20, TimeUnit.MINUTES).build(),
            )
        } else {
            wm.cancelUniqueWork(PERIODIC)
            wm.cancelUniqueWork(AFTER_TRIP)
        }
    }

    /** Проверить место через 2 минуты после прибытия поезда (не раньше!). */
    fun afterTrip(context: Context, arrivalMs: Long) {
        if (!Prefs(context).autoGeo) return
        val at = arrivalMs + 2 * 60_000L
        val delay = (at - System.currentTimeMillis()).coerceAtLeast(0)
        WorkManager.getInstance(context).enqueueUniqueWork(
            AFTER_TRIP,
            // APPEND_OR_REPLACE: проверка для предыдущего поезда не отменяется проверкой для следующего
            ExistingWorkPolicy.APPEND_OR_REPLACE,
            OneTimeWorkRequestBuilder<GeoWorker>()
                .setInitialDelay(delay, TimeUnit.MILLISECONDS)
                .setInputData(workDataOf(KEY_NOT_BEFORE to at))
                .build(),
        )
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
        val afterTrip = notBefore > 0
        if (afterTrip && System.currentTimeMillis() < notBefore) {
            return Result.retry() // поезд ещё не прибыл — рано
        }
        // Плановая проверка не трогает маршрут, пока идёт поездка.
        if (!afterTrip && TrainRepository.inTrip(ctx)) return Result.success()

        val res = catching { TrainRepository.locateAndApply(ctx, explicit = false) }.getOrNull()
        if (res is TrainRepository.LocateResult.Changed) {
            WidgetUpdater.renderAll(ctx)
            catching { TrainRepository.refreshHome(ctx, foreground = false) }
        }
        return Result.success()
    }
}
