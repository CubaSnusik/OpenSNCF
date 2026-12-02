package com.opensncf.app.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.View
import android.widget.RemoteViews
import com.opensncf.app.R
import com.opensncf.app.data.Fmt
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.StatusKind
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.Txt
import com.opensncf.app.data.statusInfo
import com.opensncf.app.render.TrainRenderer
import com.opensncf.app.render.TrainStyles
import com.opensncf.app.ui.MainActivity
import kotlinx.coroutines.launch

object WidgetUpdater {

    private const val STALE_AFTER_MS = 20 * 60_000L
    // Виджет сам обновляется раз в 30 минут: порог должен быть заметно больше, иначе статус мигает
    private const val LIVE_FRESH_MS = 60 * 60_000L
    private const val TRAIN_PX = 480

    private const val GREEN = 0xFF2E9E5B.toInt()
    private const val ORANGE = 0xFFE08A00.toInt()
    private const val RED = 0xFFD93025.toInt()

    /** Раскладка зависит от размера, до которого пользователь растянул виджет. */
    private enum class Size(val layout: Int) {
        FULL(R.layout.widget_train),            // с картинкой поезда
        COMPACT(R.layout.widget_train_compact), // без поезда
        MINI(R.layout.widget_train_compact),    // без поезда и без строки «Далее»
    }

    private val background = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Default,
    )

    /** Перерисовать виджеты в фоне: для вызовов из интерфейса (не тормозит анимации). */
    fun renderAllAsync(context: Context) {
        val app = context.applicationContext
        background.launch { runCatching { renderAll(app) } }
    }

    private fun ids(context: Context): IntArray =
        AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, TrainWidgetProvider::class.java))

    private fun sizeOf(mgr: AppWidgetManager, id: Int): Size {
        val o = mgr.getAppWidgetOptions(id)
        val w = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)   // ширина в портретной ориентации, dp
        val h = o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)  // высота в портретной ориентации, dp
        if (w == 0 || h == 0) return Size.FULL
        return when {
            h < 90 -> Size.MINI
            h < 125 || w < 220 -> Size.COMPACT
            else -> Size.FULL
        }
    }

    private fun isNarrow(mgr: AppWidgetManager, id: Int): Boolean {
        val w = mgr.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
        return w in 1 until 180
    }

    /** Мгновенный отклик на нажатие: крутилка вместо кнопки обновления и текст действия. */
    fun showBusy(context: Context, message: String) {
        val ids = ids(context)
        if (ids.isEmpty()) return
        val mgr = AppWidgetManager.getInstance(context)
        val route = TrainRepository.homeRoute(Prefs(context))
        for (id in ids) {
            // Частичное обновление должно использовать ту же раскладку, что сейчас на экране
            val v = RemoteViews(context.packageName, sizeOf(mgr, id).layout)
            v.setViewVisibility(R.id.btn_refresh, View.INVISIBLE)
            v.setViewVisibility(R.id.pb_busy, View.VISIBLE)
            v.setTextViewText(R.id.tv_status, message)
            v.setTextColor(R.id.tv_status, context.getColor(R.color.widget_text_secondary))
            route?.let { (a, b) -> v.setTextViewText(R.id.tv_route, "${a.name} → ${b.name}") }
            mgr.partiallyUpdateAppWidget(id, v)
        }
    }

    /**
     * Перерисовать все виджеты из кэша (без сети) и запланировать перерисовку
     * на момент отправления ближайшего поезда.
     * @return true, если данных мало или они устарели и стоит сходить в сеть.
     */
    fun renderAll(context: Context): Boolean {
        val ids = ids(context)
        if (ids.isEmpty()) {
            cancelTick(context)
            return false
        }
        val mgr = AppWidgetManager.getInstance(context)
        val prefs = Prefs(context)
        val route = TrainRepository.homeRoute(prefs)
        val cache = TrainRepository.cached(context)
        val now = System.currentTimeMillis()
        val upcoming = cache?.journeys?.let { TrainRepository.upcoming(it, now) }.orEmpty()
        val pick = TrainRepository.pickNext(upcoming)
        val main = pick.main
        val secondary = context.getColor(R.color.widget_text_secondary)

        fun build(size: Size, narrow: Boolean): RemoteViews {
            val v = RemoteViews(context.packageName, size.layout)
            val full = size == Size.FULL
            v.setOnClickPendingIntent(R.id.widget_root, openAppIntent(context))
            v.setOnClickPendingIntent(R.id.btn_refresh, actionIntent(context, TrainWidgetProvider.ACTION_REFRESH))
            v.setOnClickPendingIntent(R.id.btn_swap, actionIntent(context, TrainWidgetProvider.ACTION_SWAP))
            v.setOnClickPendingIntent(
                R.id.btn_locate,
                PendingIntent.getActivity(
                    context, 7,
                    Intent(context, LocateActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            v.setViewVisibility(R.id.btn_locate, if (narrow) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.pb_busy, View.GONE)
            v.setViewVisibility(R.id.btn_refresh, View.VISIBLE)
            val nextVisibility = { show: Boolean ->
                v.setViewVisibility(R.id.tv_next, if (show && size != Size.MINI) View.VISIBLE else if (full) View.INVISIBLE else View.GONE)
            }

            if (route == null) {
                v.setTextViewText(R.id.tv_route, "OpenSNCF")
                v.setTextViewText(R.id.tv_times, Txt.s(R.string.w_where_to))
                v.setViewVisibility(R.id.tv_platform, View.GONE)
                v.setViewVisibility(R.id.ch_until, View.GONE)
                v.setTextViewText(R.id.tv_status, Txt.s(R.string.w_tap_to_setup))
                v.setTextColor(R.id.tv_status, secondary)
                nextVisibility(false)
                if (full) v.setImageViewBitmap(R.id.iv_train, TrainRenderer.bitmap(TrainStyles.GENERIC, TRAIN_PX))
                return v
            }

            v.setTextViewText(R.id.tv_route, "${route.first.name} → ${route.second.name}")

            if (main == null) {
                if (full) v.setImageViewBitmap(R.id.iv_train, TrainRenderer.bitmap(TrainStyles.GENERIC, TRAIN_PX))
                v.setTextViewText(R.id.tv_times, "--:--")
                v.setViewVisibility(R.id.tv_platform, View.GONE)
                v.setViewVisibility(R.id.ch_until, View.GONE)
                val text = when {
                    prefs.recentError != null -> prefs.recentError!!
                    cache == null -> Txt.s(R.string.w_loading)
                    pick.cancelledBefore.isNotEmpty() -> Txt.s(R.string.w_all_cancelled)
                    else -> Txt.s(R.string.w_no_trains)
                }
                v.setTextViewText(R.id.tv_status, text)
                v.setTextColor(R.id.tv_status, if (pick.cancelledBefore.isNotEmpty()) RED else secondary)
                nextVisibility(false)
                return v
            }

            val leg = main.mainLeg
            if (full) v.setImageViewBitmap(R.id.iv_train, TrainRenderer.bitmap(TrainStyles.forLeg(leg), TRAIN_PX))
            v.setTextViewText(R.id.tv_times, "${Fmt.time(main.departure)} → ${Fmt.time(main.arrival)}")

            if (leg.depPlatform.isNotEmpty()) {
                v.setViewVisibility(R.id.tv_platform, View.VISIBLE)
                v.setTextViewText(R.id.tv_platform, Txt.s(if (full) R.string.platform_big else R.string.platform_short, leg.depPlatform))
            } else {
                v.setViewVisibility(R.id.tv_platform, View.GONE)
            }

            // Живой обратный отсчёт до отправления (тикает сам, без обновлений виджета)
            v.setViewVisibility(R.id.ch_until, View.VISIBLE)
            val base = SystemClock.elapsedRealtime() + (main.departure - System.currentTimeMillis())
            v.setChronometer(R.id.ch_until, base, Txt.s(R.string.w_in), true)
            v.setChronometerCountDown(R.id.ch_until, true)

            // Статус; отменённые перед этим поездом — отдельной красной строкой
            // Кэш старше 30 минут: задержки могли измениться, «Вовремя» не утверждаем
            val st = main.statusInfo(fresh = cache != null && now - cache.fetchedAt < LIVE_FRESH_MS)
            val status = SpannableStringBuilder()
            if (pick.cancelledBefore.isNotEmpty()) {
                val times = pick.cancelledBefore.joinToString(", ") { Fmt.time(it.departure) }
                val res = if (pick.cancelledBefore.size == 1) R.string.w_cancelled_one else R.string.w_cancelled_many
                status.appendColored(Txt.s(res, times) + "\n", RED)
            }
            status.appendColored(st.text, statusColor(st.kind, secondary))
            v.setTextViewText(R.id.tv_status, status)
            v.setTextColor(R.id.tv_status, statusColor(st.kind, secondary))

            val later = pick.later.take(3)
            nextVisibility(later.isNotEmpty())
            if (later.isNotEmpty()) {
                v.setTextViewText(
                    R.id.tv_next,
                    Txt.s(
                        R.string.w_next,
                        later.joinToString(", ") { Fmt.time(it.departure) + if (it.cancelled) " " + Txt.s(R.string.w_cancelled_mark) else "" },
                    ),
                )
            }
            return v
        }

        // Одинаковые по размеру виджеты обновляем одним RemoteViews
        ids.groupBy { sizeOf(mgr, it) to isNarrow(mgr, it) }.forEach { (key, group) ->
            mgr.updateAppWidget(group.toIntArray(), build(key.first, key.second))
        }

        // Перерисовка, когда уйдёт первый поезд в списке (в т.ч. отменённый, чтобы убрать пометку)
        scheduleTick(context, upcoming.firstOrNull()?.departure, main?.departure)

        if (route == null) return false
        val stale = cache == null || now - cache.fetchedAt > STALE_AFTER_MS
        val platformPending = main != null && main.mainLeg.depPlatform.isEmpty() &&
            main.departure - now in 0..30 * 60_000L &&
            cache != null && now - cache.fetchedAt > 5 * 60_000L
        return upcoming.size < 3 || stale || platformPending
    }

    private fun SpannableStringBuilder.appendColored(text: String, color: Int) {
        val start = length
        append(text)
        setSpan(ForegroundColorSpan(color), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
    }

    private fun statusColor(kind: StatusKind, secondary: Int): Int = when (kind) {
        StatusKind.OK -> GREEN
        StatusKind.WARN -> ORANGE
        StatusKind.BAD -> RED
        StatusKind.NEUTRAL -> secondary
    }

    // ---- Будильники ----

    private fun tickIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 100,
        Intent(context, TrainWidgetProvider::class.java).setAction(TrainWidgetProvider.ACTION_TICK),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun preIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 101,
        Intent(context, TrainWidgetProvider::class.java).setAction(TrainWidgetProvider.ACTION_PRE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /**
     * @param tickAt когда перерисовать (уход первого поезда)
     * @param mainDeparture главный поезд: за 15 минут до него обновим данные (платформа)
     */
    private fun scheduleTick(context: Context, tickAt: Long?, mainDeparture: Long?) {
        val am = context.getSystemService(AlarmManager::class.java)
        val pi = tickIntent(context)
        if (tickAt == null) am.cancel(pi) else {
            // Через 3 секунды после отправления: отсчёт на виджете почти не успевает уйти в минус
            val at = tickAt + 3_000
            // RTC (не WAKEUP): если экран выключен, сработает при включении, батарею не тратим
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC, at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC, at, pi)
            }
        }
        val pre = mainDeparture?.minus(15 * 60_000L)
        if (pre != null && pre > System.currentTimeMillis()) am.set(AlarmManager.RTC, pre, preIntent(context))
        else am.cancel(preIntent(context))
    }

    private fun cancelTick(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java)
        am.cancel(tickIntent(context))
        am.cancel(preIntent(context))
    }

    private fun actionIntent(context: Context, action: String): PendingIntent = PendingIntent.getBroadcast(
        context, action.hashCode(),
        Intent(context, TrainWidgetProvider::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun openAppIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}
