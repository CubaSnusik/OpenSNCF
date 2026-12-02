package com.opensncf.app.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Train
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import com.opensncf.app.data.Prefs
import com.opensncf.app.widget.GeoScheduler
import com.opensncf.app.widget.WidgetUpdater

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        GeoScheduler.apply(this)
        setContent { OpenSncfTheme { App() } }
    }

    override fun onResume() {
        super.onResume()
        WidgetUpdater.renderAll(this)
    }
}

@Composable
private fun App() {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var visits by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavItem(tab == 0, "Поезд", { Icon(Icons.Filled.Train, null) }) { tab = 0 }
                NavItem(tab == 1, "Расписание", { Icon(Icons.Filled.Schedule, null) }) { tab = 1; visits++ }
                NavItem(tab == 2, "Ещё", { Icon(Icons.Filled.MoreHoriz, null) }) { tab = 2 }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Плашка «Доступна новая версия» над всеми вкладками
            UpdateBanner()
            // Плавный переход между вкладками
            AnimatedContent(
                modifier = Modifier.weight(1f),
                targetState = tab,
                transitionSpec = {
                    val dir = if (targetState > initialState) 1 else -1
                    (fadeIn(tween(220)) + slideInHorizontally(tween(260)) { it / 8 * dir }) togetherWith
                        fadeOut(tween(150))
                },
                label = "tabs",
            ) { t ->
                when (t) {
                    0 -> HomeScreen(prefs)
                    1 -> ScheduleScreen(prefs, visits)
                    else -> SettingsScreen(prefs)
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NavItem(
    selected: Boolean,
    label: String,
    icon: @Composable () -> Unit,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = icon,
        label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
    )
}
