package com.opensncf.app.ui

import android.content.Context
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.opensncf.app.R
import com.opensncf.app.data.AppLocale
import com.opensncf.app.data.Prefs
import com.opensncf.app.widget.GeoScheduler
import com.opensncf.app.widget.WidgetUpdater

class MainActivity : ComponentActivity() {

    /** Язык приложения (выбранный вручную или системный). */
    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLocale.wrap(newBase))
    }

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
    // Обновление со старой версии, где маршрут уже настроен: мастер не показываем
    if (!prefs.onboardingDone && prefs.isConfigured && prefs.onboardingStep == 0) prefs.onboardingDone = true
    var onboarding by remember { mutableStateOf(!prefs.onboardingDone) }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        AnimatedContent(targetState = onboarding, label = "root") { showSetup ->
            if (showSetup) {
                Onboarding(prefs, onDone = {
                    onboarding = false
                    WidgetUpdater.renderAll(context)
                })
            } else {
                MainTabs(prefs, onRunSetup = {
                    prefs.onboardingDone = false
                    prefs.onboardingStep = 0
                    onboarding = true
                })
            }
        }
    }
}

@Composable
private fun MainTabs(prefs: Prefs, onRunSetup: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var visits by rememberSaveable { mutableIntStateOf(0) }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavItem(tab == 0, stringResource(R.string.tab_train), { Icon(Icons.Filled.Train, null) }) { tab = 0 }
                NavItem(tab == 1, stringResource(R.string.tab_schedule), { Icon(Icons.Filled.Schedule, null) }) { tab = 1; visits++ }
                NavItem(tab == 2, stringResource(R.string.tab_more), { Icon(Icons.Filled.MoreHoriz, null) }) { tab = 2 }
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            // Плашки над всеми вкладками: новая версия и «что-то не работает»
            UpdateBanner()
            IssuesBanner(prefs)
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
                    else -> SettingsScreen(prefs, onRunSetup)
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
