package io.github.xkg4real.leap.concept

import android.provider.Settings
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.AssistantSession
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Recorded
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.UNDO_TOO_LATE
import io.github.xkg4real.leap.assistant.ui.AssistantScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** 메신저처럼 주고받는 말, 점 세 개, 답 쪽에서 고르기, 되돌린 카드를 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChatUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val question = "이번 달 구독료 얼마야?"
    private val answer = "구독료 예정 9,900원"
    private val change = "시험구독 12,000원으로 바꿔줘"
    private val typing = hasContentDescription("답을 준비하고 있어요")
    private val sent = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "보낸 말")
    private val followUps = hasAnyAncestor(hasTestTag("follow-ups"))

    private var open by mutableStateOf(true)
    private val session = AssistantSession()
    /** 되돌리기가 끝나는 때와 결과를 시험에서 정한다. */
    private var undoing: ((Boolean) -> Unit)? = null
    private var undos = 0

    @Before fun show() {
        rule.runOnUiThread {
            rule.activity.setContent {
                if (open) AssistantScreen(emptyList(), LocalDate.of(2026, 12, 1).toEpochDay(), {}, {}, session = session, demo = false,
                    samples = listOf(SampleCharge("trial", "시험구독", 9_900, 5, false, 0, CUSTOM_SERVICE)),
                    onRecord = { _, done -> done(Recorded.Done { undoing = it; undos++ }) })
            }
        }
        rule.waitForIdle()
    }

    private fun ask(text: String) {
        rule.onNodeWithTag("assistant-input").performTextReplacement(text)
        rule.onNodeWithContentDescription("보내기").performClick()
    }

    private fun await(text: String) {
        rule.waitUntil(6_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun tap(text: String) {
        rule.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        rule.waitForIdle()
    }

    private fun save() {
        ask(change)
        await("저장 전이에요")
        tap("기록하기")
        await("기록했어요")
    }

    @Test
    @Config(qualifiers = "ko-rKR-w384dp-h683dp-xhdpi")
    fun compactRecordKeepsTheWholeApprovalButtonInView() {
        ask("넷플릭스 17,000원 매달 5일")
        await("저장 전이에요")
        val approve = rule.onNode(hasClickAction() and hasText("기록하기"))
        val full = approve.getUnclippedBoundsInRoot()
        val visible = approve.getBoundsInRoot()
        assertTrue("승인 버튼이 일부 가려졌어요. $visible / $full", visible.bottom - visible.top >= full.bottom - full.top - 1.dp)
        assertTrue(visible.bottom - visible.top >= 47.dp)
        assertTrue(visible.bottom <= rule.onNodeWithTag("assistant-input").getUnclippedBoundsInRoot().top)
        assertTrue(undos == 0)
    }

    private fun finishUndo(done: Boolean) {
        rule.runOnUiThread { undoing!!(done) }
        rule.waitForIdle()
    }

    private fun SemanticsNodeInteraction.texts(): List<String> = fetchSemanticsNode().let { root ->
        val found = mutableListOf<String>()
        fun walk(node: SemanticsNode) {
            node.config.getOrNull(SemanticsProperties.Text)?.forEach { found += it.text }
            node.children.forEach(::walk)
        }
        walk(root)
        found
    }

    private fun decoration(text: String): TextDecoration? {
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNode(hasText(text) and hasAnyAncestor(hasTestTag("record-card")), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        return layouts.single().layoutInput.style.textDecoration
    }

    @Test fun dotsStayForHalfASecondWhileTheAnswerIsPrepared() {
        rule.mainClock.autoAdvance = false
        ask(question)
        rule.mainClock.advanceTimeBy(100)
        rule.onNode(hasText(question) and sent).assertIsDisplayed()
        rule.onNode(typing).assertIsDisplayed().assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion))
        rule.onNodeWithContentDescription("질문 수정하기").assertDoesNotExist()
        Thread.sleep(500) // 답은 이미 나왔어도 점은 남는다.
        rule.mainClock.advanceTimeBy(300)
        rule.onNode(typing).assertIsDisplayed()
        rule.onNodeWithText(answer, substring = true).assertDoesNotExist()
        val start = rule.mainClock.currentTime
        while (rule.onAllNodes(typing).fetchSemanticsNodes().isNotEmpty() && rule.mainClock.currentTime - start < 1_000) {
            Thread.sleep(5)
            rule.mainClock.advanceTimeByFrame()
        }
        assertTrue("${rule.mainClock.currentTime - start}ms", rule.mainClock.currentTime - start < 400)
        rule.onNodeWithText(answer, substring = true).assertExists()
        rule.onNode(hasText(question) and sent).assertExists()
    }

    @Test fun answersComeAtOnceWhenAnimationsAreOff() {
        Settings.Global.putFloat(rule.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        rule.mainClock.autoAdvance = false
        val start = rule.mainClock.currentTime
        ask(question)
        while (rule.onAllNodesWithText(answer, substring = true).fetchSemanticsNodes().isEmpty() && rule.mainClock.currentTime - start < 1_000) {
            Thread.sleep(50)
            rule.mainClock.advanceTimeByFrame()
        }
        assertTrue("${rule.mainClock.currentTime - start}ms", rule.mainClock.currentTime - start < 400)
    }

    @Test fun clearingTheChatWhileTheDotsShowDropsTheAnswer() {
        rule.mainClock.autoAdvance = false
        ask(question)
        rule.mainClock.advanceTimeBy(100)
        rule.onNode(typing).assertExists()
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        rule.mainClock.autoAdvance = true
        Thread.sleep(300)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        rule.onNode(typing).assertDoesNotExist()
        rule.onNode(sent).assertDoesNotExist()
        rule.onNodeWithText(answer, substring = true).assertDoesNotExist()
        assertEquals("", rule.onNodeWithTag("assistant-input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
        // 지운 뒤에도 새로 물을 수 있다.
        ask(question)
        await(answer)
    }

    @Test fun leavingBeforeTheAnswerKeepsTheQuestionInTheInput() {
        rule.mainClock.autoAdvance = false
        ask(question)
        rule.mainClock.advanceTimeBy(100)
        open = false
        rule.mainClock.advanceTimeBy(1_000)
        open = true
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        rule.onNodeWithTag("assistant-input").assertTextEquals(question)
        rule.onNode(sent).assertDoesNotExist()
    }

    @Test fun aChosenOptionBecomesASentMessageAndTheOptionsLeave() {
        ask("넷플릭스랑 티빙 해지 방법")
        await("해지 방법 알려줘")
        val options = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button) and hasText("해지 방법 알려줘", substring = true) and !followUps
        val offered = rule.onAllNodes(options).fetchSemanticsNodes().map { it.config[SemanticsProperties.Text].single().text }
        assertTrue("$offered", offered.size > 1)
        val screen = rule.onRoot().getUnclippedBoundsInRoot()
        for (option in offered) rule.onNode(hasText(option) and options).assertTouchHeightIsEqualTo(48.dp).getUnclippedBoundsInRoot().run {
            // 답 쪽에서 말풍선과 같은 폭 안에 있고 글자 길이만큼만 차지한다.
            assertTrue("$option $this", left < 20.dp && right - left < (screen.right - screen.left) * .84f)
        }
        tap(offered.first())
        await("어디서 결제했는지")
        rule.onNode(hasText(offered.first()) and sent).assertExists()
        rule.onAllNodes(options).assertCountEquals(0)
    }

    /** 저장하고 나면 말풍선이 "누르기 전에는 저장하지 않아요"라고 하지 않는다. */
    @Test fun theBubbleStopsAskingOnceItIsSaved() {
        ask(change)
        await("기록하기를 누르기 전에는 저장하지 않아요")
        tap("기록하기")
        await("기록했어요")
        rule.onNodeWithText("누르기 전에는", substring = true).assertDoesNotExist()
    }

    /** 처음 연 대화는 물어볼 것부터 보여 준다. 연결 설정은 안내 창의 물어볼 말 아래에 있고, 앱이 스스로 하는 점검은 말하지 않는다. */
    @Test fun aNewChatStartsWithQuestionsNotSettings() {
        rule.runOnUiThread {
            rule.activity.setContent {
                AssistantScreen(emptyList(), LocalDate.of(2026, 12, 1).toEpochDay(), {}, {}, demo = false,
                    samples = listOf(SampleCharge("trial", "시험구독", 9_900, 5, false, 0, CUSTOM_SERVICE)), onConnect = {},
                    onRecord = { _, done -> done(Recorded.Done { }) })
            }
        }
        rule.waitForIdle()
        val asks = hasClickAction() and hasText("?", substring = true)
        rule.onAllNodes(asks).onFirst().assertIsDisplayed()
        rule.onNodeWithText("실제 AI 연결").assertDoesNotExist()
        rule.onNodeWithText("더 보기").performClick()
        rule.waitForIdle()
        val inGuide = hasAnyAncestor(SemanticsMatcher.keyIsDefined(SemanticsProperties.PaneTitle))
        val starters = rule.onAllNodes(asks and inGuide).fetchSemanticsNodes().map { it.positionInRoot.y }
        val connect = rule.onNodeWithText("실제 AI 연결").fetchSemanticsNode().positionInRoot.y
        assertTrue("$starters $connect", starters.isNotEmpty() && starters.all { it < connect })
        Thread.sleep(500)
        rule.waitForIdle()
        for (word in listOf("점검", "질문 처리")) rule.onNodeWithText(word, substring = true).assertDoesNotExist()
    }

    @Test fun takingARecordBackLooksTheSameByButtonAndByWords() {
        val results = listOf(false, true).map { spoken ->
            save()
            assertEquals(null, decoration("시험구독"))
            if (spoken) ask("되돌려줘") else tap("되돌리기")
            rule.waitUntil(6_000) { undoing != null }
            finishUndo(true)
            await("다시 9,900원이에요")
            rule.onNodeWithText("되돌리기").assertDoesNotExist()
            for (text in listOf("시험구독", "금액")) assertEquals(TextDecoration.LineThrough, decoration(text))
            assertEquals(if (spoken) 2 else 1, rule.onAllNodes(sent).fetchSemanticsNodes().size)
            val card = rule.onNodeWithTag("record-card").texts()
            val reply = rule.onNodeWithText("다시 9,900원이에요", substring = true).texts()
            rule.onNodeWithContentDescription("대화 지우기").performClick()
            rule.waitForIdle()
            undoing = null
            card to reply
        }
        assertEquals(2, undos)
        assertEquals(results[0], results[1])
        assertEquals("되돌렸어요", results[0].first.first())
        // 되돌렸다는 말은 카드가 이미 한다. 답은 지금 얼마인지만 말한다.
        assertEquals(listOf("시험구독은 다시 9,900원이에요."), results[0].second)
    }

    @Test fun aRecordThatCannotBeTakenBackStaysSavedAndSaysWhy() {
        for (spoken in listOf(false, true)) {
            save()
            if (spoken) ask("되돌려줘") else tap("되돌리기")
            rule.waitUntil(6_000) { undoing != null }
            rule.waitForIdle()
            // 결과를 기다리는 동안 한 번 더 누를 수 없다.
            rule.onNodeWithText("되돌리기").assertDoesNotExist()
            finishUndo(false)
            // 카드와 새 말풍선에서 같은 이유를 말한다.
            rule.waitUntil(6_000) { rule.onAllNodesWithText(UNDO_TOO_LATE).fetchSemanticsNodes().size == 2 }
            val card = rule.onNodeWithTag("record-card").texts()
            assertEquals("기록했어요", card.first())
            assertTrue("$card", UNDO_TOO_LATE in card)
            assertEquals(null, decoration("시험구독"))
            rule.onNodeWithText("되돌렸어요", substring = true).assertDoesNotExist()
            rule.onNodeWithContentDescription("대화 지우기").performClick()
            rule.waitForIdle()
            undoing = null
        }
        assertEquals(2, undos)
    }

    @Test fun clearingTheChatWhileTakingBackAddsNothing() {
        save()
        tap("되돌리기")
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        finishUndo(true)
        rule.onNodeWithText("되돌렸어요", substring = true).assertDoesNotExist()
        rule.onNode(sent).assertDoesNotExist()
    }

    @Test fun anEarlierMessageIsEditedByALongPressOrAnAccessibilityAction() {
        ask(question)
        await(answer)
        ask("다음 결제는 언제야?")
        // 단추는 답이 나온 뒤, 마지막에 보낸 말에만 있다.
        rule.waitUntil(6_000) { rule.onAllNodesWithContentDescription("질문 수정하기").fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
        rule.onAllNodes(sent).assertCountEquals(2)
        rule.onNodeWithContentDescription("질문 수정하기").assertTouchHeightIsEqualTo(48.dp)
        val first = rule.onNode(hasText(question) and sent).performScrollTo()
        first.performTouchInput { longClick() }
        rule.onNodeWithTag("assistant-input").assertTextEquals(question).performTextReplacement("")
        val action = first.fetchSemanticsNode().config[SemanticsActions.CustomActions].single()
        assertEquals("질문 수정하기", action.label)
        rule.runOnUiThread { action.action() }
        rule.onNodeWithTag("assistant-input").assertTextEquals(question).performTextReplacement("쓰던 글")
        // 쓰던 글이 있으면 덮어쓰지 않는다.
        first.performTouchInput { longClick() }
        rule.onNodeWithTag("assistant-input").assertTextEquals("쓰던 글")
    }

    @Test fun followUpsSitAboveTheInputAndHideWhileTyping() {
        ask(question)
        await(answer)
        val questions = rule.onAllNodes(followUps and hasClickAction())
        val count = questions.fetchSemanticsNodes().size
        assertTrue("$count", count in 1..3)
        questions[0].assertTouchHeightIsEqualTo(48.dp)
        val row = rule.onNodeWithTag("follow-ups").getUnclippedBoundsInRoot()
        assertTrue(row.bottom <= rule.onNodeWithTag("assistant-input").getUnclippedBoundsInRoot().top)
        rule.onNodeWithTag("assistant-input").performTextInput("시")
        rule.onNodeWithTag("follow-ups").assertDoesNotExist()
        rule.onNodeWithTag("assistant-input").performTextReplacement("")
        rule.onNodeWithTag("follow-ups").assertIsDisplayed()
    }
}
