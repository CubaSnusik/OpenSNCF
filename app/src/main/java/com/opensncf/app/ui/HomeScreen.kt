package com.opensncf.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.ui.draw.rotate
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TripOrigin
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.opensncf.app.R
import androidx.compose.ui.res.stringResource
import com.opensncf.app.data.Fmt
import com.opensncf.app.data.Journey
import com.opensncf.app.data.Locator
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.Station
import com.opensncf.app.data.Timetable
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.TrainRepository.LocateResult
import com.opensncf.app.data.catching
import com.opensncf.app.widget.WidgetUpdater
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Коды UIC из расписания SNCF
val EXAMPLE_FROM = Station("87212118", "Vendenheim", lat = 48.665922, lon = 7.717777)
val EXAMPLE_TO = Station("87212027", "Strasbourg", lat = 48.58511, lon = 7.733882)

/** Данные моложе этого не перезагружаем при входе на вкладку. */
private const val FRESH_MS = 2 * 60_000L

/** Когда последний раз автоматически определяли место (живёт, пока жив процесс). */
private object AutoLocateThrottle {
    var last = 0L
}

@Composable
fun HomeScreen(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var version by remember { mutableIntStateOf(0) }
    val from = remember(version) { prefs.from }
    val to = remember(version) { prefs.to }
    var picker by remember { mutableStateOf<Int?>(null) }
    var info by remember { mutableStateOf<String?>(null) }
    var locating by remember { mutableStateOf(false) }

    fun changed() {
        version++
        WidgetUpdater.renderAllAsync(context)
    }

    fun doLocate(explicit: Boolean) {
        locating = true
        if (explicit) info = null
        scope.launch {
            val r = catching { TrainRepository.locateAndApply(context, explicit) }.getOrElse { LocateResult.NoLocation }
            locating = false
            if (explicit) {
                info = when (r) {
                    is LocateResult.Changed -> context.getString(R.string.locate_at_station, r.from.name)
                    is LocateResult.Same -> context.getString(R.string.locate_at_station, r.from.name)
                    LocateResult.NoPermission -> context.getString(R.string.locate_no_permission)
                    LocateResult.NoLocation -> context.getString(R.string.locate_no_location)
                    LocateResult.FarFromMyPlaces -> context.getString(R.string.locate_far)
                    is LocateResult.TooFar -> context.getString(R.string.locate_too_far, r.nearest.name, Fmt.distance(r.meters))
                }
            }
            if (r is LocateResult.Changed) changed()
        }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Locator.hasPermission(context)) doLocate(true) else info = context.getString(R.string.locate_no_permission)
    }

    // Вернулись в приложение: подхватываем изменения с виджета и (в авто-режиме) смотрим, где ты.
    // GPS не чаще раза в 5 минут: событие срабатывает и при каждом переключении на эту вкладку.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        version++
        val t = System.currentTimeMillis()
        if (prefs.autoGeo && prefs.isConfigured && Locator.hasPermission(context) &&
            !TrainRepository.inTrip(context) && t - AutoLocateThrottle.last > 5 * 60_000L
        ) {
            AutoLocateThrottle.last = t
            doLocate(false)
        }
    }

    run {
        HomeBody(
            from = from,
            to = to,
            info = info,
            locating = locating,
            onPickFrom = { picker = 0 },
            onPickTo = { picker = 1 },
            onSwap = { prefs.swap(); changed() },
            onLocate = {
                if (Locator.hasPermission(context)) doLocate(true)
                else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            },
            onExample = { prefs.from = EXAMPLE_FROM; prefs.to = EXAMPLE_TO; changed() },
        )
    }

    picker?.let { which ->
        StationPickerDialog(
            title = stringResource(if (which == 0) R.string.picker_from_title else R.string.picker_to_title),
            showGps = which == 0,
            onDismiss = { picker = null },
            onPick = { st ->
                picker = null
                if (which == 0) {
                    if (st.id == to?.id) prefs.swap() else prefs.from = st
                } else {
                    if (st.id == from?.id) prefs.swap() else prefs.to = st
                }
                changed()
            },
        )
    }
}

@Composable
private fun HomeBody(
    from: Station?,
    to: Station?,
    info: String?,
    locating: Boolean,
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
    onSwap: () -> Unit,
    onLocate: () -> Unit,
    onExample: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configured = from != null && to != null
    val routeKey = "${from?.id}|${to?.id}"
    val currentKey by rememberUpdatedState(routeKey)

    // Всё состояние списка привязано к маршруту: сменили маршрут — начинаем с кэша нового.
    val initial = remember(routeKey) { if (configured) TrainRepository.cached(context) else null }
    var journeys by remember(routeKey) { mutableStateOf(initial?.journeys.orEmpty()) }
    var fetchedAt by remember(routeKey) { mutableLongStateOf(initial?.fetchedAt ?: 0L) }
    var loading by remember(routeKey) { mutableStateOf(false) }
    var error by remember(routeKey) { mutableStateOf<String?>(null) }
    var lastLoad by remember(routeKey) { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val status by Timetable.status.collectAsState()

    fun load(forcePlatforms: Boolean = false) {
        if (loading || !configured) return
        val key = routeKey
        loading = true
        error = null
        lastLoad = System.currentTimeMillis()
        scope.launch {
            try {
                // Список показываем сразу, платформы (если будут) подменят его чуть позже
                val list = TrainRepository.refreshHome(context, forcePlatforms) { first ->
                    if (key == currentKey) {
                        journeys = first
                        fetchedAt = System.currentTimeMillis()
                    }
                }
                if (key == currentKey) {
                    journeys = list
                    fetchedAt = System.currentTimeMillis()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (key == currentKey) error = e.message ?: context.getString(R.string.err_load)
            } finally {
                if (key == currentKey) loading = false
            }
        }
    }

    /**
     * Вход на вкладку / возврат в приложение: сначала берём кэш, если его успел обновить виджет,
     * и идём в сеть, только если данные старше 2 минут (а не при каждом переключении вкладок).
     */
    fun refreshIfStale() {
        if (!configured) return
        val key = routeKey
        scope.launch {
            // Разбор кэша (JSON) — в фоне, чтобы не дёргать анимацию входа на вкладку
            val c = withContext(Dispatchers.IO) { TrainRepository.cached(context) }
            if (key != currentKey) return@launch
            if (c != null && c.fetchedAt > fetchedAt) {
                journeys = c.journeys
                fetchedAt = c.fetchedAt
            }
            if (System.currentTimeMillis() - fetchedAt > FRESH_MS) load()
        }
    }

    LaunchedEffect(routeKey) { refreshIfStale() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        now = System.currentTimeMillis()
        refreshIfStale()
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(20_000)
            now = System.currentTimeMillis()
        }
    }

    val upcoming = remember(journeys, now) { TrainRepository.upcoming(journeys, now) }
    // Поезда на сегодня кончаются: подгружаем следующие, но не чаще раза в 5 минут
    LaunchedEffect(upcoming.size, now) {
        if (configured && upcoming.size < 2 && now - lastLoad > 5 * 60_000L) load()
    }
    val platformsAuto = remember(now) { TrainRepository.platformsAutoAllowed(context) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.home_title), style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                if (configured) {
                    if (loading) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    else IconButton(onClick = { load() }) { Icon(Icons.Filled.Refresh, stringResource(R.string.action_refresh)) }
                }
            }
        }

        item {
            RouteCard(
                from = from, to = to, locating = locating,
                onPickFrom = onPickFrom, onPickTo = onPickTo, onSwap = onSwap, onLocate = onLocate,
            )
        }

        if (!configured) {
            item {
                Text(
                    stringResource(R.string.home_setup_hint),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item {
                AssistChip(onClick = onExample, label = { Text(stringResource(R.string.example_route)) })
            }
        }

        info?.let { item(key = "info") { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.animateItem()) } }
        status?.let { s ->
            item(key = "status") {
                Column(Modifier.animateItem()) {
                    Text(s, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
        }
        error?.let { item(key = "error") { Box(Modifier.animateItem()) { ErrorCard(it) } } }

        if (configured) {
            val pick = TrainRepository.pickNext(upcoming)
            val next = pick.main
            if (pick.cancelledBefore.isNotEmpty()) {
                item(key = "cancelled-" + pick.cancelledBefore.joinToString { it.departure.toString() }) {
                    Box(Modifier.animateItem()) { CancelledBanner(pick.cancelledBefore, hasNext = next != null) }
                }
            }
            when {
                next != null -> item(key = "next") {
                    // Сменился ближайший поезд — новый «подъезжает», старый уходит влево.
                    AnimatedContent(
                        targetState = next,
                        contentKey = { it.departure },
                        transitionSpec = {
                            (slideInHorizontally { it / 3 } + fadeIn(tween(400))) togetherWith
                                (slideOutHorizontally { -it / 3 } + fadeOut(tween(250)))
                        },
                        label = "nextTrain",
                        modifier = Modifier.animateItem(),
                    ) { j ->
                        NextTrainCard(
                            j, now,
                            // На мобильном интернете платформу (14 МБ) грузим только по нажатию
                            onLoadPlatform = if (!platformsAuto && !loading) ({ load(forcePlatforms = true) }) else null,
                        )
                    }
                }
                // Скелетон: идёт загрузка или по этому маршруту ещё ни разу не загружали
                loading || (fetchedAt == 0L && lastLoad == 0L) -> {
                    item(key = "sk-next") { Box(Modifier.animateItem()) { NextTrainSkeleton() } }
                    item(key = "sk-title") { SkeletonLine(110.dp, 18.dp) }
                    items(3, key = { "sk-$it" }) { Box(Modifier.animateItem()) { JourneyCardSkeleton() } }
                }
                else -> item(key = "empty") {
                    Text(
                        stringResource(R.string.no_direct_trains),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(8.dp).animateItem(),
                    )
                }
            }
            if (pick.later.isNotEmpty()) {
                item(key = "nextTitle") {
                    Text(stringResource(R.string.next_trains), style = MaterialTheme.typography.titleMedium, modifier = Modifier.animateItem())
                }
                items(pick.later.distinctBy { it.key }, key = { it.key }) {
                    Box(Modifier.animateItem()) { JourneyCard(it, now) }
                }
            }
            item(key = "footer") {
                Text(
                    stringResource(R.string.footer_data),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.animateItem(),
                )
            }
        }
    }
}

/** Карточка маршрута: нажми на вокзал, чтобы сменить; ⇅ — обратно; 📍 — я здесь. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RouteCard(
    from: Station?,
    to: Station?,
    locating: Boolean,
    onPickFrom: () -> Unit,
    onPickTo: () -> Unit,
    onSwap: () -> Unit,
    onLocate: (() -> Unit)?,
) {
    var turns by remember { mutableIntStateOf(0) }
    val rotation by animateFloatAsState(turns * 180f, tween(450), label = "swapRotation")
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(vertical = 8.dp)) {
            StationRow(Icons.Filled.TripOrigin, stringResource(R.string.from), from, onPickFrom)
            HorizontalDivider(Modifier.padding(start = 56.dp, end = 16.dp))
            StationRow(Icons.Filled.Flag, stringResource(R.string.to), to, onPickTo)
            FlowRow(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(onClick = { turns++; onSwap() }, enabled = from != null && to != null) {
                    Icon(Icons.Filled.SwapVert, null, modifier = Modifier.rotate(rotation))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.swap_short))
                }
                if (onLocate != null) {
                    FilledTonalButton(onClick = onLocate, enabled = !locating) {
                        if (locating) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Icon(Icons.Filled.LocationOn, null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.i_am_here))
                    }
                }
            }
        }
    }
}

@Composable
private fun StationRow(icon: ImageVector, label: String, station: Station?, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            // Название «прокручивается», когда вокзал меняется (например, при развороте маршрута).
            AnimatedContent(
                targetState = station,
                contentKey = { it?.id },
                transitionSpec = {
                    (slideInVertically { it } + fadeIn()) togetherWith (slideOutVertically { -it } + fadeOut())
                },
                label = "stationName",
            ) { st ->
                Text(
                    st?.name ?: stringResource(R.string.pick_station),
                    style = MaterialTheme.typography.titleMedium,
                    color = if (st == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

/** «Поезд 12:34 (TER 830525) отменён — вот следующий». */
@Composable
private fun CancelledBanner(cancelled: List<Journey>, hasNext: Boolean) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Cancel, null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                val what = cancelled.joinToString(", ") { "${Fmt.time(it.departure)} (${it.trainsSummary})" }
                Text(
                    stringResource(if (cancelled.size == 1) R.string.cancelled_one else R.string.cancelled_many, what),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    stringResource(if (hasNext) R.string.cancelled_next_below else R.string.cancelled_none_after),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NextTrainCard(j: Journey, now: Long, onLoadPlatform: (() -> Unit)?) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.next_train_until, Fmt.until(j.departure, now)), style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(8.dp))
            TrainImage(j.mainLeg, Modifier.fillMaxWidth(), animateArrival = true)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(Fmt.time(j.departure), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Text(
                    "→ ${Fmt.time(j.arrival)}",
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
            Spacer(Modifier.height(6.dp))
            val leg = j.mainLeg
            val soon = j.departure - now in 0..60 * 60_000L
            if (leg.depPlatform.isNotEmpty()) {
                PlatformBadge(leg.depPlatform, big = true)
            } else if (soon && onLoadPlatform != null) {
                // Мобильный интернет: платформу не качаем сами, предлагаем кнопку
                TextButton(onClick = onLoadPlatform, contentPadding = PaddingValues(0.dp)) {
                    Text(stringResource(R.string.platform_load))
                }
            } else if (j.departure - now < 3 * 3_600_000L) {
                Text(
                    stringResource(R.string.platform_not_announced),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                )
            }
            Spacer(Modifier.height(4.dp))
            StatusLine(j)
            Text(stringResource(R.string.train_summary, j.trainsSummary, Fmt.duration(j.durationSec)), style = MaterialTheme.typography.bodyMedium)
            if (leg.arrPlatform.isNotEmpty()) {
                Text(stringResource(R.string.arrival_platform, leg.to, leg.arrPlatform), style = MaterialTheme.typography.bodySmall)
            }
            if (j.mainLeg.direction.isNotBlank()) {
                Text(stringResource(R.string.direction, j.mainLeg.direction), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
