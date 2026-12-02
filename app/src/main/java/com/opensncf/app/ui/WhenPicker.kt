package com.opensncf.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opensncf.app.R
import com.opensncf.app.data.Fmt
import com.opensncf.app.data.Txt
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private const val DAYS_IN_STRIP = 14
private val HM = DateTimeFormatter.ofPattern("HH:mm")

/**
 * Выбор «когда»: лента дней, быстрые кнопки времени и свои диалоги Material 3.
 * @param at null — «сейчас»
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun WhenPicker(at: LocalDateTime?, onChange: (LocalDateTime?) -> Unit) {
    val today = LocalDate.now(Fmt.PARIS)
    val selDate = at?.toLocalDate() ?: today
    var showTime by remember { mutableStateOf(false) }
    var showDate by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    /** Другой день: время сохраняем, если его выбирали; иначе с начала дня (первые поезда). */
    fun pickDay(d: LocalDate) {
        onChange(
            when {
                d == today && at == null -> null
                d == today -> d.atTime(at!!.toLocalTime())
                at != null -> d.atTime(at.toLocalTime())
                else -> d.atTime(4, 0)
            },
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.when_label), style = MaterialTheme.typography.labelLarge)

        LazyRow(
            state = listState,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 8.dp),
        ) {
            items(DAYS_IN_STRIP) { i ->
                val d = today.plusDays(i.toLong())
                val top = when (i) {
                    0 -> stringResource(R.string.today)
                    1 -> stringResource(R.string.tomorrow)
                    else -> Fmt.weekday(d)
                }
                DayCard(
                    top = top,
                    big = d.dayOfMonth.toString(),
                    bottom = d.format(DateTimeFormatter.ofPattern("MMM", Txt.locale)),
                    selected = d == selDate,
                    onClick = { pickDay(d) },
                )
            }
            item {
                val far = selDate > today.plusDays((DAYS_IN_STRIP - 1).toLong())
                DayCard(
                    top = stringResource(R.string.other_date),
                    big = if (far) selDate.dayOfMonth.toString() else null,
                    bottom = if (far) selDate.format(DateTimeFormatter.ofPattern("MMM", Txt.locale)) else null,
                    selected = far,
                    onClick = { showDate = true },
                )
            }
        }

        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FilterChip(
                selected = at == null,
                onClick = { onChange(null) },
                label = { Text(stringResource(R.string.now)) },
            )
            for ((label, hour) in listOf(R.string.time_morning to 7, R.string.time_noon to 12, R.string.time_evening to 18)) {
                FilterChip(
                    selected = at != null && at.hour == hour && at.minute == 0,
                    onClick = { onChange(selDate.atTime(hour, 0)) },
                    label = { Text("${stringResource(label)} ${"%02d:00".format(hour)}") },
                )
            }
            FilterChip(
                selected = at != null && at.minute != 0 || (at != null && at.hour !in listOf(7, 12, 18)),
                onClick = { showTime = true },
                leadingIcon = { Icon(Icons.Filled.AccessTime, null, Modifier.size(FilterChipDefaults.IconSize)) },
                label = { Text((at?.toLocalTime() ?: LocalTime.now(Fmt.PARIS)).format(HM)) },
            )
        }
    }

    if (showTime) {
        val base = at?.toLocalTime() ?: LocalTime.now(Fmt.PARIS)
        val state = rememberTimePickerState(initialHour = base.hour, initialMinute = base.minute, is24Hour = true)
        AlertDialog(
            onDismissRequest = { showTime = false },
            title = { Text(stringResource(R.string.pick_time)) },
            text = { TimePicker(state = state) },
            confirmButton = {
                TextButton(onClick = {
                    showTime = false
                    onChange(selDate.atTime(state.hour, state.minute))
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { showTime = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }

    if (showDate) {
        val todayUtc = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val state = rememberDatePickerState(
            initialSelectedDateMillis = selDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= todayUtc
            },
        )
        DatePickerDialog(
            onDismissRequest = { showDate = false },
            confirmButton = {
                TextButton(onClick = {
                    showDate = false
                    state.selectedDateMillis?.let { ms ->
                        pickDay(Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate())
                    }
                }) { Text(stringResource(R.string.ok)) }
            },
            dismissButton = { TextButton(onClick = { showDate = false }) { Text(stringResource(R.string.cancel)) } },
        ) {
            DatePicker(state = state, title = { Text(stringResource(R.string.pick_date), Modifier.padding(start = 24.dp, top = 16.dp)) })
        }
    }
}

/** Карточка дня в ленте. */
@Composable
private fun DayCard(top: String, big: String?, bottom: String?, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = if (selected) cs.primary else cs.surfaceVariant,
        contentColor = if (selected) cs.onPrimary else cs.onSurfaceVariant,
        border = if (selected) null else BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier.width(if (big == null) 92.dp else 64.dp),
    ) {
        Column(
            Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(top, style = MaterialTheme.typography.labelSmall, maxLines = 1)
            if (big != null) {
                Text(big, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            } else {
                Spacer(Modifier.height(4.dp))
                Icon(Icons.Filled.CalendarMonth, null)
            }
            if (bottom != null) Text(bottom, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}
