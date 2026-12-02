package com.opensncf.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.Txt
import com.opensncf.app.R

class TrainWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_TICK = "com.opensncf.app.widget.TICK"
        const val ACTION_REFRESH = "com.opensncf.app.widget.REFRESH"
        const val ACTION_SWAP = "com.opensncf.app.widget.SWAP"
        const val ACTION_PRE = "com.opensncf.app.widget.PRE"
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        // В сеть идём только если кэш устарел — иначе WorkManager может зациклить onUpdate.
        if (WidgetUpdater.renderAll(context)) WidgetScheduler.refreshNow(context, force = false)
        WidgetScheduler.ensurePeriodic(context)
    }

    /** Виджет растянули или сжали: перерисовать в подходящей раскладке. */
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: android.os.Bundle) {
        WidgetUpdater.renderAll(context)
    }

    override fun onEnabled(context: Context) {
        WidgetScheduler.ensurePeriodic(context)
    }

    override fun onDisabled(context: Context) {
        WidgetScheduler.cancelAll(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TICK -> {
                // Предыдущий поезд уехал — после его прибытия проверим, где ты (авто-режим).
                val now = System.currentTimeMillis()
                TrainRepository.cached(context)?.journeys
                    ?.filter { !it.cancelled && it.departure <= now && it.arrival > now }
                    ?.maxByOrNull { it.departure }
                    ?.let { GeoScheduler.afterTrip(context, it.arrival) }
                // Показываем следующий поезд из кэша.
                if (WidgetUpdater.renderAll(context)) WidgetScheduler.refreshNow(context, force = false)
            }
            ACTION_PRE -> WidgetScheduler.refreshNow(context, force = false)
            ACTION_REFRESH -> {
                Prefs(context).lastError = null
                WidgetUpdater.showBusy(context, Txt.s(R.string.w_refreshing))
                WidgetScheduler.refreshNow(context, force = true, userInitiated = true)
            }
            ACTION_SWAP -> {
                val prefs = Prefs(context)
                prefs.swap()
                prefs.lastError = null
                WidgetUpdater.renderAll(context)
                WidgetUpdater.showBusy(context, Txt.s(R.string.w_swapping))
                WidgetScheduler.refreshNow(context, force = true, userInitiated = true)
            }
        }
    }
}
