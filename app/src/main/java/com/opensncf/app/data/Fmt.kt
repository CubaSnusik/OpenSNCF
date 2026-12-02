package com.opensncf.app.data

import com.opensncf.app.R
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Форматирование времени. Всё расписание показываем во французском (парижском) времени. */
object Fmt {
    val PARIS: ZoneId = ZoneId.of("Europe/Paris")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun time(ms: Long): String = Instant.ofEpochMilli(ms).atZone(PARIS).format(HM)

    fun date(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(PARIS).toLocalDate()

    /** Форматтеры под язык приложения: создаются один раз на язык, а не на каждую карточку. */
    private val formatters = java.util.concurrent.ConcurrentHashMap<String, DateTimeFormatter>()

    private fun fmt(pattern: String): DateTimeFormatter {
        val locale = Txt.locale
        return formatters.getOrPut("$pattern|${locale.toLanguageTag()}") { DateTimeFormatter.ofPattern(pattern, locale) }
    }

    /** «Сегодня», «Завтра» или «ср, 4 дек.» на языке приложения. */
    fun day(d: LocalDate): String {
        val today = LocalDate.now(PARIS)
        return when (d) {
            today -> Txt.s(R.string.today)
            today.plusDays(1) -> Txt.s(R.string.tomorrow)
            else -> d.format(fmt("EEE d MMM"))
        }
    }

    /** Короткий день недели («ср», «mer.», «Wed») на языке приложения. */
    fun weekday(d: LocalDate): String = d.format(fmt("EEE"))

    /** Короткий месяц («дек.», «déc.», «Dec») на языке приложения. */
    fun month(d: LocalDate): String = d.format(fmt("MMM"))

    fun duration(sec: Int): String {
        val m = (sec + 59) / 60
        return if (m < 60) Txt.s(R.string.fmt_min, m) else Txt.s(R.string.fmt_h_min, m / 60, m % 60)
    }

    /** «через 12 мин» */
    fun until(target: Long, now: Long): String {
        val m = ((target - now) / 60_000).toInt()
        return when {
            m <= 0 -> Txt.s(R.string.fmt_departing)
            m < 60 -> Txt.s(R.string.fmt_in_min, m)
            else -> Txt.s(R.string.fmt_in_h_min, m / 60, m % 60)
        }
    }

    fun distance(m: Double): String =
        if (m < 1000) Txt.s(R.string.dist_m, (m / 10).toInt() * 10) else Txt.s(R.string.dist_km, m / 1000)
}
