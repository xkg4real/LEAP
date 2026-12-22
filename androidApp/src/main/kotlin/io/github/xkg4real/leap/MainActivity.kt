package io.github.xkg4real.leap

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.followup.Reminders
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private val model by viewModels<ConceptModel> {
        viewModelFactory { initializer { ConceptModel(application) } }
    }
    private val navigation by viewModels<Navigation>()
    private var resumeCount by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep financial details out of the Android recent-apps thumbnail.
        if (android.os.Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleNotification(intent)
        setContent {
            ConceptTheme(model.state.mode) {
                val bg = backdrop.toArgb()
                val darkIcons = ink.luminance() < backdrop.luminance()
                LaunchedEffect(bg, darkIcons) {
                    val style = if (darkIcons) SystemBarStyle.light(0, bg) else SystemBarStyle.dark(0)
                    enableEdgeToEdge(style, style)
                }
                LaunchedEffect(resumeCount) {
                    model.syncReminders()
                    while (true) {
                        model.refreshDay()
                        delay(60_000)
                    }
                }
                LaunchedEffect(navigation.pendingReminder, model.state.demo, model.loading, model.saving, model.loadFailed) {
                    if (!model.loading && !model.saving && !model.loadFailed) {
                        navigation.openReminder(model)
                    }
                }
                CompositionLocalProvider(LocalResumeCount provides resumeCount) {
                    GlassApp(model, navigation)
                }
            }
        }
    }

    private fun handleNotification(intent: Intent) {
        when (intent.action) {
            Reminders.SHOW_FOLLOW_UPS -> navigation.pendingReminder =
                ReminderTarget.FollowUps(intent.getStringExtra(Reminders.EXTRA_RECORD_ID))
            Reminders.SHOW_ACTIVITY -> navigation.pendingReminder = ReminderTarget.Activity
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNotification(intent)
    }

    override fun onResume() {
        super.onResume()
        resumeCount++
    }
}
