package com.opensncf.app.ui

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.opensncf.app.data.Fmt
import com.opensncf.app.data.Journey
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.Timetable
import com.opensncf.app.data.TrainRepository
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Просто расписание: любые два вокзала, любая дата и время. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleScreen(prefs: Prefs, settingsVersion: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var from by remember(settingsVersion) { mutableStateOf(prefs.from) }
    var to by remember(settingsVersion) { mutableStateOf(prefs.to) }
    var at by remember { mutableStateOf<LocalDateTime?>(null) } // null = «сейчас»
    var results by remember { mutableStateOf<List<Journey>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<Int?>(null) } // 0 — откуда, 1 — куда
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val status by Timetable.status.collectAsState()
    // Номер текущего поиска: устаревшие результаты (смена вокзалов, новый поиск) не применяем
    var searchId by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }

    fun search(more: Boolean) {
        val f = from ?: return
        val t = to ?: return
        if (loading) return
        loading = true
        error = null
        val id = ++searchId
        scope.launch {
            try {
                val start = if (more && results.isNotEmpty()) {
                    LocalDateTime.ofInstant(Instant.ofEpochMilli(results.last().departure + 60_000), Fmt.PARIS)
                } else {
                    at ?: LocalDateTime.now(Fmt.PARIS)
                }
                val list = Timetable.journeys(context, f.id, t.id, start, count = 8)
                results = if (more) {
                    (results + list).distinctBy { it.key }.sortedBy { it.departure }
                } else list
                searched = true
                loading = false

                // Платформы: после показа результатов и только по Wi-Fi или если разрешено.
                // Пересобираем первую страницу, если пользователь не начал другой поиск.
                if (!more && Timetable.platformsWanted(list) && TrainRepository.platformsAutoAllowed(context) &&
                    Timetable.fetchPlatforms() && id == searchId
                ) {
                    results = Timetable.journeys(context, f.id, t.id, start, count = 8)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (id == searchId) error = e.message ?: "Ошибка загрузки"
            } finally {
                if (id == searchId) loading = false
            }
        }
    }

    LaunchedEffect(settingsVersion) {
        if (from != null && to != null) search(false)
    }

    val base = at ?: LocalDateTime.now(Fmt.PARIS)

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Text("Расписание", style = MaterialTheme.typography.headlineSmall) }

        item {
            RouteCard(
                from = from, to = to, locating = false,
                onPickFrom = { picker = 0 }, onPickTo = { picker = 1 },
                onSwap = {
                    val tmp = from; from = to; to = tmp
                    results = emptyList(); searched = false; searchId++
                },
                onLocate = null,
            )
        }

        item {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = at == null, onClick = { at = null }, label = { Text("Сейчас") })
                OutlinedButton(onClick = {
                    DatePickerDialog(context, { _, y, m, d ->
                        at = LocalDateTime.of(y, m + 1, d, base.hour, base.minute)
                    }, base.year, base.monthValue - 1, base.dayOfMonth).show()
                }) {
                    Icon(Icons.Filled.CalendarMonth, null)
                    Spacer(Modifier.width(6.dp))
                    Text(Fmt.day(base.toLocalDate()))
                }
                OutlinedButton(onClick = {
                    TimePickerDialog(context, { _, hh, mm ->
                        at = base.withHour(hh).withMinute(mm).withSecond(0)
                    }, base.hour, base.minute, true).show()
                }) {
                    Icon(Icons.Filled.AccessTime, null)
                    Spacer(Modifier.width(6.dp))
                    Text(base.format(DateTimeFormatter.ofPattern("HH:mm")))
                }
            }
        }

        item {
            Button(
                onClick = { search(false) },
                enabled = from != null && to != null && !loading,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Найти поезда") }
        }

        status?.let { s ->
            item(key = "status") {
                Column(Modifier.animateItem()) {
                    Text(s, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
                }
            }
        }
        error?.let { item { ErrorCard(it) } }

        if (searched && results.isEmpty() && !loading) {
            item { Text("Прямых поездов не найдено", color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }

        items(results.distinctBy { it.key }, key = { it.key }) {
            Box(Modifier.animateItem()) { JourneyCard(it, now, showDay = true) }
        }

        if (loading) {
            // Скелетоны: первый поиск — целый список, «Показать позже» — пара карточек в конце.
            items(if (results.isEmpty()) 4 else 2, key = { "sk-$it" }) {
                Box(Modifier.animateItem()) { JourneyCardSkeleton() }
            }
        } else if (results.isNotEmpty()) {
            item(key = "more") {
                OutlinedButton(onClick = { search(true) }, modifier = Modifier.fillMaxWidth().animateItem()) {
                    Text("Показать более поздние")
                }
            }
        }
    }

    picker?.let { which ->
        StationPickerDialog(
            title = if (which == 0) "Откуда" else "Куда",
            onDismiss = { picker = null },
            onPick = {
                if (which == 0) from = it else to = it
                picker = null
                results = emptyList(); searched = false; searchId++
            },
        )
    }
}
