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

/** Состояние разрешений и системных настроек, от которых зависит работа приложения. */
data class PermState(
    val location: Boolean,
    val bgLocation: Boolean,
    val locationOn: Boolean,
    val exactAlarms: Boolean,
    val batteryUnrestricted: Boolean,
    val hasWidgets: Boolean,
)

object Perms {
    fun read(context: Context) = PermState(
        location = Locator.hasPermission(context),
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

    /** Экран «О приложении»: там на всех прошивках есть пункт «Батарея» → «Без ограничений». */
    fun openBattery(context: Context) = openAppSettings(context)

    fun openLocationSettings(context: Context) = start(context, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))

    /** Предложить добавить виджет на рабочий стол (если лаунчер умеет). */
    fun requestPinWidget(context: Context): Boolean {
        val mgr = AppWidgetManager.getInstance(context)
        if (!mgr.isRequestPinAppWidgetSupported) return false
        return mgr.requestPinAppWidget(ComponentName(context, TrainWidgetProvider::class.java), null, null)
    }
}

/** Состояние разрешений, обновляется при каждом возврате в приложение (например, из настроек). */
@Composable
fun rememberPermState(): PermState {
    val context = LocalContext.current
    var state by remember { mutableStateOf(Perms.read(context)) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { state = Perms.read(context) }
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
