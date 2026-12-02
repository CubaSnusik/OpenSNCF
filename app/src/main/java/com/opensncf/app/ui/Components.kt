package com.opensncf.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.opensncf.app.R
import androidx.compose.ui.res.stringResource
import com.opensncf.app.data.Fmt
import com.opensncf.app.data.Journey
import com.opensncf.app.data.Leg
import com.opensncf.app.data.Locator
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.Station
import com.opensncf.app.data.Timetable
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.catching
import com.opensncf.app.data.statusInfo
import com.opensncf.app.render.TrainRenderer
import com.opensncf.app.render.TrainStyles
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Картинка поезда с надписью TER / TGV INOUI / OUIGO... */
@Composable
fun TrainImage(leg: Leg?, modifier: Modifier = Modifier, animateArrival: Boolean = false) {
    val style = remember(leg?.mode, leg?.network) { TrainStyles.forLeg(leg) }
    val bmp = remember(style) { TrainRenderer.bitmap(style, 720).asImageBitmap() }
    // Поезд «подъезжает» справа и плавно тормозит.
    val shift = remember(style, animateArrival) { Animatable(if (animateArrival) 1f else 0f) }
    LaunchedEffect(shift) {
        if (shift.value != 0f) shift.animateTo(0f, tween(1100, easing = CubicBezierEasing(0.15f, 0.85f, 0.25f, 1f)))
    }
    Image(
        bitmap = bmp,
        contentDescription = style.label,
        modifier = modifier
            .aspectRatio(TrainRenderer.ASPECT)
            .graphicsLayer {
                translationX = shift.value * size.width * 1.1f
                alpha = 1f - shift.value * 0.5f
            },
        contentScale = ContentScale.Fit,
    )
}

/** Бейдж платформы: «Платф. D». */
@Composable
fun PlatformBadge(platform: String, big: Boolean = false) {
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shape = MaterialTheme.shapes.small,
    ) {
        Text(
            stringResource(if (big) R.string.platform_big else R.string.platform_short, platform),
            style = if (big) MaterialTheme.typography.titleMedium else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun StatusLine(j: Journey) {
    val s = j.statusInfo()
    Text(s.text, color = s.kind.color(), style = MaterialTheme.typography.labelLarge)
}

/** Карточка поезда. Всё переносится по строкам — не ломается при крупном/широком шрифте. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JourneyCard(j: Journey, now: Long, showDay: Boolean = false) {
    ElevatedCard(Modifier.fillMaxWidth().alpha(if (j.cancelled) 0.55f else 1f)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TrainImage(j.mainLeg, Modifier.width(96.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    if (showDay) {
                        Text(
                            Fmt.day(Fmt.date(j.departure)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            "${Fmt.time(j.departure)} → ${Fmt.time(j.arrival)}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            textDecoration = if (j.cancelled) TextDecoration.LineThrough else null,
                        )
                        if (j.delayMinutes > 0) {
                            Text(
                                Fmt.time(j.baseDeparture),
                                style = MaterialTheme.typography.bodySmall,
                                textDecoration = TextDecoration.LineThrough,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            )
                        }
                        if (j.mainLeg.depPlatform.isNotEmpty()) {
                            Box(Modifier.align(Alignment.CenterVertically)) { PlatformBadge(j.mainLeg.depPlatform) }
                        }
                    }
                    val diff = j.departure - now
                    if (diff in 1..3 * 3_600_000L) {
                        Text(Fmt.until(j.departure, now), style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            StatusLine(j)
            Text(
                stringResource(R.string.train_summary, j.trainsSummary, Fmt.duration(j.durationSec)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
fun ErrorCard(text: String) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Spacer(Modifier.width(8.dp))
            Text(text, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
        }
    }
}

/**
 * Диалог выбора вокзала: ближайший по GPS, недавние и поиск по названию.
 * @param showGps строка «Ближайший вокзал (GPS)»: нужна для «Откуда», для «Куда» бессмысленна
 */
@Composable
fun StationPickerDialog(
    title: String,
    onDismiss: () -> Unit,
    onPick: (Station) -> Unit,
    showGps: Boolean = true,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val recents = remember { Prefs(context).recents }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Station>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var nearest by remember { mutableStateOf<Pair<Station, Double>?>(null) }
    var locating by remember { mutableStateOf(false) }
    var locateMsg by remember { mutableStateOf<String?>(null) }
    val status by Timetable.status.collectAsState()

    fun doLocate() {
        locating = true
        locateMsg = null
        scope.launch {
            val r = catching { TrainRepository.nearestStation(context) }.getOrNull()
            locating = false
            if (r == null) locateMsg = context.getString(R.string.locate_no_location) else nearest = r
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Locator.hasPermission(context)) doLocate() else locateMsg = context.getString(R.string.locate_no_permission)
    }

    LaunchedEffect(query) {
        if (query.trim().length < 2) {
            results = emptyList(); error = null
            return@LaunchedEffect
        }
        delay(150)
        loading = true
        try {
            results = Timetable.searchStations(context, query.trim())
            error = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        } finally {
            loading = false
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(0.94f).heightIn(max = 640.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Text(title, style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, stringResource(R.string.clear)) }
                    },
                    placeholder = { Text(stringResource(R.string.picker_hint)) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))

                Box(Modifier.fillMaxWidth().weight(1f, fill = false)) {
                    if (query.trim().length < 2) {
                        // Быстрый выбор: GPS + недавние
                        LazyColumn {
                            if (showGps) item {
                                PickRow(
                                    icon = { Icon(Icons.Filled.LocationOn, null, tint = MaterialTheme.colorScheme.primary) },
                                    title = nearest?.first?.name
                                        ?: stringResource(if (locating) R.string.locating else R.string.nearest_gps),
                                    subtitle = nearest?.second?.let { stringResource(R.string.distance_from_you, Fmt.distance(it)) }
                                        ?: locateMsg,
                                    onClick = {
                                        val n = nearest
                                        when {
                                            n != null -> onPick(n.first)
                                            locating -> Unit
                                            Locator.hasPermission(context) -> doLocate()
                                            else -> permission.launch(
                                                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                                            )
                                        }
                                    },
                                )
                                HorizontalDivider()
                            }
                            if (recents.isNotEmpty()) {
                                item {
                                    Text(
                                        stringResource(R.string.recent),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                                    )
                                }
                                items(recents, key = { "r" + it.id }) { st ->
                                    PickRow(
                                        icon = { Icon(Icons.Filled.History, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) },
                                        title = st.name,
                                        onClick = { onPick(st) },
                                    )
                                }
                            }
                        }
                    } else when {
                        loading && results.isEmpty() -> Column(Modifier.fillMaxWidth()) {
                            status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(4.dp)) }
                            repeat(5) { StationRowSkeleton() }
                        }
                        error != null -> Text(error!!, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                        results.isEmpty() -> Text(
                            stringResource(R.string.nothing_found),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(8.dp),
                        )
                        else -> LazyColumn {
                            items(results, key = { it.id }) { st ->
                                PickRow(icon = null, title = st.name, onClick = { onPick(st) })
                                HorizontalDivider()
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                }
            }
        }
    }
}

@Composable
private fun PickRow(icon: (@Composable () -> Unit)?, title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            icon()
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
