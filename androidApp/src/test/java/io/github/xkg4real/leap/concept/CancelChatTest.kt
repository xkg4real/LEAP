package io.github.xkg4real.leap.concept

import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.agent.TodayItem
import io.github.xkg4real.leap.assistant.*
import io.github.xkg4real.leap.assistant.ui.AssistantScreen
import io.github.xkg4real.leap.assistant.ui.CancelHands
import io.github.xkg4real.leap.assistant.ui.CancelHost
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** 해지 카드가 있는 대화. 카드 다음의 말을 누가 답하는지, 카드가 남긴 기록과 제안, 사이트를 적을 자리를 본다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w412dp-h915dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CancelChatTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val today = LocalDate.of(2026, 12, 29).toEpochDay()
    private fun day(date: Int) = LocalDate.of(2027, 1, date).toEpochDay()
    private val netflix = SampleCharge("n", "넷플릭스", 17_000, 5, false, 17_000, service = "netflix", next = day(5))
    private val books = SampleCharge("b", "별빛서재", 9_900, 7, false, 9_900, service = CUSTOM_SERVICE, next = day(7))
    private val gym = SampleCharge("g", "헬스장", 50_000, 9, false, 50_000, service = CUSTOM_SERVICE, next = day(9))

    private class Fake : Secretary {
        override val provider = "Anthropic · Claude Haiku 5.5"
        override val share = Share()
        val asked = mutableListOf<String>()
        val answers = ArrayDeque<Reply>()
        override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch): AgentOutcome {
            asked += question
            return AgentOutcome.Answered(answers.removeFirstOrNull() ?: Reply("비서의 답이에요", ""), emptyList())
        }
        override suspend fun review(book: AgentBook, watch: AgentWatch) = error("대화에서는 부르지 않는다")
    }

    private val session = AssistantSession()
    private val fake = Fake()
    private var secretary by mutableStateOf<Secretary?>(null)
    private var charges by mutableStateOf(listOf(netflix, books, gym))
    private var records by mutableStateOf(emptyList<FollowUp>())
    private var daily: AgentOutcome.Reviewed? = null
    private var review: String? = null
    /** 화면을 밖으로 보내는 방법이 있으면 참, 휴대폰 안에서 누르기만 하면 거짓이다. */
    private var sends: Boolean? = null
    private var pressing by mutableStateOf<String?>(null)
    private var keyboard by mutableIntStateOf(0)
    private val saved = mutableListOf<Entry>()

    private val host = CancelHost({ true }, { _, _, _ -> error("결제일을 안다") }, { entries, done ->
        val stop = entries.single() as Entry.Stop
        records = records + FollowUp("r", stop.service, stop.channel, stop.requested, stop.due, remind = false)
        done(Recorded.Done { back -> records = emptyList(); back(true) })
    }, { sends?.let { out -> CancelHands(listOf("눌러요."), true, pressing, false, null, { pressing = "누르고 있어요"; true }, {}, {}, {}, sends = out) } })

    private fun show() {
        rule.runOnUiThread {
            rule.activity.setContent {
                ConceptTheme(DisplayMode.LIGHT) {
                    AssistantScreen(records, today, {}, {}, session = session, demo = false, secretary = secretary, samples = charges, cancel = host,
                        book = { AgentBook(Ledger(records, emptyList()), io.github.xkg4real.leap.date.LocalDate.ofEpochDay(today), share = it) },
                        daily = daily, dailyBy = fake.provider, openReview = review,
                        onRecord = { entries, done -> saved += entries; done(Recorded.Done { back -> back(true) }) },
                        // 글자판이 가린 만큼 화면이 낮아진다.
                        modifier = Modifier.layout { page, limits ->
                            val shown = page.measure(limits.copy(minHeight = 0, maxHeight = limits.maxHeight - keyboard.dp.roundToPx()))
                            layout(shown.width, limits.maxHeight) { shown.place(0, 0) }
                        })
                }
            }
        }
        rule.waitForIdle()
    }

    private fun count(matcher: SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().size
    private fun settle() {
        rule.waitUntil(6_000) { count(hasContentDescription("답을 준비하고 있어요")) == 0 }
        rule.waitForIdle()
    }
    private fun ask(text: String) {
        rule.onNodeWithTag("assistant-input").performTextReplacement(text)
        rule.waitUntil(6_000) { count(hasContentDescription("보내기") and isEnabled()) == 1 }
        rule.onNodeWithContentDescription("보내기").performClick()
        settle()
    }
    private fun await(text: String) {
        rule.waitUntil(6_000) { count(hasText(text, substring = true)) > 0 }
        rule.waitForIdle()
    }
    private fun tap(text: String) {
        // 카드는 급하게 두 번 누른 것을 막는다.
        rule.mainClock.advanceTimeBy(400)
        rule.onAllNodes(hasText(text) and hasClickAction()).onLast().performScrollTo().performClick()
        settle()
    }
    private fun gone(text: String) = rule.onNodeWithText(text, substring = true).assertDoesNotExist()

    // ---- 누가 답하나 ----

    /** 카드 다음에 다른 것을 물으면 비서가 답한다. 기기는 넷플릭스의 금액으로 잘못 읽는다. */
    @Test fun aNewQuestionAfterTheCardGoesToTheSecretary() {
        secretary = fake
        show()
        for (said in listOf("그거 말고 또 줄일 거 있어?", "가족 요금제로 바꾸면 얼마야?", "배달은 이번 달에 얼마 썼어?", "해지 안 하는 게 나을까?", "통신사 요금은 왜 올랐지?")) {
            val before = fake.asked.size
            ask("넷플릭스 해지해 줘")
            await("넷플릭스를 해지할까요?")
            assertEquals("카드는 기기가 띄운다", before, fake.asked.size)
            ask(said)
            assertEquals(said, fake.asked.last())
        }
        gone("넷플릭스 월 17,000원")
        // 카드에 한 답은 기기가 받는다.
        val before = fake.asked.size
        ask("넷플릭스 해지해 줘")
        ask("응")
        await("카드에서 골라 주세요")
        ask("앱스토어에서 결제했어")
        await("결제처를 바꿨어요")
        ask("해지 안 할래")
        await("그대로 둘게요")
        assertEquals(before, fake.asked.size)
    }

    /** 기기가 되물은 결제처에 답하면 기기가 이어서 답하고, 다른 것을 물으면 비서가 답한다. */
    @Test fun theBillerThePhoneAskedForStaysOnThePhone() {
        secretary = fake
        show()
        for (said in listOf("구글플레이", "직접 결제했어", "모르겠어")) {
            ask("넷플릭스 해지해 줘")
            tap("해지 방법은?")
            await("어디서 결제하셨어요?")
            ask(said)
            assertTrue(said, fake.asked.isEmpty())
        }
        val other = listOf("배달은 이번 달에 얼마 썼어?", "통신사 요금은 왜 올랐지?")
        for (said in other) {
            ask("넷플릭스 해지해 줘")
            tap("해지 방법은?")
            ask(said)
        }
        assertEquals(other, fake.asked)
    }

    // ---- 제안과 기록 ----

    private val offer = CancelOffer("넷플릭스", "netflix", "n", BillingChannel.WEB, listOf("금액" to "월 17,000원"), day(5))
    private val dear = Card(Entry.Charge("g", CUSTOM_SERVICE, "헬스장", amount = 60_000), "헬스장", listOf("금액" to "50,000원 → 60,000원"))

    private fun finish() {
        tap("해지하기")
        tap("마쳤어요")
        await("해지 기록을 남겼어요")
    }

    /** 한 답에 두 카드가 있으면 해지를 마친 뒤에도 제안을 저장할 수 있다. 다른 기록이 바뀌면 막는다. */
    @Test fun finishingTheCancellationKeepsTheProposal() {
        secretary = fake
        repeat(2) { fake.answers += Reply("둘 다 준비했어요", "", cards = listOf(dear), cancel = offer) }
        show()
        ask("넷플릭스 해지해주고 헬스장 6만원으로 바꿔줘")
        finish()
        assertEquals(1, records.size)
        gone("그 사이에 기록이 바뀌었어요")
        tap("기록하기")
        assertEquals(listOf(dear.entry), saved)

        rule.runOnUiThread { records = emptyList() }
        ask("넷플릭스 해지해주고 헬스장 6만원으로 바꿔줘")
        finish()
        rule.runOnUiThread { charges = charges - gym }
        await("그 사이에 기록이 바뀌었어요")
        rule.onNodeWithText("기록하기").assertDoesNotExist()
    }

    /** "응"은 제안만 저장한다. 해지까지 된 줄 알지 않게 한다. */
    @Test fun yesSavesTheProposalAndSaysTheCancellationIsLeft() {
        secretary = fake
        repeat(2) { fake.answers += Reply("둘 다 준비했어요", "", cards = listOf(dear), cancel = offer) }
        show()
        ask("넷플릭스 해지해주고 헬스장 6만원으로 바꿔줘")
        ask("응")
        await("해지는 아직이에요. 위 해지 카드에서 골라 주세요.")
        assertEquals(listOf(dear.entry), saved)
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        rule.waitForIdle()

        ask("넷플릭스 해지해주고 헬스장 6만원으로 바꿔줘")
        tap("그대로 두기")
        ask("응")
        await("기록했어요")
        gone("해지는 아직이에요")
    }

    /** 해지 카드가 남긴 기록 때문에 끝낸 해지를 비서에게 또 묻게 하지 않는다. */
    @Test fun finishingTheCancellationDoesNotAskAgain() {
        secretary = fake
        fake.answers += Reply("넷플릭스를 해지할지 골라 주세요", "", cancel = offer)
        show()
        ask("넷플릭스는 이제 그만 볼까 하는데 도와줘")
        finish()
        gone("이 답 뒤에 기록이 바뀌었어요")
        gone("다시 물어보기")
        rule.runOnUiThread { charges = charges - gym }
        await("이 답 뒤에 기록이 바뀌었어요")
    }

    /** 카드를 둔 채 정기지출을 고치면 카드와 남길 기록이 새 값을 따른다. 고른 결제처는 그대로다. */
    @Test fun theCardFollowsTheChargeItWasMadeFrom() {
        show()
        ask("넷플릭스 해지해 줘")
        tap("서비스 직접 결제")
        rule.runOnUiThread { charges = listOf(netflix.copy(amount = 19_500, day = 20, next = day(20)), books, gym) }
        await("2027년 1월 20일")
        await("월 19,500원")
        gone("2027년 1월 5일")
        tap("해지하기")
        rule.runOnUiThread { charges = listOf(netflix.copy(amount = 19_500, day = 21, next = day(21)), books, gym) }
        tap("마쳤어요")
        assertEquals(BillingChannel.WEB to day(21), records.single().let { it.channel to it.dueDay })
        // 이미 남긴 기록은 카드에서 바뀌지 않는다.
        rule.runOnUiThread { charges = listOf(netflix, books, gym) }
        rule.waitForIdle()
        await("2027년 1월 21일")
    }

    // ---- 나간 것 ----

    /** 해지 화면을 비서에게 보냈으면 연결을 끊은 뒤에도 기기에서만 처리했다고 적지 않는다. */
    @Test fun whatTheCardSentIsRememberedAfterDisconnecting() {
        for (out in listOf(false, true)) {
            sends = out
            pressing = null
            secretary = fake
            show()
            ask("넷플릭스 해지해 줘")
            tap("서비스 직접 결제")
            tap("해지하기")
            await("누르고 있어요")
            rule.runOnUiThread { secretary = null }
            await(if (out) "내 기록 · 외부 AI에 보냈어요" else "내 기록 · 기기에서만 처리")
            rule.onNodeWithContentDescription("대화 지우기").performClick()
            rule.waitForIdle()
        }
        assertTrue(fake.asked.isEmpty())
    }

    // ---- 화면 ----

    /** 정리할 것을 보러 들어오면 곧 답이 놓인다. 그 앞에 인사가 비치지 않는다. */
    @Test fun openingTheReviewNeverFlashesTheGreeting() {
        daily = AgentOutcome.Reviewed(listOf(TodayItem("헬스장 결제가 다가와요", "1월 9일에 나가요.", null, null)), emptyList(), emptyList())
        review = "정리할 것"
        secretary = fake
        rule.mainClock.autoAdvance = false
        show()
        repeat(12) {
            rule.onAllNodesWithTag("greeting").assertCountEquals(0)
            rule.mainClock.advanceTimeByFrame()
        }
        rule.mainClock.autoAdvance = true
        await("헬스장 결제가 다가와요")
    }

    private val field get() = rule.onNodeWithTag("cancel-site")
    /** 사이트 칸이 잘린 높이. */
    private val hidden get() = field.fetchSemanticsNode().let { it.size.height - it.boundsInRoot.height }
    private fun assertWhole(at: String) = assertEquals(at, 0f, hidden, 1f)
    /** 칸이 다 보이면 대화를 옮기지 않고 바로 누른다. */
    private fun press() {
        if (hidden > 1f) field.performScrollTo()
        rule.mainClock.advanceTimeBy(400)
        field.performClick()
        rule.waitForIdle()
        field.assertIsFocused()
    }
    private fun raise(step: Int) {
        rule.mainClock.autoAdvance = false
        for (height in step..risen step step) {
            rule.runOnUiThread { keyboard = height }
            rule.mainClock.advanceTimeByFrame()
        }
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    /** 글자판이 천천히 올라와도, 한 번에 올라와도 사이트 칸이 글자판 위에 보인다. 적기 시작해 단추가 생겨도 그대로다. */
    private fun theSiteIsSeenAboveTheKeyboard() {
        show()
        for (step in listOf(risen / 12, risen)) {
            ask("별빛서재 해지해 줘")
            tap("서비스 직접 결제")
            press()
            raise(step)
            assertWhole("글자판 $step")
            field.performTextInput("e")
            rule.waitForIdle()
            assertWhole("첫 글자")
            field.performTextInput("xample.com")
            field.performImeAction()
            rule.runOnUiThread { keyboard = 0 }
            rule.waitForIdle()
            rule.onNodeWithTag("assistant-input").assertIsDisplayed()
            rule.onNodeWithText("example.com 화면을 열어요", substring = true).assertIsDisplayed()
            rule.onNodeWithContentDescription("대화 지우기").performClick()
            rule.waitForIdle()
        }
    }

    @Test fun theSiteIsSeenWhileTyping() = theSiteIsSeenAboveTheKeyboard()

    @Test @Config(qualifiers = "ko-rKR-w360dp-h780dp-xhdpi", fontScale = 1.3f) fun theSiteIsSeenOnASmallerScreen() = theSiteIsSeenAboveTheKeyboard()

    /** 가로 화면에서는 글자판이 떠 있는 동안만 대화의 입력란이 자리를 비킨다. */
    @Test @Config(qualifiers = "ko-rKR-w780dp-h360dp-xhdpi") fun theSiteHasRoomInLandscape() {
        show()
        ask("별빛서재 해지해 줘")
        tap("서비스 직접 결제")
        press()
        rule.onNodeWithTag("assistant-input").assertExists()
        raise(20)
        assertWhole("가로")
        rule.onNodeWithTag("assistant-input").assertDoesNotExist()
        rule.runOnUiThread { keyboard = 0 }
        rule.waitForIdle()
        rule.onNodeWithTag("assistant-input").assertIsDisplayed()
    }

    /** 다 올라온 글자판의 높이. */
    private val risen get() = if (rule.activity.resources.configuration.screenHeightDp < 480) 200 else 360
}
