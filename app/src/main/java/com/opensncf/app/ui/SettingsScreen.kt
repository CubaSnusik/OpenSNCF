package com.opensncf.app.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.Card
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.opensncf.app.data.GtfsIndex
import com.opensncf.app.data.Locator
import com.opensncf.app.data.Prefs
import com.opensncf.app.data.Timetable
import com.opensncf.app.data.Updater
import com.opensncf.app.data.catching
import com.opensncf.app.widget.GeoScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(prefs: Prefs) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var message by remember { mutableStateOf<String?>(null) }
    var index by remember { mutableStateOf<GtfsIndex?>(Timetable.loadedIndex()) }
    val status by Timetable.status.collectAsState()

    val alarmManager = remember { context.getSystemService(AlarmManager::class.java) }
    fun exactAllowed() = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms()
    var exactOk by remember { mutableStateOf(exactAllowed()) }
    var autoGeo by remember { mutableStateOf(prefs.autoGeo) }
    var platformsMobile by remember { mutableStateOf(prefs.platformsOnMobile) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateMsg by remember { mutableStateOf<String?>(null) }
    var locOk by remember { mutableStateOf(Locator.hasPermission(context)) }
    var bgOk by remember { mutableStateOf(Locator.hasBackground(context)) }

    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        exactOk = exactAllowed()
        locOk = Locator.hasPermission(context)
        bgOk = Locator.hasBackground(context)
    }

    val bgPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        bgOk = Locator.hasBackground(context)
    }
    val fgPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        locOk = Locator.hasPermission(context)
    }

    fun setAutoGeo(on: Boolean) {
        autoGeo = on
        prefs.autoGeo = on
        GeoScheduler.apply(context)
        if (on && !locOk) {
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
        Text("Ещё", style = MaterialTheme.typography.headlineSmall)

        // ---- Авто-режим ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Авто-направление по GPS", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(checked = autoGeo, onCheckedChange = { setAutoGeo(it) })
                }
                Text(
                    "Каждые 20 минут и после прибытия поезда приложение смотрит, у какого из ваших вокзалов вы находитесь, " +
                        "и само разворачивает маршрут. Больше не нужно ничего переключать вручную.",
                    style = MaterialTheme.typography.bodySmall,
                )
                if (autoGeo) {
                    PermissionStep(
                        done = locOk,
                        text = "Доступ к геолокации",
                        action = "Разрешить",
                        onAction = {
                            fgPermission.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                        },
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        PermissionStep(
                            done = bgOk,
                            text = "Геолокация в фоне: выберите «Разрешить в любом режиме»",
                            action = "Открыть",
                            enabled = locOk,
                            onAction = { bgPermission.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) },
                        )
                    }
                }
            }
        }

        // ---- Платформы ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Платформы через мобильный интернет", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Switch(checked = platformsMobile, onCheckedChange = { platformsMobile = it; prefs.platformsOnMobile = it })
                }
                Text(
                    "SNCF объявляет платформу примерно за 20 минут до отправления. Данные о платформах весят около 14 МБ, " +
                        "поэтому по Wi-Fi они загружаются сами, а через мобильный интернет только если включить эту " +
                        "настройку. Без неё в приложении у ближайшего поезда будет кнопка «Загрузить платформу».",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }

        // ---- Точное обновление виджета ----
        if (!exactOk) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Точное время на виджете", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Разрешите «Будильники и напоминания», чтобы виджет переключался на следующий поезд " +
                            "ровно в момент отправления.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    FilledTonalButton(onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            context.startActivity(
                                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${context.packageName}")),
                            )
                        }
                    }) { Text("Разрешить") }
                }
            }
        }

        // ---- Данные ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Расписание", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Открытые данные SNCF (TGV INOUI, OUIGO, Intercités, TER) и задержки в реальном времени " +
                        "с transport.data.gouv.fr. Без регистрации. Обновляется само раз в 3 дня.",
                    style = MaterialTheme.typography.bodySmall,
                )
                val idx = index
                Text(
                    when {
                        status != null -> status!!
                        idx == null -> "Ещё не загружено"
                        else -> "Загружено " + SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(idx.builtAt)) +
                            ", ${idx.tripId.size} рейсов"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                AnimatedVisibility(visible = status != null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
                }
                TextButton(enabled = status == null, onClick = { loadIndex(true) }) { Text("Обновить сейчас") }
            }
        }

        message?.let { ErrorCard(it) }

        // ---- О приложении / обновления ----
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("О приложении", style = MaterialTheme.typography.titleMedium)
                Text("Версия ${Updater.currentVersion}", style = MaterialTheme.typography.bodyMedium)
                updateMsg?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                TextButton(enabled = !checkingUpdate, onClick = {
                    checkingUpdate = true
                    updateMsg = null
                    scope.launch {
                        catching { Updater.check(context, force = true) }
                            .onSuccess { r ->
                                UpdateState.release.value = r
                                UpdateState.dismissed.value = false
                                updateMsg = if (r != null) "Доступна версия ${r.version}, кнопка обновления вверху экрана"
                                else "Установлена последняя версия"
                            }
                            .onFailure { updateMsg = "Не удалось проверить: ${it.message}" }
                        checkingUpdate = false
                    }
                }) { Text(if (checkingUpdate) "Проверяю…" else "Проверить обновления") }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Виджет", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Долгое нажатие на рабочий стол, затем Виджеты и OpenSNCF «Мой поезд». " +
                        "Кнопки на виджете: маркер определяет вокзал по GPS, стрелки меняют направление, " +
                        "круговая стрелка обновляет данные. Если уменьшить виджет, он станет компактным, без картинки поезда.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

@Composable
private fun PermissionStep(done: Boolean, text: String, action: String, enabled: Boolean = true, onAction: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            if (done) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
            null,
            tint = if (done) StatusKindOk else MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        if (!done) TextButton(enabled = enabled, onClick = onAction) { Text(action) }
    }
}

private val StatusKindOk = com.opensncf.app.data.StatusKind.OK.color()
