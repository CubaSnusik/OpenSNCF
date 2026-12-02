package com.opensncf.app.ui

import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.opensncf.app.R
import com.opensncf.app.data.AppLocale
import com.opensncf.app.data.GtfsIndex
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.Timetable
import com.opensncf.app.data.Updater
import com.opensncf.app.data.catching
import com.opensncf.app.widget.GeoScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(prefs: Prefs, onRunSetup: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val perms = rememberPermState()

    var message by remember { mutableStateOf<String?>(null) }
    var index by remember { mutableStateOf<GtfsIndex?>(Timetable.loadedIndex()) }
    val status by Timetable.status.collectAsState()
    var autoGeo by remember { mutableStateOf(prefs.autoGeo) }
    var platformsMobile by remember { mutableStateOf(prefs.platformsOnMobile) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateMsg by remember { mutableStateOf<String?>(null) }

    val bgPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Perms.openAppSettings(context)
    }
    val fgPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}

    fun setAutoGeo(on: Boolean) {
        autoGeo = on
        prefs.autoGeo = on
        UiSignals.prefsChanged()
        GeoScheduler.apply(context)
        if (on && !perms.location) {
            fgPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    fun loadIndex(force: Boolean) {
        message = null
        scope.launch {
            try {
                index = Timetable.index(context, forceDownload = force)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = e.message
            }
        }
    }
    LaunchedEffect(Unit) { if (index == null) loadIndex(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.more_title), style = MaterialTheme.typography.headlineSmall)

        // ---- Язык ----
        SettingsCard(stringResource(R.string.language)) {
            val current = AppLocale.get(context)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for ((tag, label) in languageOptions()) {
                    FilterChip(
                        selected = current == tag,
                        onClick = {
                            if (current != tag) {
                                AppLocale.set(context, tag)
                                (context as? Activity)?.recreate() // перерисовать всё на новом языке
                            }
                        },
                        label = { Text(label) },
                    )
                }
            }
        }

        // ---- Авто-направление ----
        SettingsCard(stringResource(R.string.auto_geo_title)) {
            SwitchRow(
                Icons.Filled.SwapVert,
                stringResource(R.string.auto_geo_title),
                stringResource(R.string.auto_geo_desc),
                checked = autoGeo,
                onChange = { setAutoGeo(it) },
            )
            AnimatedVisibility(visible = autoGeo) {
                Column {
                    PermissionRow(
                        Icons.Filled.MyLocation,
                        stringResource(R.string.perm_location),
                        stringResource(R.string.ob_perm_location_desc),
                        done = perms.location,
                        onAction = {
                            fgPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        },
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        PermissionRow(
                            Icons.Filled.LocationOn,
                            stringResource(R.string.issue_bg_title),
                            stringResource(R.string.perm_bg_location),
                            done = perms.bgLocation,
                            enabled = perms.location,
                            actionLabel = stringResource(R.string.open),
                            onAction = { bgPermission.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                        )
                    }
                }
            }
        }

        // ---- Работа в фоне и платформы ----
        SettingsCard(stringResource(R.string.battery_title)) {
            PermissionRow(
                Icons.Filled.Alarm,
                stringResource(R.string.exact_title),
                stringResource(R.string.exact_desc),
                done = perms.exactAlarms,
                onAction = { Perms.openExactAlarms(context) },
            )
            PermissionRow(
                Icons.Filled.BatteryChargingFull,
                stringResource(R.string.battery_row_title),
                stringResource(R.string.battery_desc),
                done = perms.batteryUnrestricted,
                onAction = { Perms.openBattery(context) },
            )
            if (Perms.isHuawei) {
                // Проверить эту настройку EMUI из приложения нельзя — только открыть нужный экран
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
                stringResource(R.string.platforms_mobile_desc),
                checked = platformsMobile,
                onChange = { platformsMobile = it; prefs.platformsOnMobile = it },
            )
        }

        // ---- Данные ----
        SettingsCard(stringResource(R.string.schedule_data_title)) {
            Text(stringResource(R.string.schedule_data_desc), style = MaterialTheme.typography.bodySmall)
            val idx = index
            Text(
                when {
                    status != null -> status!!
                    idx == null -> stringResource(R.string.data_not_loaded)
                    else -> stringResource(
                        R.string.data_loaded,
                        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(idx.builtAt)),
                        idx.tripId.size,
                    )
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp),
            )
            AnimatedVisibility(visible = status != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
            }
            TextButton(enabled = status == null, onClick = { loadIndex(true) }) { Text(stringResource(R.string.update_now)) }
        }

        message?.let { ErrorCard(it) }

        // ---- Виджет ----
        SettingsCard(stringResource(R.string.widget_title)) {
            Text(stringResource(R.string.widget_desc), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = { Perms.requestPinWidget(context) }, modifier = Modifier.padding(top = 8.dp)) {
                Text(stringResource(R.string.add_widget))
            }
        }

        // ---- О приложении / обновления ----
        SettingsCard(stringResource(R.string.about_title)) {
            Text(stringResource(R.string.version, Updater.currentVersion), style = MaterialTheme.typography.bodyMedium)
            updateMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            TextButton(enabled = !checkingUpdate, onClick = {
                checkingUpdate = true
                updateMsg = null
                scope.launch {
                    catching { Updater.check(context, force = true) }
                        .onSuccess { r ->
                            UpdateState.release.value = r
                            UpdateState.dismissed.value = false
                            updateMsg = if (r != null) context.getString(R.string.update_available_top, r.version)
                            else context.getString(R.string.latest_installed)
                        }
                        .onFailure { updateMsg = context.getString(R.string.check_failed, it.message ?: "") }
                    checkingUpdate = false
                }
            }) { Text(stringResource(if (checkingUpdate) R.string.checking else R.string.check_updates)) }
            TextButton(onClick = onRunSetup) { Text(stringResource(R.string.setup_again)) }
        }
    }
}

/** Варианты языка: «как в системе» + каждый язык своим названием. */
@Composable
fun languageOptions(): List<Pair<String, String>> = listOf(
    AppLocale.SYSTEM to stringResource(R.string.lang_system),
    "en" to "English",
    "ru" to "Русский",
    "fr" to "Français",
)

@Composable
private fun SettingsCard(title: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}
