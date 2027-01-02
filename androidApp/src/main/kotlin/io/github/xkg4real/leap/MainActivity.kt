package io.github.xkg4real.leap

import android.app.ActivityManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.compose.ui.semantics.clearAndSetSemantics
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.followup.Reminders
import kotlinx.coroutines.delay
import java.time.LocalDate

class MainActivity : ComponentActivity() {
    private val model by viewModels<ConceptModel> {
        viewModelFactory { initializer { ConceptModel(application) } }
    }
    private val navigation by viewModels<Navigation>()
    private var resumeCount by mutableIntStateOf(0)
    /** Android 12L까지만 쓴다. 뒤로 가 있는 동안 최근 앱의 그림을 가린다. */
    private var away = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep financial details out of the Android recent-apps thumbnail. Older versions are covered in onPause.
        if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(false)
        if (savedInstanceState == null) handleNotification(intent)
        val launch = Opening.begin(this, fresh = savedInstanceState == null, urgent = navigation.pendingReminder != null,
            today = LocalDate.now().toEpochDay())?.let(::Launch)
        // 장면의 바탕이 짙은 초록이라 상태 표시줄의 글자를 밝게 시작한다.
        if (launch == null) enableEdgeToEdge() else enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        if (launch != null) uncover(launch)
        setContent {
            ConceptTheme(model.state.mode) {
                val bg = backdrop.toArgb()
                val darkIcons = ink.luminance() < backdrop.luminance() && launch?.parted != false
                LaunchedEffect(bg, darkIcons) {
                    val style = if (darkIcons) SystemBarStyle.light(0, bg) else SystemBarStyle.dark(0)
                    enableEdgeToEdge(style, style)
                    // 켜는 동안의 그림이 화면 뒤에 남지 않게 한다.
                    window.setBackgroundDrawable(bg.toDrawable())
                    // 화면을 찍지 않으므로 최근 앱 목록과 돌아오는 첫 장면에는 이 색만 보인다. 어두운 화면에서 하얗게 번쩍이지 않게 한다.
                    if (Build.VERSION.SDK_INT >= 33) {
                        setTaskDescription(ActivityManager.TaskDescription.Builder().setBackgroundColor(bg).build())
                    }
                }
                LaunchedEffect(launch) { launch?.run(ready = { !model.loading }) }
                LaunchedEffect(resumeCount) {
                    model.syncReminders()
                    while (true) {
                        // 가려진 동안 날이 바뀐 것까지 보면, 아직 못 본 오늘 할 일을 본 것으로 적어 아침 알림이 울리지 않는다.
                        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.refreshDay()
                        delay(60_000)
                    }
                }
                LaunchedEffect(navigation.pendingReminder, navigation.browsing, model.state.demo, model.loading, model.saving, model.loadFailed) {
                    // 브라우저 뒤의 대화를 옮기면 해지 카드가 결과를 읽지 못한다. 닫은 뒤에 연다.
                    if (navigation.browsing == null && !model.loading && !model.saving && !model.loadFailed) {
                        navigation.openReminder(model)
                    }
                }
                LookAhead(model)
                CompositionLocalProvider(LocalResumeCount provides resumeCount, LocalLaunch provides launch) {
                    Box(Modifier.skipping(launch)) {
                        val browsing = navigation.browsing
                        // 브라우저가 덮는 동안 화면 읽기가 뒤의 화면으로 넘어가지 않게 한다.
                        Box(if (browsing == null) Modifier else Modifier.clearAndSetSemantics {}) { GlassApp(model, navigation) }
                        if (browsing != null) cancelBrowser?.BrowserScreen(browsing.first, browsing.second) { end ->
                            navigation.browsed = browsing.first to end
                            navigation.browsing = null
                        }
                        if (launch != null) LaunchScene(launch)
                    }
                }
            }
        }
    }

    /** 시스템이 그리던 그림을 스스로 옅어지게 두지 않고 바로 걷어, 같은 그림에서 장면이 이어지게 한다. */
    private fun uncover(launch: Launch) {
        if (Build.VERSION.SDK_INT < 31) launch.uncovered = true
        else splashScreen.setOnExitAnimationListener { splash ->
            splash.remove()
            launch.uncovered = true
        }
    }

    private fun handleNotification(intent: Intent) {
        when (intent.action) {
            Reminders.SHOW_WATCH -> navigation.pendingReminder = ReminderTarget.Watch
            Reminders.SHOW_TODAY -> navigation.pendingReminder = ReminderTarget.Today
            Reminders.SHOW_FOLLOW_UPS -> navigation.pendingReminder =
                ReminderTarget.FollowUps(intent.getStringExtra(Reminders.EXTRA_RECORD_ID))
            Reminders.SHOW_ACTIVITY -> navigation.pendingReminder = ReminderTarget.Activity
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleNotification(intent)
    }

    override fun onPause() {
        super.onPause()
        if (Build.VERSION.SDK_INT < 33) cover(true)
    }

    override fun onResume() {
        super.onResume()
        if (away) cover(false)
        resumeCount++
    }

    private fun cover(on: Boolean) {
        away = on
        onWindowAttributesChanged(window.attributes)
    }

    /**
     * 늘 가리면 본인이 남기려는 캡처도 되지 않아 떠나 있는 동안만 가린다.
     * 시스템에 넘기는 사본에만 켜고 [getWindow]의 속성은 그대로 둔다. 체험판의 적는 화면은 그 속성을 보고 자기가 켤지, 끌지를 정하므로
     * 거기에 켜면 떠나 있는 동안 뜬 화면이 이미 가려진 줄 알고 켜지 않는다.
     */
    override fun onWindowAttributesChanged(params: WindowManager.LayoutParams) = super.onWindowAttributesChanged(
        if (!away) params else WindowManager.LayoutParams().apply {
            copyFrom(params)
            flags = flags or WindowManager.LayoutParams.FLAG_SECURE
        })
}
