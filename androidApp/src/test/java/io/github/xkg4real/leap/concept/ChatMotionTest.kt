package io.github.xkg4real.leap.concept

import android.graphics.Bitmap
import android.provider.Settings
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.AssistantSession
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Recorded
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.ui.AssistantScreen
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** 점 세 개가 그 자리에서 답으로 바뀌고, 이미 한 말은 움직이지 않으며, 저장과 되돌리기에 짧게 떨리는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatMotionTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val typing = hasContentDescription("답을 준비하고 있어요")
    private val answer = hasText("구독료 예정 9,900원", substring = true)
    private var open by mutableStateOf(true)
    private val session = AssistantSession()
    private var undoing: ((Boolean) -> Unit)? = null

    @Before fun show() {
        rule.runOnUiThread {
            rule.activity.setContent {
                if (open) AssistantScreen(emptyList(), LocalDate.of(2026, 12, 1).toEpochDay(), {}, {}, session = session, demo = false,
                    samples = listOf(SampleCharge("trial", "시험구독", 9_900, 5, false, 0, CUSTOM_SERVICE)),
                    onRecord = { _, done -> done(Recorded.Done { undoing = it }) })
            }
        }
        rule.waitForIdle()
    }

    private fun ask(text: String) {
        rule.onNodeWithTag("assistant-input").performTextReplacement(text)
        rule.onNodeWithContentDescription("보내기").performClick()
    }

    private fun count(matcher: SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().size

    /** 답이 나온 바로 그 장면에서 멈춘다. */
    private fun untilAnswered(check: () -> Unit = { }) {
        var frames = 0
        while (count(answer) == 0 && frames++ < 90) {
            check()
            Thread.sleep(5)
            rule.mainClock.advanceTimeByFrame()
        }
        rule.onNode(answer).assertExists()
    }

    private fun picture() = rule.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)

    @Test fun theDotsBecomeTheAnswerInTheSamePlace() {
        rule.mainClock.autoAdvance = false
        ask("이번 달 구독료 얼마야?")
        rule.mainClock.advanceTimeBy(320)
        val dots = rule.onNode(typing).fetchSemanticsNode()
        val place = dots.boundsInRoot
        untilAnswered { assertEquals("점이 먼저 사라지지 않는다", 1, count(typing)) }
        rule.onNode(typing).assertDoesNotExist()
        val first = rule.onNode(answer).fetchSemanticsNode()
        assertEquals("같은 말풍선이다", dots.id, first.id)
        assertEquals(place.left, first.boundsInRoot.left)
        assertTrue("답은 움직이는 동안에도 바로 읽힌다", SemanticsProperties.LiveRegion in first.config)
        val moving = picture()
        rule.mainClock.advanceTimeBy(1_500)
        val settled = rule.onNode(answer).fetchSemanticsNode()
        assertEquals(dots.id, settled.id)
        assertFalse("글자가 차츰 또렷해진다", moving.sameAs(picture()))
    }

    @Test fun whatWasAlreadySaidDoesNotMoveWhenThePageOpens() {
        ask("이번 달 구독료 얼마야?")
        rule.waitUntil(6_000) { count(answer) == 1 }
        rule.waitForIdle()
        rule.runOnUiThread { open = false }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { open = true }
        rule.waitForIdle()
        // 화면을 놓고 맨 아래로 맞추는 데 몇 장면이 든다.
        rule.mainClock.advanceTimeBy(64)
        rule.onNode(answer).assertExists()
        val first = picture()
        rule.mainClock.advanceTimeBy(1_500)
        assertTrue(first.sameAs(picture()))
    }

    @Test fun withoutAnimationsTheAnswerIsWholeAtOnce() {
        Settings.Global.putFloat(rule.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        rule.runOnUiThread { open = false }
        rule.waitForIdle()
        rule.runOnUiThread { open = true }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        // 점은 답을 셈하는 동안만 있다. 셈이 끝나는 때는 실제 시간이라 여기서 재지 않는다.
        ask("이번 달 구독료 얼마야?")
        untilAnswered()
        rule.mainClock.advanceTimeBy(64)
        val first = picture()
        rule.mainClock.advanceTimeBy(1_500)
        assertTrue(first.sameAs(picture()))
    }

    private val touched: Int get() {
        var view: View = rule.activity.findViewById(android.R.id.content)
        while (view is ViewGroup && view.childCount > 0) {
            if (view.javaClass.simpleName == "AndroidComposeView") break
            view = view.getChildAt(0)
        }
        return shadowOf(view).lastHapticFeedbackPerformed().also { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) }
    }

    @Test fun savingAndUndoingAreFeltOnceEach() {
        ask("시험구독 12,000원으로 바꿔줘")
        rule.waitUntil(6_000) { count(hasText("저장 전이에요", substring = true)) > 0 }
        rule.waitForIdle()
        touched
        rule.onNodeWithText("기록하기").performScrollTo().performClick()
        rule.waitUntil(6_000) { count(hasText("기록했어요", substring = true)) > 0 }
        rule.waitForIdle()
        assertEquals(HapticFeedbackConstants.CONFIRM, touched)
        rule.runOnUiThread { open = false }
        rule.waitForIdle()
        rule.runOnUiThread { open = true }
        rule.waitForIdle()
        assertEquals("다시 열 때는 떨리지 않는다", HapticFeedbackConstants.CLOCK_TICK, touched)
        rule.onNodeWithText("되돌리기").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals("끝나기 전이다", HapticFeedbackConstants.CLOCK_TICK, touched)
        rule.runOnUiThread { undoing!!(true) }
        rule.waitForIdle()
        assertEquals(HapticFeedbackConstants.CONFIRM, touched)
    }
}
