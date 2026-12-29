package io.github.xkg4real.leap.concept

import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.*
import io.github.xkg4real.leap.assistant.ui.AssistantScreen
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** 처음 연 대화에는 캐릭터와 인사, 처음 할 말 한 줄만 있는지 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FrontUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.of(2026, 12, 1).toEpochDay()
    private val session = AssistantSession()
    private var hour by mutableIntStateOf(19)
    private var open by mutableStateOf(true)
    private var connected = 0

    private fun show(plan: String? = null) {
        rule.runOnUiThread {
            rule.activity.setContent {
                ConceptTheme(DisplayMode.GLASS) {
                    if (open) AssistantScreen(emptyList(), today, {}, {}, session = session, demo = false, openPlan = plan, hour = { hour },
                        samples = listOf(SampleCharge("trial", "시험구독", 9_900, 5, false, 0, CUSTOM_SERVICE)), onConnect = { connected++ },
                        onRecord = { _, done -> done(Recorded.Done { }) })
                }
            }
        }
        rule.waitForIdle()
    }

    private fun reopen() {
        rule.runOnUiThread { open = false }
        rule.waitForIdle()
        rule.runOnUiThread { open = true }
        rule.waitForIdle()
    }

    private fun place(tag: String): Rect = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
    private val screen get() = rule.onRoot().fetchSemanticsNode().boundsInRoot
    private val dp get() = rule.density.density
    private fun said() = rule.onNodeWithTag("greeting").fetchSemanticsNode().config[SemanticsProperties.Text].map { it.text }

    @Test fun theCharacterIsAtTheTopAndTheGreetingInTheMiddle() {
        show()
        val character = place("character")
        val greeting = place("greeting")
        assertEquals(screen.center.x, character.center.x, dp)
        assertTrue("$character", character.top < 16 * dp && character.height > 90 * dp)
        assertEquals(screen.center.x, greeting.center.x, dp)
        assertEquals("창의 한가운데다", screen.center.y, greeting.center.y, dp)
        assertEquals(greeting(today, 19).run { listOf(hello, offer) }, said())
        assertEquals("좋은 저녁입니다", said().first())
    }

    /** 말풍선과 단추를 쌓아 두지 않는다. 덜어 낸 것은 위의 글자나 "더 보기"를 눌러 본다. */
    @Test fun whatWasTakenOffTheFirstScreenIsOneTapAway() {
        show()
        rule.onNodeWithTag("openers").onChildren().assertCountEquals(4)
        for (gone in listOf("이런 것도 물어보세요", "묻거나, 말로 기록하세요", "실제 AI 연결")) rule.onNodeWithText(gone).assertDoesNotExist()
        rule.onNodeWithText("대화는 저장하지 않아요. 계좌·카드번호는 적지 마세요.").assertIsDisplayed()

        rule.onNodeWithText("내 기록 · 기기에서만 처리").performClick()
        rule.waitForIdle()
        for (heading in listOf("말로 기록하기", "물어보기", "대화와 개인정보")) rule.onNodeWithText(heading).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("실제 AI 연결").performScrollTo().performClick()
        rule.waitUntil(4_000) { connected == 1 }
        rule.onNodeWithText("말로 기록하기").assertDoesNotExist()
    }

    /** 예시는 바로 보내지 않고 입력란에 넣는다. 묻는 말은 바로 묻는다. */
    @Test fun theGuideFillsAnExampleAndSendsAQuestion() {
        show()
        rule.onNodeWithTag("openers").performScrollToNode(hasText("더 보기"))
        rule.onNodeWithText("더 보기").performClick()
        rule.waitForIdle()
        rule.onNode(hasText("넷플릭스 17,000원 매달 5일") and hasAnyAncestor(guide)).performClick()
        rule.waitUntil(4_000) { typed() == "넷플릭스 17,000원 매달 5일" }
        rule.onNodeWithTag("greeting").assertIsDisplayed()

        rule.onNodeWithTag("assistant-input").performTextClearance()
        rule.onNodeWithText("내 기록 · 기기에서만 처리").performClick()
        rule.waitForIdle()
        rule.onNode(hasText("이번 달 정기지출 얼마야?") and hasAnyAncestor(guide)).performScrollTo().performClick()
        rule.waitUntil(6_000) { rule.onAllNodesWithText("9,900원", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("greeting").assertDoesNotExist()
    }

    private fun typed() = rule.onNodeWithTag("assistant-input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private val guide = SemanticsMatcher("안내 창") { it.config.getOrNull(SemanticsProperties.PaneTitle) == "할 수 있는 일" }

    @Test fun aNewVisitGreetsByTheClock() {
        show()
        val evening = said()
        hour = 8
        rule.waitForIdle()
        assertEquals("보고 있는 동안에는 바뀌지 않는다", evening, said())
        reopen()
        assertEquals("좋은 아침입니다", said().first())
    }

    @Test fun theCharacterMovesIntoTheHeaderOnceTheTalkBegins() {
        show()
        rule.onNodeWithTag("assistant-input").performTextInput("이번 달 구독료 얼마야?")
        rule.onNodeWithContentDescription("보내기").performClick()
        rule.waitUntil(6_000) { rule.onAllNodesWithText("구독료 예정 9,900원", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        rule.onNodeWithTag("greeting").assertDoesNotExist()
        rule.onNodeWithTag("openers").assertDoesNotExist()
        val small = place("character")
        assertTrue("$small", small.bottom <= 40 * dp)
        assertEquals(screen.center.x, small.center.x, dp)
        rule.onAllNodesWithText("대화는 저장하지 않아요. 계좌·카드번호는 적지 마세요.").assertCountEquals(1)

        reopen()
        assertEquals("다시 열어도 머리글에 있다", small, place("character"))
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("greeting").assertIsDisplayed()
        assertTrue(place("character").height > 90 * dp)
    }

    /** 다른 화면에서 물으며 들어오면 인사가 번쩍이지 않는다. */
    @Test fun aQuestionBroughtFromAnotherPageSkipsTheGreeting() {
        rule.mainClock.autoAdvance = false
        show(plan = "한 달 계획")
        repeat(12) {
            rule.onNodeWithTag("greeting").assertDoesNotExist()
            rule.mainClock.advanceTimeByFrame()
        }
    }

    @Test @Config(qualifiers = "ko-rKR-w360dp-h420dp-xhdpi") fun aLowWindowKeepsTheGreetingReadable() = nothingOverlaps()

    @Test @Config(fontScale = 2f) fun largeTextKeepsTheGreetingReadable() = nothingOverlaps()

    @Test @Config(qualifiers = "ko-rKR-w320dp-h560dp-xhdpi", fontScale = 2f) fun aSmallScreenWithLargeTextKeepsTheGreetingReadable() = nothingOverlaps()

    private fun nothingOverlaps() {
        show()
        val character = place("character")
        val greeting = place("greeting")
        val openers = place("openers")
        val where = rule.onNodeWithText("내 기록 · 기기에서만 처리", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("$character $where", character.bottom <= where.top + 2 * dp)
        assertTrue("$where $greeting", where.bottom <= greeting.top)
        assertTrue("$greeting $openers", greeting.bottom <= openers.top)
        assertTrue("$greeting $screen", greeting.left >= 0 && greeting.right <= screen.right)
    }

    @Test fun withoutAnimationsEverythingIsInPlaceAtOnce() {
        Settings.Global.putFloat(rule.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        rule.mainClock.autoAdvance = false
        show()
        rule.mainClock.advanceTimeBy(64)
        val first = rule.onRoot().captureToImage().asAndroid()
        rule.mainClock.advanceTimeBy(12_000)
        assertTrue(first.sameAs(rule.onRoot().captureToImage().asAndroid()))
    }

    /** 쉬는 동안 가끔 눈을 깜빡이고, 그 밖에는 화면을 다시 그리지 않는다. */
    @Test fun theCharacterIsCalmWhenNothingHappens() {
        show()
        rule.mainClock.autoAdvance = false
        val first = rule.onRoot().captureToImage().asAndroid()
        rule.mainClock.advanceTimeBy(1_000)
        assertTrue(first.sameAs(rule.onRoot().captureToImage().asAndroid()))
    }
}

private fun ImageBitmap.asAndroid() =
    asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, false)
