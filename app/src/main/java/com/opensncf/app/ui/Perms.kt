package com.opensncf.app.ui

import android.app.AlarmManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.opensncf.app.R
import com.opensncf.app.data.Locator
import com.opensncf.app.widget.TrainWidgetProvider
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Состояние разрешений и системных настроек, от которых зависит работа приложения. */
data class PermState(
    val location: Boolean,
    /** Выдана точная геолокация (а не только приблизительная). */
    val precise: Boolean,
    val bgLocation: Boolean,
    val locationOn: Boolean,
    val exactAlarms: Boolean,
    val batteryUnrestricted: Boolean,
    val hasWidgets: Boolean,
)

object Perms {
    fun read(context: Context) = PermState(
        location = Locator.hasPermission(context),
        precise = context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED,
        bgLocation = Locator.hasBackground(context),
        locationOn = locationOn(context),
        exactAlarms = exactAlarms(context),
        batteryUnrestricted = batteryUnrestricted(context),
        hasWidgets = hasWidgets(context),
    )

    fun exactAlarms(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()

    fun batteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) ?: true

    fun locationOn(context: Context): Boolean {
        val lm = context.getSystemService(LocationManager::class.java) ?: return true
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) lm.isLocationEnabled else true
    }

    fun hasWidgets(context: Context): Boolean =
        AppWidgetManager.getInstance(context)
            .getAppWidgetIds(ComponentName(context, TrainWidgetProvider::class.java)).isNotEmpty()

    private fun start(context: Context, intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { openAppSettings(context) }
    }

    fun openAppSettings(context: Context) {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    fun openExactAlarms(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            start(context, Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")))
        }
    }

    /**
     * Снять оптимизацию батареи: сразу системное окно «Разрешить работу в фоне?».
     * Если окно недоступно — список оптимизации батареи, потом экран «О приложении».
     */
    fun openBattery(context: Context) {
        val pkg = Uri.parse("package:${context.packageName}")
        val candidates = listOf(
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg),
            Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
        if (!tryStart(context, candidates)) openAppSettings(context)
    }

    /** Huawei/Honor (EMUI): своя система «Запуск приложений», без неё фоновые задачи засыпают. */
    val isHuawei: Boolean
        get() = Build.MANUFACTURER.equals("HUAWEI", ignoreCase = true) || Build.MANUFACTURER.equals("HONOR", ignoreCase = true)

    /**
     * Открыть экран EMUI «Запуск приложений». На EMUI 12 он закрыт для сторонних приложений
     * (разрешение signature|privileged), тогда открываем раздел «Батарея», где этот пункт есть.
     */
    fun openHuaweiAppLaunch(context: Context) {
        val sm = "com.huawei.systemmanager"
        val candidates = listOf(
            "$sm.startupmgr.ui.StartupNormalAppListActivity",   // EMUI 9–12
            "$sm.appcontrol.activity.StartupAppControlActivity", // EMUI 8
            "$sm.optimize.process.ProtectActivity",              // старые EMUI
        ).map { Intent().setComponent(ComponentName(sm, it)) } +
            Intent(Intent.ACTION_POWER_USAGE_SUMMARY)            // хотя бы раздел «Батарея»
        if (!tryStart(context, candidates)) openAppSettings(context)
    }

    /** Запустить первый экран из списка, который есть на этом телефоне. */
    private fun tryStart(context: Context, intents: List<Intent>): Boolean {
        for (intent in intents) {
            val ok = runCatching {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }.isSuccess
            if (ok) return true
        }
        return false
    }

    fun openLocationSettings(context: Context) = start(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

    /** Предложить добавить виджет на рабочий стол (если лаунчер умеет). */
    fun requestPinWidget(context: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(context)
        if (!mgr.isRequestPinAppWidgetSupported) return false
        return mgr.requestPinAppWidget(ComponentName(context, TrainWidgetProvider::class.java), null, null)
    }
}

/** Сигнал «настройки поменялись» (например, авто-направление): плашки перерисовываются сразу. */
object UiSignals {
    val prefsVersion = androidx.compose.runtime.mutableIntStateOf(0)
    fun prefsChanged() { prefsVersion.intValue++ }
}

/** Последнее известное состояние: новый экран показывает его сразу, без опроса системы. */
@Volatile private var lastPermState: PermState? = null

/**
 * Состояние разрешений, обновляется при каждом возврате в приложение (например, из настроек).
 * Опрос системных служб (будильники, батарея, геолокация, виджеты) идёт в фоне,
 * чтобы не тормозить анимации при входе на экран.
 */
@Composable
fun rememberPermState(): PermState {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(lastPermState ?: Perms.read(context).also { lastPermState = it }) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        scope.launch {
            val fresh = withContext(Dispatchers.IO) { Perms.read(context) }
            lastPermState = fresh
            if (fresh != state) state = fresh
        }
    }
    return state
}

/** Строка «разрешение»: иконка, название, пояснение и кнопка или галочка. */
@Composable
fun PermissionRow(
    icon: ImageVector,
    title: String,
    description: String,
    done: Boolean,
    onAction: () -> Unit,
    actionLabel: String = stringResource(R.string.allow),
    enabled: Boolean = true,
) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        if (done) {
            Icon(Icons.Filled.CheckCircle, stringResource(R.string.granted), tint = StatusOkColor, modifier = Modifier.size(28.dp))
        } else {
            FilledTonalButton(onClick = onAction, enabled = enabled) { Text(actionLabel) }
        }
    }
}

/** Строка с переключателем (для настроек, которые не являются системными разрешениями). */
@Composable
fun SwitchRow(icon: ImageVector, title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
