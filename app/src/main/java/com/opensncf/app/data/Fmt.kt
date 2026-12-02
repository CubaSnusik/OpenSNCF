package com.opensncf.app.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Форматирование времени. Всё расписание показываем во французском (парижском) времени. */
object Fmt {
    val PARIS: ZoneId = ZoneId.of("Europe/Paris")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")
    private val DAY = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.forLanguageTag("ru"))

    fun time(ms: Long): String = Instant.ofEpochMilli(ms).atZone(PARIS).format(HM)

    fun date(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(PARIS).toLocalDate()

    fun day(d: LocalDate): String {
        val today = LocalDate.now(PARIS)
        return when (d) {
            today -> "Сегодня"
            today.plusDays(1) -> "Завтра"
            else -> d.format(DAY)
        }
    }

    fun duration(sec: Int): String {
        val m = (sec + 59) / 60
        return if (m < 60) "$m мин" else "${m / 60} ч ${"%02d".format(m % 60)} мин"
    }

    /** «через 12 мин» */
    fun until(target: Long, now: Long): String {
        val m = ((target - now) / 60_000).toInt()
        return when {
            m <= 0 -> "отправляется"
            m < 60 -> "через $m мин"
            else -> "через ${m / 60} ч ${m % 60} мин"
        }
    }
}
