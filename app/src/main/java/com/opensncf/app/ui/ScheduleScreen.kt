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
import com.opensncf.app.R
import androidx.compose.ui.res.stringResource
import com.opensncf.app.data.Fmt
import com.opensncf.app.data.Journey
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.Timetable
import com.opensncf.app.data.Station
import androidx.compose.runtime.SideEffect
import com.opensncf.app.data.TrainRepository
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * Поиск на вкладке «Расписание» живёт, пока жив процесс: при переключении вкладок
 * вокзалы, время и результаты не теряются.
 */
private object ScheduleMemory {
    var from: Station? = null
    var to: Station? = null
    var at: LocalDateTime? = null
    var results: List<Journey> = emptyList()
    var searched = false
}

/** Просто расписание: любые два вокзала, любая дата и время. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleScreen(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Первый заход — домашний маршрут; дальше то, что пользователь выбрал сам
    var from by remember { mutableStateOf(ScheduleMemory.from ?: prefs.from) }
    var to by remember { mutableStateOf(ScheduleMemory.to ?: prefs.to) }
    var at by remember { mutableStateOf(ScheduleMemory.at) } // null = «сейчас»
    var results by remember { mutableStateOf(ScheduleMemory.results) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var searched by remember { mutableStateOf(ScheduleMemory.searched) }
    SideEffect {
        ScheduleMemory.from = from
        ScheduleMemory.to = to
        ScheduleMemory.at = at
        ScheduleMemory.results = results
        ScheduleMemory.searched = searched
    }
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
                if (id == searchId) error = e.message ?: context.getString(R.string.err_load)
            } finally {
                if (id == searchId) loading = false
            }
        }
    }

    // Ищем сами только при первом заходе; вернулись на вкладку — показываем прежний результат
    LaunchedEffect(Unit) {
        if (!searched && from != null && to != null) search(false)
    }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item { Text(stringResource(R.string.schedule_title), style = MaterialTheme.typography.headlineSmall) }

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
            // Своя лента дней + быстрые кнопки времени; смена даты/времени сразу запускает поиск
            WhenPicker(at = at, onChange = {
                at = it
                if (from != null && to != null) search(false)
            })
        }

        item {
            Button(
                onClick = { search(false) },
                enabled = from != null && to != null && !loading,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(R.string.find_trains)) }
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
            item { Text(stringResource(R.string.no_direct_found), color = MaterialTheme.colorScheme.onSurfaceVariant) }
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
                    Text(stringResource(R.string.show_later))
                }
            }
        }
    }

    picker?.let { which ->
        StationPickerDialog(
            title = stringResource(if (which == 0) R.string.picker_from_title else R.string.picker_to_title),
            showGps = which == 0,
            onDismiss = { picker = null },
            onPick = {
                if (which == 0) from = it else to = it
                picker = null
                results = emptyList(); searched = false; searchId++
            },
        )
    }
}
