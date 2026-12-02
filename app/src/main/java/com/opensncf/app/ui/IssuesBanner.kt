package com.opensncf.app.ui

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opensncf.app.R
import com.opensncf.app.data.Prefs

/** Что-то мешает приложению работать как задумано. */
private enum class Issue(val title: Int, val text: Int) {
    NO_LOCATION(R.string.issue_location_title, R.string.issue_location_text),
    NO_BG_LOCATION(R.string.issue_bg_title, R.string.issue_bg_text),
    APPROX_LOCATION(R.string.issue_approx_title, R.string.issue_approx_text),
    LOCATION_OFF(R.string.issue_gps_off_title, R.string.issue_gps_off_text),
    EXACT_ALARMS(R.string.issue_exact_title, R.string.issue_exact_text),
    BATTERY(R.string.issue_battery_title, R.string.issue_battery_text),
}

private fun activeIssues(p: PermState, prefs: Prefs): List<Issue> = buildList {
    val needsBackground = prefs.autoGeo || p.hasWidgets
    if (prefs.autoGeo) {
        when {
            !p.location -> add(Issue.NO_LOCATION)
            !p.bgLocation -> add(Issue.NO_BG_LOCATION)
            !p.locationOn -> add(Issue.LOCATION_OFF)
            !p.precise -> add(Issue.APPROX_LOCATION)
        }
    }
    if (p.hasWidgets && !p.exactAlarms) add(Issue.EXACT_ALARMS)
    if (needsBackground && !p.batteryUnrestricted) add(Issue.BATTERY)
}

/**
 * Плашки сверху «что-то не работает». Каждую можно скрыть крестиком;
 * скрытая вернётся, только если проблема пропадёт и потом появится снова.
 */
@Composable
fun IssuesBanner(prefs: Prefs) {
    val context = LocalContext.current
    val perms = rememberPermState()
    UiSignals.prefsVersion.intValue // подписка: переключили авто-направление — пересчитать плашки
    var dismissed by remember { mutableStateOf(prefs.dismissedIssues) }

    val active = activeIssues(perms, prefs)
    // Решённые проблемы забываем, чтобы при повторном появлении плашка снова показалась
    val stillRelevant = dismissed.filter { id -> active.any { it.name == id } }.toSet()
    if (stillRelevant != dismissed) {
        dismissed = stillRelevant
        prefs.dismissedIssues = stillRelevant
    }

    val fg = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    val bg = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) Perms.openAppSettings(context)
    }

    fun fix(issue: Issue) = when (issue) {
        Issue.NO_LOCATION -> fg.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        Issue.NO_BG_LOCATION -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            bg.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else Unit
        Issue.LOCATION_OFF -> Perms.openLocationSettings(context)
        // Повторный запрос точной: Android 12+ покажет окно «Изменить на точное местоположение»
        Issue.APPROX_LOCATION -> fg.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        Issue.EXACT_ALARMS -> Perms.openExactAlarms(context)
        Issue.BATTERY -> Perms.openBattery(context)
    }

    Column {
        for (issue in Issue.values()) {
            val visible = issue in active && issue.name !in dismissed
            // Только прозрачность: анимация высоты пересчитывала бы раскладку всего экрана каждый кадр
            AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
                IssueCard(
                    context = context,
                    issue = issue,
                    onFix = { fix(issue) },
                    onDismiss = {
                        dismissed = dismissed + issue.name
                        prefs.dismissedIssues = dismissed
                    },
                )
            }
        }
    }
}

@Composable
private fun IssueCard(context: Context, issue: Issue, onFix: () -> Unit, onDismiss: () -> Unit) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
    ) {
        Row(Modifier.padding(start = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.WarningAmber, null)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(issue.title), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(stringResource(issue.text), style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = onFix) { Text(stringResource(R.string.fix)) }
            IconButton(onClick = onDismiss) { Icon(Icons.Filled.Close, stringResource(R.string.hide)) }
        }
    }
}
