package com.opensncf.app.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opensncf.app.R
import com.opensncf.app.data.AppLocale
import com.opensncf.app.data.Fmt
import com.opensncf.app.data.Locator
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.TrainRepository
import com.opensncf.app.data.TrainRepository.LocateResult
import com.opensncf.app.data.catching
import com.opensncf.app.widget.GeoScheduler
import com.opensncf.app.widget.WidgetUpdater
import kotlinx.coroutines.launch

private const val STEPS = 4

/** Мастер первого запуска: язык → маршрут → разрешения → виджет. */
@Composable
fun Onboarding(prefs: Prefs, onDone: () -> Unit) {
    // Шаг хранится в настройках: после смены языка экран пересоздаётся и должен вернуться сюда же
    var step by remember { mutableIntStateOf(prefs.onboardingStep.coerceIn(0, STEPS - 1)) }
    fun go(s: Int) {
        step = s
        prefs.onboardingStep = s
    }
    var routeVersion by remember { mutableIntStateOf(0) }
    val routeReady = remember(routeVersion) { prefs.isConfigured }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
    ) {
        Text(
            stringResource(R.string.step_of, step + 1, STEPS),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        LinearProgressIndicator(progress = { (step + 1f) / STEPS }, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))

        AnimatedContent(
            targetState = step,
            transitionSpec = {
                val dir = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(280)) { it / 4 * dir } + fadeIn(tween(280))) togetherWith fadeOut(tween(150))
            },
            label = "onboarding",
            modifier = Modifier.weight(1f),
        ) { s ->
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                when (s) {
                    0 -> WelcomeStep()
                    1 -> RouteStep(prefs, onChanged = { routeVersion++ })
                    2 -> PermissionsStep(prefs)
                    else -> WidgetStep()
                }
            }
        }

        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) TextButton(onClick = { go(step - 1) }) { Text(stringResource(R.string.back)) }
            Spacer(Modifier.weight(1f))
            if (step == 1 && !routeReady) {
                TextButton(onClick = { go(step + 1) }) { Text(stringResource(R.string.skip)) }
                Spacer(Modifier.width(8.dp))
            }
            Button(
                enabled = step != 1 || routeReady,
                onClick = {
                    if (step < STEPS - 1) go(step + 1)
                    else {
                        prefs.onboardingStep = 0
                        prefs.onboardingDone = true
                        onDone()
                    }
                },
            ) { Text(stringResource(if (step < STEPS - 1) R.string.next else R.string.start)) }
        }
    }
}

@Composable
private fun StepHeader(title: String, text: String) {
    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(8.dp))
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(Modifier.height(20.dp))
}

/** Шаг 1: приветствие и язык. */
@Composable
private fun WelcomeStep() {
    val context = LocalContext.current
    TrainImage(null, Modifier.fillMaxWidth(), animateArrival = true)
    Spacer(Modifier.height(20.dp))
    StepHeader(stringResource(R.string.ob_welcome_title), stringResource(R.string.ob_welcome_text))
    Text(stringResource(R.string.language), style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(8.dp))
    val current = AppLocale.get(context)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for ((tag, label) in languageOptions()) {
            val selected = current == tag
            Surface(
                onClick = {
                    if (!selected) {
                        AppLocale.set(context, tag)
                        (context as? Activity)?.recreate()
                    }
                },
                shape = RoundedCornerShape(16.dp),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    if (selected) Icon(Icons.Filled.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

/** Шаг 2: маршрут. */
@Composable
private fun RouteStep(prefs: Prefs, onChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    val from = remember(version) { prefs.from }
    val to = remember(version) { prefs.to }
    var picker by remember { mutableStateOf<Int?>(null) }
    var locating by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }

    fun changed() {
        version++
        onChanged()
        WidgetUpdater.renderAllAsync(context)
    }

    fun locate() {
        locating = true
        scope.launch {
            val r = catching { TrainRepository.locateAndApply(context, explicit = true) }.getOrElse { LocateResult.NoLocation }
            locating = false
            info = when (r) {
                is LocateResult.Changed, is LocateResult.Same -> null
                LocateResult.NoPermission -> context.getString(R.string.locate_no_permission)
                LocateResult.NoLocation -> context.getString(R.string.locate_no_location)
                LocateResult.FarFromMyPlaces -> context.getString(R.string.locate_far)
                is LocateResult.TooFar -> context.getString(R.string.locate_too_far, r.nearest.name, Fmt.distance(r.meters))
            }
            changed()
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Locator.hasPermission(context)) locate() else info = context.getString(R.string.locate_no_permission)
    }

    StepHeader(stringResource(R.string.ob_route_title), stringResource(R.string.ob_route_text))
    RouteCard(
        from = from, to = to, locating = locating,
        onPickFrom = { picker = 0 }, onPickTo = { picker = 1 },
        onSwap = { prefs.swap(); changed() },
        onLocate = {
            if (Locator.hasPermission(context)) locate()
            else permission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        },
    )
    Spacer(Modifier.height(12.dp))
    AssistChip(
        onClick = { prefs.from = EXAMPLE_FROM; prefs.to = EXAMPLE_TO; changed() },
        label = { Text(stringResource(R.string.example_route)) },
    )
    info?.let { Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }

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

/** Шаг 3: разрешения. Все необязательные, у каждого пояснение и статус. */
@Composable
private fun PermissionsStep(prefs: Prefs) {
    val context = LocalContext.current
    val perms = rememberPermState()
    var autoGeo by remember { mutableStateOf(prefs.autoGeo) }
    var platformsMobile by remember { mutableStateOf(prefs.platformsOnMobile) }

    val fg = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    val bg = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Perms.openAppSettings(context)
    }
    fun askLocation() = fg.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))

    StepHeader(stringResource(R.string.ob_perms_title), stringResource(R.string.ob_perms_text))

    PermissionRow(
        Icons.Filled.MyLocation,
        stringResource(R.string.perm_location),
        stringResource(R.string.ob_perm_location_desc),
        done = perms.location,
        onAction = { askLocation() },
    )
    SwitchRow(
        Icons.Filled.SwapVert,
        stringResource(R.string.auto_geo_title),
        stringResource(R.string.ob_perm_auto_desc),
        checked = autoGeo,
        onChange = { on ->
            autoGeo = on
            prefs.autoGeo = on
            UiSignals.prefsChanged()
            GeoScheduler.apply(context)
            if (on && !perms.location) askLocation()
        },
    )
    AnimatedVisibility(visible = autoGeo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        PermissionRow(
            Icons.Filled.LocationOn,
            stringResource(R.string.issue_bg_title),
            stringResource(R.string.perm_bg_location),
            done = perms.bgLocation,
            enabled = perms.location,
            actionLabel = stringResource(R.string.open),
            onAction = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) bg.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
            },
        )
    }
    PermissionRow(
        Icons.Filled.Alarm,
        stringResource(R.string.exact_title),
        stringResource(R.string.ob_perm_exact_desc),
        done = perms.exactAlarms,
        onAction = { Perms.openExactAlarms(context) },
    )
    PermissionRow(
        Icons.Filled.BatteryChargingFull,
        stringResource(R.string.battery_row_title),
        stringResource(R.string.ob_perm_battery_desc),
        done = perms.batteryUnrestricted,
        onAction = { Perms.openBattery(context) },
    )
    if (Perms.isHuawei) {
        PermissionRow(
            Icons.Filled.PhoneAndroid,
            stringResource(R.string.huawei_launch_title),
            stringResource(R.string.huawei_launch_desc),
            done = false,
            actionLabel = stringResource(R.string.open),
            onAction = { Perms.openHuaweiAppLaunch(context) },
        )
    }
    SwitchRow(
        Icons.Filled.SignalCellularAlt,
        stringResource(R.string.platforms_mobile_title),
        stringResource(R.string.ob_perm_platforms_desc),
        checked = platformsMobile,
        onChange = { platformsMobile = it; prefs.platformsOnMobile = it },
    )
}

/** Шаг 4: виджет. */
@Composable
private fun WidgetStep() {
    val context = LocalContext.current
    val perms = rememberPermState()
    StepHeader(stringResource(R.string.ob_widget_title), stringResource(R.string.ob_widget_text))
    TrainImage(null, Modifier.fillMaxWidth(), animateArrival = true)
    Spacer(Modifier.height(20.dp))
    if (perms.hasWidgets) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.CheckCircle, null, tint = StatusOkColor)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.widget_added), style = MaterialTheme.typography.titleMedium)
        }
    } else {
        FilledTonalButton(onClick = { Perms.requestPinWidget(context) }) {
            Icon(Icons.Filled.Widgets, null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.add_widget))
        }
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.ob_widget_manual), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
