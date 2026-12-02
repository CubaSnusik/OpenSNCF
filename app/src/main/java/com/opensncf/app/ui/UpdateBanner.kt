package com.opensncf.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.opensncf.app.R
import androidx.compose.ui.res.stringResource
import com.opensncf.app.data.Updater
import com.opensncf.app.data.catching
import kotlinx.coroutines.launch
import java.io.File

/** Общее состояние обновления: плашка сверху и кнопка в «Ещё» видят одно и то же. */
object UpdateState {
    val release = mutableStateOf<Updater.Release?>(null)
    /** Плашку скрыли крестиком (до перезапуска или до ручной проверки). */
    val dismissed = mutableStateOf(false)
}

/** Плашка «Доступна версия X» над всеми вкладками. */
@Composable
fun UpdateBanner() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var release by UpdateState.release
    var dismissed by UpdateState.dismissed
    var progress by remember { mutableStateOf<Float?>(null) } // null = не качаем
    var error by remember { mutableStateOf<String?>(null) }
    var downloaded by remember { mutableStateOf<File?>(null) }

    LaunchedEffect(Unit) {
        if (release == null) release = Updater.cached(context)
        catching { Updater.check(context) }.onSuccess { release = it }
    }

    fun installOrAskPermission(file: File) {
        if (Updater.canInstall(context)) {
            Updater.install(context, file)
        } else {
            error = context.getString(R.string.allow_install_hint)
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    fun start(r: Updater.Release) {
        downloaded?.takeIf { it.exists() }?.let { installOrAskPermission(it); return }
        error = null
        progress = 0f
        scope.launch {
            catching { Updater.download(context, r) { progress = it } }
                .onSuccess { file ->
                    downloaded = file
                    progress = null
                    installOrAskPermission(file)
                }
                .onFailure {
                    progress = null
                    error = it.message ?: context.getString(R.string.download_failed)
                }
        }
    }

    val r = release
    AnimatedVisibility(
        visible = r != null && !dismissed,
        enter = expandVertically(),
        exit = shrinkVertically(),
    ) {
        if (r == null) return@AnimatedVisibility
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
        ) {
            Column(Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.SystemUpdate, null)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.update_available, r.version), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        val sizeMb = if (r.size > 0) stringResource(R.string.update_size, r.size / 1_048_576.0) else ""
                        Text(stringResource(R.string.update_installed, Updater.currentVersion, sizeMb), style = MaterialTheme.typography.bodySmall)
                    }
                    if (progress == null) {
                        IconButton(onClick = { dismissed = true }) { Icon(Icons.Filled.Close, stringResource(R.string.hide)) }
                    }
                }
                r.notes.lineSequence().firstOrNull { it.isNotBlank() }?.let {
                    Text(
                        it.trim().removePrefix("-").removePrefix("*").trim(),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        modifier = Modifier.padding(top = 4.dp, end = 12.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                val p = progress
                if (p != null) {
                    if (p >= 0f) LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(end = 12.dp))
                    else LinearProgressIndicator(Modifier.fillMaxWidth().padding(end = 12.dp))
                    Text(
                        if (p >= 0f) stringResource(R.string.downloading_pct, (p * 100).toInt()) else stringResource(R.string.downloading),
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                } else {
                    Button(onClick = { start(r) }) {
                        Text(stringResource(if (downloaded?.exists() == true) R.string.install else R.string.update))
                    }
                }
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp, end = 12.dp),
                    )
                }
            }
        }
    }
}
