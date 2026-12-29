package io.github.xkg4real.leap.concept

import android.graphics.Bitmap
import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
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
    private var day by mutableStateOf(today)
    private var keyboard by mutableIntStateOf(0)

    private fun show(plan: String? = null) {
        rule.runOnUiThread {
            rule.activity.setContent {
                ConceptTheme(DisplayMode.GLASS) {
                    // 글자판이 가린 만큼 화면이 낮아진다.
                    if (open) AssistantScreen(emptyList(), day, {}, {}, session = session, demo = false, openPlan = plan, hour = { hour },
                        samples = listOf(SampleCharge("trial", "시험구독", 9_900, 5, false, 0, CUSTOM_SERVICE)), onConnect = { connected++ },
                        onRecord = { _, done -> done(Recorded.Done { }) },
                        modifier = Modifier.layout { page, limits ->
                            val shown = page.measure(limits.copy(minHeight = 0, maxHeight = limits.maxHeight - keyboard.dp.roundToPx()))
                            layout(shown.width, limits.maxHeight) { shown.place(0, 0) }
                        })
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
        rule.onNodeWithTag("openers").onChildren().assertCountEquals(3)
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
        rule.onNodeWithText("더 보기").assertIsDisplayed().performClick()
        rule.waitForIdle()
        rule.onNode(hasText("넷플릭스 17,000원 매달 5일") and hasAnyAncestor(guide)).performClick()
        rule.waitUntil(4_000) { typed() == "넷플릭스 17,000원 매달 5일" }
        rule.onNodeWithTag("greeting").assertIsDisplayed()

        rule.onNodeWithTag("assistant-input").performTextClearance()
        rule.onNodeWithText("내 기록 · 기기에서만 처리").performClick()
        rule.waitForIdle()
        rule.onNode(hasText("이번 달 정기지출 얼마야?") and hasAnyAncestor(about)).performScrollTo().performClick()
        rule.waitUntil(6_000) { rule.onAllNodesWithText("9,900원", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("greeting").assertDoesNotExist()
    }

    private fun typed() = rule.onNodeWithTag("assistant-input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text

    private val guide = pane("할 수 있는 일")
    private val about = pane("대화와 개인정보")
    private fun pane(title: String) = SemanticsMatcher(title) { it.config.getOrNull(SemanticsProperties.PaneTitle) == title }

    /** 처리하는 곳을 적은 글자를 누른 사람은 대화를 어떻게 다루는지가 궁금하다. */
    @Test fun theLineUnderTheCharacterOpensThePrivacyFactsFirst() {
        show()
        val line = rule.onNodeWithText("내 기록 · 기기에서만 처리")
        // 글자의 위아래를 눌러도 열린다. 첫 화면에서는 캐릭터의 바로 아래부터 48dp 안쪽이다.
        assertTrue(line.fetchSemanticsNode().boundsInRoot.height >= 48 * dp)
        line.performTouchInput { click(Offset(centerX, bottom - 4 * dp)) }
        rule.waitForIdle()
        fun top(text: String) = rule.onNode(hasText(text) and hasAnyAncestor(about)).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top("대화와 개인정보") < top("말로 기록하기"))
        rule.onNode(hasText("실제 AI 연결") and hasAnyAncestor(about)).assertIsDisplayed()
    }

    /** 쓰던 말이 예시로 덮이거나 지워지지 않는다. */
    @Test fun theGuideNeverErasesWhatIsBeingTyped() {
        show()
        val draft = "헬스장 80,000원 매달 3일 다음 달부터"
        rule.onNodeWithTag("assistant-input").performTextInput(draft)
        rule.waitForIdle()
        rule.onNodeWithText("내 기록 · 기기에서만 처리").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("쓰던 말을 보내거나 지운 뒤에 고를 수 있어요.").assertIsDisplayed()
        for (text in listOf("월급 300만원 25일", "이번 달 정기지출 얼마야?"))
            rule.onNode(hasText(text) and hasAnyAncestor(about)).performScrollTo().assertIsNotEnabled().performTouchInput { click() }
        rule.waitForIdle()
        assertEquals(draft, typed())
    }

    /** "지우기"가 생겨도 가운데의 글자는 캐릭터 아래에 그대로 있다. */
    @Test fun theLineStaysUnderTheCharacterWhileTyping() {
        show()
        fun middle() = rule.onNodeWithText("내 기록 · 기기에서만 처리").fetchSemanticsNode().boundsInRoot.center.x
        assertEquals(place("character").center.x, middle(), dp)
        rule.onNodeWithTag("assistant-input").performTextInput("넷")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("대화 지우기").assertIsDisplayed()
        assertEquals(place("character").center.x, middle(), dp)
    }

    /** 대화에서는 머리글의 캐릭터와 글자가 한 단추다. */
    @Test fun inATalkTheWholeHeaderCentreOpensTheGuide() {
        show()
        rule.onNodeWithTag("assistant-input").performTextInput("이번 달 구독료 얼마야?")
        rule.onNodeWithContentDescription("보내기").performClick()
        rule.waitUntil(6_000) { rule.onAllNodesWithText("구독료 예정 9,900원", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        for (y in listOf(14, 44, 52)) {
            rule.onRoot().performTouchInput { click(Offset(screen.center.x, y * dp)) }
            rule.waitForIdle()
            assertEquals("$y dp", 1, rule.onAllNodes(about).fetchSemanticsNodes().size)
            rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.Dismiss)).performSemanticsAction(SemanticsActions.Dismiss)
            rule.waitForIdle()
        }
    }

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

    @Test @Config(qualifiers = "ko-rKR-w780dp-h360dp-xhdpi", fontScale = 2f) fun landscapeWithLargeTextKeepsTheWordsApart() = nothingOverlaps()

    /** 글자판이 올라오는 높이마다, 적기 전과 적는 중에 글이 겹치지 않는다. */
    @Test fun nothingOverlapsAboveTheKeyboard() = aboveTheKeyboard()

    @Test @Config(fontScale = 2f) fun nothingOverlapsAboveTheKeyboardWithLargeText() = aboveTheKeyboard()

    private fun aboveTheKeyboard() {
        hour = 23
        show()
        for (height in 0..420 step 60) {
            keyboard = height
            rule.waitForIdle()
            apart("$height")
            rule.onNodeWithTag("assistant-input").performTextInput("넷")
            rule.waitForIdle()
            apart("$height, 적는 중")
            rule.onNodeWithTag("assistant-input").performTextClearance()
            rule.waitForIdle()
        }
    }

    private fun nothingOverlaps() {
        show()
        apart()
        rule.onNodeWithText("더 보기").assertIsDisplayed()
    }

    /** 자리가 모자라 뺀 것은 재지 않는다. */
    private fun apart(at: String = "") {
        fun spot(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes()
            .filter { it.layoutInfo.isPlaced && it.size.height > 0 }.map { it.boundsInRoot }.firstOrNull()
        val where = rule.onNode(hasText("기기에서만 처리", substring = true), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val character = place("character")
        assertTrue("$at $character $where", character.bottom <= where.top + 2 * dp)
        val order = listOfNotNull(where, spot("greeting"), spot("privacy-note"), spot("openers"), place("assistant-input"))
        order.zipWithNext { above, below -> assertTrue("$at $order", above.bottom <= below.top + 1) }
        assertTrue("$at $order", order.all { it.left >= 0 && it.right <= screen.right })
    }

    /** 글자판이 오르내리는 동안 인사가 한 장면에 크게 건너뛰지 않는다. */
    @Test fun theGreetingIsPushedByTheKeyboardWithoutJumping() {
        show()
        rule.mainClock.autoAdvance = false
        val heights = (0..300 step 12) + (300 downTo 0 step 12)
        var last = place("greeting").top
        for (height in heights) {
            keyboard = height
            rule.mainClock.advanceTimeByFrame()
            val now = place("greeting").top
            assertTrue("$height: $last $now", kotlin.math.abs(now - last) <= 34 * dp)
            last = now
        }
        keyboard = 300
        repeat(40) { rule.mainClock.advanceTimeByFrame() }
        val before = place("greeting").top
        val character = place("character")
        rule.onNodeWithTag("assistant-input").performTextInput("넷")
        repeat(40) { rule.mainClock.advanceTimeByFrame() }
        assertEquals("적기 시작해도 그대로다", before, place("greeting").top, 1f)
        assertEquals(character, place("character"))
    }

    @Test @Config(qualifiers = "ko-rKR-w780dp-h360dp-xhdpi") fun inALowWindowTheCharacterIsInTheHeaderFromTheStart() {
        rule.mainClock.autoAdvance = false
        show()
        while (rule.onAllNodesWithTag("character").fetchSemanticsNodes().isEmpty()) rule.mainClock.advanceTimeByFrame()
        val first = place("character")
        assertTrue("$first", first.bottom <= 40 * dp)
        repeat(30) {
            rule.mainClock.advanceTimeByFrame()
            assertEquals(first, place("character"))
        }
    }

    /** 처음 만날 때만 하나씩 나타난다. 다른 화면에 다녀오면 이미 와 있다. */
    @Test fun comingBackDoesNotReplayTheArrival() {
        show()
        rule.runOnUiThread { open = false }
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.runOnUiThread { open = true }
        while (rule.onAllNodesWithTag("character").fetchSemanticsNodes().isEmpty()) rule.mainClock.advanceTimeByFrame()
        rule.waitForIdle()
        val back = rule.onRoot().captureToImage().asAndroid()
        rule.mainClock.advanceTimeBy(1_500)
        assertTrue(back.sameAs(rule.onRoot().captureToImage().asAndroid()))
    }

    @Test fun midnightDoesNotChangeTheWordsBeingRead() {
        hour = 23
        show()
        val before = said()
        day = today + 1
        rule.waitForIdle()
        assertEquals(before, said())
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
