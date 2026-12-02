package com.opensncf.app.widget

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.opensncf.app.data.ApiException
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.Txt
import com.opensncf.app.R
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

object WidgetScheduler {
    private const val NOW = "widget_refresh_now"
    private const val PERIODIC = "widget_refresh_periodic"

    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Разовое обновление из сети. force = заменить уже стоящее в очереди. */
    fun refreshNow(context: Context, force: Boolean, userInitiated: Boolean = false) {
        // Нажатие пользователя — запускаем сразу, без ожидания сети: если её нет, виджет покажет ошибку,
        // а не будет бесконечно «крутиться».
        val req = OneTimeWorkRequestBuilder<WidgetRefreshWorker>()
            .setConstraints(if (userInitiated) Constraints.NONE else network)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            NOW,
            if (force) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            req,
        )
    }

    /** Каждые 30 минут подтягиваем задержки/отмены в реальном времени. */
    fun ensurePeriodic(context: Context) {
        val req = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(30, TimeUnit.MINUTES)
            .setConstraints(network)
            .build()
        WorkManager.getInstance(context)
            .enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    fun cancelAll(context: Context) {
        WorkManager.getInstance(context).apply {
            cancelUniqueWork(NOW)
            cancelUniqueWork(PERIODIC)
        }
    }
}

class WidgetRefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val prefs = Prefs(applicationContext)
        if (!prefs.isConfigured) {
            WidgetUpdater.renderAll(applicationContext)
            return Result.success()
        }
        return try {
            TrainRepository.refreshHome(applicationContext)
            Result.success()
        } catch (e: CancellationException) {
            throw e // задачу заменила новая (⇄ / ↻) — это не ошибка, ничего не пишем
        } catch (e: ApiException) {
            prefs.lastError = e.message
            WidgetUpdater.renderAll(applicationContext)
            if (e.retryable && runAttemptCount < 3) Result.retry() else Result.success()
        } catch (e: Exception) {
            prefs.lastError = Txt.s(R.string.err_generic, e.message ?: e.javaClass.simpleName)
            WidgetUpdater.renderAll(applicationContext)
            Result.success()
        }
    }
}
