package io.github.xkg4real.leap

import android.content.ComponentName
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.view.WindowManager.LayoutParams.FLAG_SECURE
import android.view.inspector.WindowInspector
import androidx.activity.compose.setContent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.Lifecycle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 돈이 보이는 화면이 앱 밖에 남거나 새지 않는다. 본인이 찍는 캡처는 막지 않는다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WindowTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    /** 시스템이 지금 받아 둔 창의 속성. 최근 앱의 그림과 캡처는 이것을 보고 막는다. */
    private fun covered() = (rule.activity.window.decorView.layoutParams as WindowManager.LayoutParams).flags and FLAG_SECURE != 0
    private fun move(to: Lifecycle.State) { rule.activityRule.scenario.moveToState(to) }
    private fun window(change: android.view.Window.() -> Unit) = rule.activityRule.scenario.onActivity { it.window.change() }

    @Test fun nothingStaysInTheRecentAppsAndTheOwnerCanStillCapture() {
        val old = Build.VERSION.SDK_INT < 33
        assertEquals("보는 동안에는 캡처할 수 있다", false, covered())
        for (away in listOf(Lifecycle.State.STARTED, Lifecycle.State.CREATED)) {
            move(away)
            assertEquals("$away", old, covered())
            move(Lifecycle.State.RESUMED)
            assertEquals("돌아오면 푼다", false, covered())
        }
    }

    /** 체험판은 키와 인증번호를 적는 화면에서 창의 속성을 직접 켜고, 자기가 켠 것만 끈다. 켜고 끄는 때가 앱을 떠나는 때와 엇갈려도 그 화면은 가려져 있어야 한다. */
    @Test fun aScreenThatHidesItselfStaysHiddenWhateverTheOrder() {
        val old = Build.VERSION.SDK_INT < 33
        fun hides() { window { assertEquals("떠나 있는 동안에도 앱이 켠 것과 헷갈리지 않는다", 0, attributes.flags and FLAG_SECURE); addFlags(FLAG_SECURE) } }
        // 켜 둔 채로 떠났다가 돌아온다.
        hides()
        move(Lifecycle.State.STARTED)
        assertTrue(covered())
        move(Lifecycle.State.RESUMED)
        assertTrue("돌아와도 적는 화면은 가려져 있다", covered())
        window { clearFlags(FLAG_SECURE) }
        assertEquals(false, covered())
        // 떠나 있는 동안 켠다.
        move(Lifecycle.State.STARTED)
        hides()
        move(Lifecycle.State.RESUMED)
        assertTrue(covered())
        // 떠나 있는 동안 끈다. 최근 앱의 그림은 그대로 가린다.
        move(Lifecycle.State.STARTED)
        window { clearFlags(FLAG_SECURE) }
        assertEquals(old, covered())
        move(Lifecycle.State.RESUMED)
        assertEquals(false, covered())
    }

    /** 원격 지원 앱에 화면을 보여 주는 동안 시스템이 창마다 따로 가린다. 창 하나라도 빠지면 그것은 그대로 보인다. */
    @OptIn(ExperimentalMaterial3Api::class)
    @Config(sdk = [35])
    @Test fun everyWindowIsHiddenWhileTheScreenIsShared() {
        fun windows() = WindowInspector.getGlobalWindowViews().also { all -> all.forEach { assertTrue("$it", it.isContentSensitive) } }.size
        assertEquals(1, windows())
        assertEquals(View.CONTENT_SENSITIVITY_SENSITIVE, rule.activity.window.decorView.contentSensitivity)
        for (over in listOf<@androidx.compose.runtime.Composable () -> Unit>({ AlertDialog({}, {}, text = { Text("덮는 창") }) }, { ModalBottomSheet({}) { Text("덮는 창") } })) {
            rule.runOnUiThread { rule.activity.setContent(content = over) }
            rule.waitForIdle()
            rule.onNodeWithText("덮는 창").assertExists()
            assertEquals(2, windows())
        }
    }

    /** 창 묶음의 이름이 비어 있으면 다른 앱이 같은 이름을 적어 LEAP 아이콘 뒤에 자기 화면을 끼워 넣지 못한다. */
    @Test fun noOtherAppCanJoinTheTask() {
        assertNull(rule.activity.packageManager.getActivityInfo(ComponentName(rule.activity, MainActivity::class.java), 0).taskAffinity)
    }
}
