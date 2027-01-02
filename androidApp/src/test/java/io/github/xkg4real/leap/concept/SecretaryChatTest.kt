package io.github.xkg4real.leap.concept

import android.os.Looper
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Checked
import io.github.xkg4real.leap.agent.Noticed
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.agent.TodayItem
import io.github.xkg4real.leap.agent.noticed
import io.github.xkg4real.leap.assistant.*
import io.github.xkg4real.leap.assistant.ui.AssistantScreen
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Outcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** 기록을 보고 답하는 비서가 켜진 대화. 누가 답하는지, 멈추기와 늦은 답, 제안의 저장과 앞말을 가짜 비서로 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w360dp-h780dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SecretaryChatTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private class Asked(val question: String, val before: List<Said>, val book: AgentBook, val thread: Thread)

    /** 정해 둔 차례대로 답한다. */
    private class Fake(override val provider: String = "Anthropic · Claude Haiku 5.5", override val share: Share = Share()) : Secretary {
        override var left by mutableStateOf<Int?>(null)
        val asked = mutableListOf<Asked>()
        val answers = ArrayDeque<suspend (AgentWatch) -> AgentOutcome>()
        override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch): AgentOutcome {
            asked += Asked(question, before, book, Thread.currentThread())
            return (answers.removeFirstOrNull() ?: error("정해 둔 답이 없어요"))(watch)
        }
        override suspend fun review(book: AgentBook, watch: AgentWatch) = error("대화에서는 부르지 않는다")
        fun says(title: String, detail: String = "", cards: List<Card> = emptyList(), checked: List<Checked> = emptyList()) =
            answers.add { AgentOutcome.Answered(Reply(title, detail, cards = cards), checked) }
        fun fails(reason: String) = answers.add { AgentOutcome.Failed(reason) }
    }

    private val today = LocalDate.of(2026, 12, 1).toEpochDay()
    private val session = AssistantSession()
    private val fake = Fake()
    private var secretary by mutableStateOf<Secretary?>(fake)
    private var router by mutableStateOf<QuestionRouter?>(null)
    private var open by mutableStateOf(true)
    private var records by mutableStateOf(emptyList<FollowUp>())
    private var tasks by mutableStateOf(emptyList<CheckTask>())
    private var receipts by mutableStateOf(emptyList<Payment>())
    private var access by mutableStateOf(DetectionAccess.READY)
    /** 감지 내역을 읽는 일. 다 읽기 전에는 끝나지 않고, 읽지 못하면 거짓이다. */
    private var read = CompletableDeferred(true)
    private var daily by mutableStateOf<AgentOutcome.Reviewed?>(null)
    /** 먼저 살펴볼 때 알림에서 읽은 것. */
    private var dailyNoticed by mutableStateOf<Noticed?>(null)
    private var plan by mutableStateOf<String?>(null)
    /** 저장한 묶음. 되돌리면 빠진다. */
    private val saved = mutableListOf<List<Entry>>()

    private fun show() {
        rule.runOnUiThread {
            rule.activity.setContent {
                if (open) AssistantScreen(records, today, {}, {}, session = session, demo = false, secretary = secretary, router = router, tasks = tasks,
                    book = { if (read.await()) AgentBook(Ledger(records, emptyList(), tasks = tasks), io.github.xkg4real.leap.date.LocalDate.ofEpochDay(today), receipts, share = it) else null }, access = access,
                    samples = listOf(SampleCharge("trial", "시험구독", 9_900, 5, false, 0, CUSTOM_SERVICE)), receipts = receipts, daily = daily, dailyNoticed = dailyNoticed,
                    openPlan = plan, onRecord = { entries, done ->
                        saved += entries
                        done(Recorded.Done { back -> saved -= entries; back(true) })
                    })
            }
        }
        rule.waitForIdle()
    }

    private val typing = hasContentDescription("답을 준비하고 있어요")
    private val sent = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "보낸 말")
    private fun count(matcher: SemanticsMatcher) = rule.onAllNodes(matcher).fetchSemanticsNodes().size
    private fun type(text: String) = rule.onNodeWithTag("assistant-input").performTextReplacement(text)
    private fun typed() = rule.onNodeWithTag("assistant-input").fetchSemanticsNode().config[SemanticsProperties.EditableText].text
    private fun press() {
        rule.waitUntil(6_000) { count(hasContentDescription("보내기") and isEnabled()) == 1 }
        rule.onNodeWithContentDescription("보내기").performClick()
    }
    private fun send(text: String) {
        type(text)
        press()
    }
    private fun ask(text: String) {
        send(text)
        rule.waitUntil(6_000) { count(typing) == 0 }
        rule.waitForIdle()
    }
    private fun await(text: String) {
        rule.waitUntil(6_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }
    private fun tap(text: String) {
        val node = rule.onNode(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
        rule.waitForIdle()
    }
    /** 요청은 화면 밖에서 돈다. 화면을 그리는 일까지 마친 뒤에 확인한다. */
    private fun until(done: () -> Boolean) = rule.waitUntil(6_000) { rule.waitForIdle(); done() }
    private fun gone(text: String) = rule.onNodeWithText(text, substring = true).assertDoesNotExist()

    private fun card(amount: Long) = Card(Entry.Charge("trial", CUSTOM_SERVICE, "시험구독", amount = amount), "시험구독", listOf("금액" to "9,900원 → ${won(amount)}"))
    private val dear = card(12_000)
    private val cheap = card(11_000)
    private val remove = Card(Entry.Remove(Shelf.CHARGE, "trial"), "시험구독 삭제", listOf("금액" to "9,900원"))
    private val fee = "이번 달 구독료 얼마야?"
    private val feeOnPhone = "구독료 예정 9,900원"

    // ---- 누가 답하나 ----

    @Test fun one_aSecretGoesNowhere() {
        show()
        send("110-123-456789 이 계좌에서 얼마 나갔어?")
        await("입력을 지웠어요")
        assertTrue(fake.asked.isEmpty())
        assertEquals("" to 0, typed() to count(sent))
    }

    /** "응"과 "되돌려줘", "아니"는 비서가 만든 카드에 한 말이라도 기기가 처리한다. 여러 장은 한 번에 저장하고 한 번에 되돌린다. */
    @Test fun two_yesNoAndTakeItBackAreHandledOnThePhone() {
        fake.says("요금제를 바꾸고 하나를 정리할게요", "카드에서 확인해 주세요.", listOf(dear, remove))
        show()
        ask("구독을 좀 정리하고 싶어")
        await("저장 전이에요")
        assertTrue("확인하기 전에는 저장하지 않는다", saved.isEmpty())
        ask("응")
        await("기록하고 삭제했어요")
        assertEquals(listOf(listOf(dear.entry, remove.entry)), saved)
        rule.onNodeWithText("카드에서 확인해 주세요.", substring = true).assertExists()
        ask("되돌려줘")
        until { saved.isEmpty() }
        assertEquals("비서는 처음 한 번만 답했다", 1, fake.asked.size)

        fake.says("이렇게 바꿀까요?", cards = listOf(cheap))
        ask("그럼 하나만 바꾸면?")
        ask("아니")
        await("기록하지 않았어요")
        assertEquals(2 to true, fake.asked.size to saved.isEmpty())
    }

    @Test fun three_theAnswerToWhatThePhoneAskedStaysOnThePhone() {
        records = listOf(FollowUp("r", "netflix", BillingChannel.WEB, today - 40, today - 10, remind = false, outcome = Outcome.CHARGED, checkedDay = today))
        fake.fails("연결한 AI에서 답을 받지 못했어요")
        show()
        ask("왓챠 추가해줘")
        await("매달 얼마씩 나가나요?")
        ask("7,900원")
        await("매달 며칠에 결제되나요?")
        assertEquals("이어 읽은 말은 기기가 답한다", 1, fake.asked.size)
        // 되묻던 말을 버리고 다른 것을 물으면 비서가 답한다.
        fake.says("외식을 줄여 보세요")
        ask("이번 달 여유 있게 쓰려면 뭘 줄이면 좋을까?")
        await("외식을 줄여 보세요")
        assertEquals(2, fake.asked.size)
        fake.fails("연결한 AI에서 답을 받지 못했어요")
        ask("왓챠 추가해줘")
        fake.says("이렇게 문의해 보세요")
        ask("재결제 문의 문구 써줘")
        await("이렇게 문의해 보세요")
        assertEquals(4, fake.asked.size)
    }

    @Test fun three_givingUpWhatThePhoneAskedIsAlsoHandledOnThePhone() {
        fake.fails("연결한 AI에서 답을 받지 못했어요")
        show()
        ask("왓챠 추가해줘")
        ask("취소")
        await("기록하지 않았어요")
        assertEquals(1, fake.asked.size)
    }

    /** 받아쓰기 카드는 바로 나오고, 맡기면 비서의 답이 그 자리에 놓인다. */
    @Test fun four_aWholeRecordIsShownAtOnceAndCanBeHandedOver() {
        show()
        ask("시험구독 12,000원으로 바꿔줘")
        await("저장 전이에요")
        assertTrue(fake.asked.isEmpty())
        fake.says("구독료가 2,100원 늘어요", cards = listOf(dear))
        tap("비서에게 맡기기")
        await("구독료가 2,100원 늘어요")
        assertEquals(listOf("시험구독 12,000원으로 바꿔줘"), fake.asked.map { it.question })
        assertEquals("같은 말을 두 번 보낸 것처럼 보이지 않는다", 1, count(sent))
        assertEquals(1, count(hasTestTag("record-card")))
        gone("비서에게 맡기기")
        tap("기록하기")
        assertEquals(1, saved.size)
    }

    @Test fun five_aPressedSuggestionIsAnsweredOnThePhoneAndCanBeHandedOver() {
        show()
        rule.onNode(hasText("이번 달 정기지출 얼마야?") and hasClickAction()).performScrollTo().performClick()
        await("12월 정기지출 예정 9,900원")
        assertTrue(fake.asked.isEmpty())
        fake.fails("답을 만드는 데 시간이 너무 오래 걸렸어요")
        tap("비서에게 맡기기")
        await("비서가 답하지 못해 앱이 답했어요. 답을 만드는 데 시간이 너무 오래 걸렸어요.")
        assertEquals(1, count(sent))
        rule.onNodeWithText("12월 정기지출 예정 9,900원", substring = true).assertExists()
        // 다른 화면의 자금 계획 단추로 들어온 말도 누른 것이다.
        rule.runOnUiThread { plan = "한 달 계획" }
        await("월급 일정을 먼저 등록해 주세요")
        rule.onNodeWithText("비서에게 맡기기").assertExists()
        assertEquals(1, fake.asked.size)
    }

    @Test fun six_theRestIsAnsweredByTheSecretary() {
        router = object : QuestionRouter {
            override val provider = "Anthropic"
            override val reach = Reach.BOTH
            override val ownKey = true
            override suspend fun route(question: String): RouteResult = error("문장 하나만 보내는 길은 쓰지 않는다")
        }
        fake.says("구독 한 개에 9,900원이 나가요", "시험구독이에요.", checked = listOf(Checked("정기지출", listOf("시험구독 9,900원 매달 5일")), Checked("이번 달 요약", listOf("합계 9,900원")),
            Checked("비서가 정한 가정", listOf("340,000원"))))
        show()
        rule.onNodeWithText("내 기록 · 외부 전송 켜짐").assertExists()
        ask(fee)
        await("구독 한 개에 9,900원이 나가요")
        gone(feeOnPhone)
        rule.onNodeWithText("AI가 만든 답").assertExists()
        noProviderInChat()
        for (single in listOf("이 문장 보내기", "외부 AI로 읽기", "비서에게 맡기기", "보내기를 누를 때만", "기기에서만 처리")) gone(single)
        assertNotSame("도구 계산은 화면을 멈추지 않는다", Looper.getMainLooper().thread, fake.asked.single().thread)
        // 비서가 고른 금액은 확인한 기록이 아니라서 펼치지 않아도 보인다.
        rule.onNodeWithText("비서가 정한 가정 · 340,000원").assertExists()
        // 확인한 기록은 접혀 있다.
        val fold = rule.onNodeWithText("확인한 기록 2가지").performScrollTo()
        fold.assertTouchHeightIsEqualTo(48.dp).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "접힘"))
        gone("합계 9,900원")
        fold.performClick()
        rule.waitForIdle()
        fold.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "펼쳐짐"))
        for (line in listOf("시험구독 9,900원 매달 5일", "이번 달 요약", "합계 9,900원")) rule.onNodeWithText(line, substring = true).assertExists()
        // 못 알아듣는 말에도 문장을 보내겠냐고 묻지 않는다. 비서가 답하지 못했을 때도 같다.
        fake.fails("인터넷 연결을 확인해 주세요.")
        ask("넷플 예전 그거")
        await("비서가 답하지 못해 앱이 답했어요. 인터넷 연결을 확인해 주세요.")
        gone("이 문장 보내기")
    }

    /** 앞의 답에서 길게 펼쳐도 누른 자리가 화면 밖으로 밀리지 않고, 화면 맨 아래에서 펼쳐도 펼친 내용이 보인다. */
    @Test fun whatWasCheckedStaysInViewWhenUnfolded() {
        fun fold(order: Int) = rule.onAllNodesWithText("확인한 기록 1가지")[order]
        fake.says("시험구독부터 정리해 보세요", checked = listOf(Checked("정기지출", List(30) { "구독 ${it + 1} 9,900원" })))
        fake.says("그렇게 하면 돼요", checked = listOf(Checked("목표", listOf("여행 자금"))))
        fake.says("이렇게 바꿀까요?", "월급에서 정기지출과 적금을 뺀 돈으로 셌어요. ".repeat(6), listOf(dear, remove), listOf(Checked("이번 달 요약", listOf("합계 9,900원"))))
        show()
        ask("뭘 줄이면 좋을까?")
        ask("그럼 어떻게 하면 돼?")
        await("그렇게 하면 돼요")
        fold(0).assertIsDisplayed().performClick()
        rule.waitForIdle()
        fold(0).assertIsDisplayed()
        rule.onNodeWithText("구독 1 9,900원", substring = true).assertIsDisplayed()

        ask("카드로 보여 줘")
        await("저장 전이에요")
        fold(2).performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("합계 9,900원", substring = true).assertIsDisplayed()
    }

    // ---- 알림에서 읽은 가게의 이름 ----

    private fun paid(shop: String) = Payment("p-$shop", SHOP, 23_400, today - 1, 0, shop = shop)

    /** 지운 뒤에는 어느 말이 가게의 이름인지 모른다. 그 이름이 든 앞말을 함께 보내지 않는다. */
    @Test fun wordsAboutErasedPaymentsAreNotSentAgain() {
        receipts = listOf(paid("별빛의원"))
        fake.says("별빛의원에 가장 많이 갔어요")
        fake.says("그렇게 하면 돼요")
        fake.says("다음 달도 같아요")
        show()
        ask("제일 많이 간 곳은 어디였을까?")
        await("별빛의원에 가장 많이 갔어요")
        rule.runOnIdle { receipts = emptyList() }
        ask("그럼 뭐부터 줄이면 좋을까?")
        await("그렇게 하면 돼요")
        assertEquals(emptyList<Said>(), fake.asked.last().before)
        // 지운 뒤에 나눈 말은 다시 이어진다.
        ask("다음 달에는 어떨까?")
        await("다음 달도 같아요")
        assertEquals(listOf("그럼 뭐부터 줄이면 좋을까?", "그렇게 하면 돼요"), fake.asked.last().before.map { it.text })
    }

    /** 앱을 막 켰을 때는 감지 내역을 아직 읽는 중이다. 다 읽은 뒤의 기록으로 묻는다. */
    @Test fun aQuestionWaitsUntilTheDetectionsAreRead() {
        read = CompletableDeferred()
        access = DetectionAccess.LOADING
        fake.says("23,400원을 썼어요")
        fake.says("그대로예요")
        show()
        send("별빛의원에 얼마나 쓴 거지?")
        await("감지 내역을 읽고 있어요")
        assertTrue(fake.asked.isEmpty())
        rule.runOnIdle {
            receipts = listOf(paid("별빛의원"))
            access = DetectionAccess.READY
            read.complete(true)
        }
        await("23,400원을 썼어요")
        assertEquals(listOf("별빛의원"), fake.asked.single().book.payments.map { it.shop })
        ask("그 뒤로도 그럴까?")
        await("그대로예요")
        assertEquals("읽은 뒤에 한 답이라 이어진다", 2, fake.asked.last().before.size)
    }

    @Test fun ifTheDetectionsCannotBeReadThePhoneAnswersAndTellsWhy() {
        read = CompletableDeferred(false)
        access = DetectionAccess.FAILED
        show()
        ask(fee)
        await("비서가 답하지 못해 앱이 답했어요. 감지 내역을 읽지 못해 결제한 곳의 이름을 가릴 수 없어서 보내지 않았어요. 감지 설정에서 다시 읽어 주세요.")
        rule.onNodeWithText(feeOnPhone, substring = true).assertExists()
        assertTrue(fake.asked.isEmpty())
        gone("외부 AI에 보냈어요")
        // 다시 읽은 뒤에는 그 자리에서 다시 맡길 수 있다.
        read = CompletableDeferred(true)
        rule.runOnIdle { access = DetectionAccess.READY }
        fake.says("구독 한 개에 9,900원이 나가요")
        tap("다시 시도")
        await("구독 한 개에 9,900원이 나가요")
        assertEquals(1, fake.asked.size)
    }

    // ---- 멈추기, 늦은 답, 화면을 떠나기 ----

    /** 취소를 듣지 않는 비서라도 화면은 바로 비고, 나중에 온 답은 버린다. */
    @Test fun stoppingClearsTheScreenAtOnceAndTheLateAnswerIsDropped() {
        val late = CompletableDeferred<Unit>()
        fake.answers.add { watch ->
            watch.doing("정기지출을 확인하고 있어요")
            withContext(NonCancellable) { late.await() }
            AgentOutcome.Answered(Reply("늦은 답이에요", "", cards = listOf(dear)), emptyList())
        }
        show()
        send(fee)
        await("정기지출을 확인하고 있어요")
        rule.onNode(typing).assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "정기지출을 확인하고 있어요"))
        until { count(hasContentDescription("멈추기")) == 1 }
        rule.onNodeWithContentDescription("보내기").assertDoesNotExist()
        rule.onNodeWithContentDescription("멈추기").assertTouchHeightIsEqualTo(48.dp).performClick()
        rule.waitForIdle()
        assertEquals(0 to 0, count(typing) to count(sent))
        assertEquals("물은 말은 고쳐 물을 수 있게 돌아온다", fee, typed())

        // 멈춘 요청이 끝나기 전에 새로 물어도 섞이지 않는다.
        val next = CompletableDeferred<Unit>()
        fake.answers.add { next.await(); AgentOutcome.Answered(Reply("새 답이에요", ""), emptyList()) }
        send("다른 것도 물어볼게")
        until { fake.asked.size == 2 }
        late.complete(Unit)
        rule.waitForIdle()
        assertEquals(1, count(typing))
        gone("늦은 답이에요")
        next.complete(Unit)
        await("새 답이에요")
        gone("늦은 답이에요")
        rule.onNodeWithTag("record-card").assertDoesNotExist()
    }

    /** 급하게 두 번 눌러도 보내자마자 멈추거나, 멈추자마자 되돌아온 말을 다시 보내지 않는다. */
    @Test fun aSecondQuickTapDoesNotPressTheButtonThatTookThePlace() {
        fake.answers.add { CompletableDeferred<Unit>().await(); error("오지 않는다") }
        show()
        type(fee)
        rule.waitForIdle()
        val button = rule.onNodeWithContentDescription("보내기").getBoundsInRoot()
        fun tap() = rule.onRoot().performTouchInput { click(Offset(((button.left + button.right) / 2).toPx(), ((button.top + button.bottom) / 2).toPx())) }
        rule.mainClock.autoAdvance = false
        tap()
        repeat(200) { if (fake.asked.isEmpty()) { Thread.sleep(10); shadowOf(Looper.getMainLooper()).idle() } }
        assertEquals(1, fake.asked.size)
        rule.mainClock.advanceTimeBy(100)
        tap()
        rule.mainClock.advanceTimeBy(100)
        assertEquals(1, count(typing))
        rule.mainClock.advanceTimeBy(1_000)
        tap()
        rule.mainClock.advanceTimeBy(100)
        assertEquals("기다리는 중에는 멈출 수 있다", 0 to fee, count(typing) to typed())
        tap()
        rule.mainClock.advanceTimeBy(100)
        assertEquals(0 to fee, count(typing) to typed())
        rule.mainClock.advanceTimeBy(1_000)
        rule.onNodeWithContentDescription("보내기").assertIsEnabled()
    }

    @Test fun whatIsBeingTypedIsNotOverwrittenAndCannotBeSentMeanwhile() {
        fake.answers.add { CompletableDeferred<Unit>().await(); error("오지 않는다") }
        show()
        send(fee)
        rule.waitUntil(6_000) { count(hasContentDescription("멈추기")) == 1 }
        type("다음에 물을 말")
        rule.onNodeWithTag("assistant-input").performImeAction()
        assertEquals(1, fake.asked.size)
        rule.onNodeWithContentDescription("멈추기").performClick()
        rule.waitForIdle()
        assertEquals("다음에 물을 말", typed())
        assertEquals(0, count(sent))
    }

    @Test fun theRequestGoesOnWhileTheScreenIsTurnedOrLeft() {
        val answer = CompletableDeferred<Unit>()
        fake.answers.add { watch ->
            watch.doing("목표를 확인하고 있어요")
            answer.await()
            AgentOutcome.Answered(Reply("떠난 사이에 온 답이에요", ""), emptyList())
        }
        show()
        send(fee)
        await("목표를 확인하고 있어요")
        rule.activityRule.scenario.recreate()
        show()
        rule.onNode(hasText(fee) and sent).assertIsDisplayed()
        rule.onNodeWithText("목표를 확인하고 있어요", substring = true).assertIsDisplayed()
        assertEquals("", typed())
        rule.runOnUiThread { open = false }
        rule.waitForIdle()
        answer.complete(Unit)
        until { session.started }
        rule.runOnUiThread { open = true }
        await("떠난 사이에 온 답이에요")
        assertEquals(1 to 0, fake.asked.size to count(typing))
    }

    /** 비서가 답하는 사이에 다른 화면에서 물으며 들어오면, 앞의 답이 나온 뒤에 묻는다. */
    @Test fun aQuestionFromAnotherPageWaitsForTheAnswer() {
        val answer = CompletableDeferred<Unit>()
        fake.answers.add { answer.await(); AgentOutcome.Answered(Reply("먼저 물은 답이에요", ""), emptyList()) }
        show()
        send(fee)
        until { fake.asked.size == 1 }
        rule.runOnUiThread { plan = "한 달 계획" }
        rule.waitForIdle()
        answer.complete(Unit)
        await("먼저 물은 답이에요")
        await("월급 일정을 먼저 등록해 주세요")
        assertEquals(2, count(sent))
    }

    /** 지우기, 예시 전환, 동의 거두기는 하던 요청을 끊는다. 스스로 끊긴 요청도 실패가 아니라 멈춘 것이다. */
    @Test fun clearingChangingAndWithdrawingCancelTheRequest() {
        var cancelled = 0
        fun hang() = fake.answers.add {
            try { CompletableDeferred<Unit>().await() } finally { cancelled++ }
            error("오지 않는다")
        }
        show()
        hang()
        send(fee)
        until { fake.asked.size == 1 }
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        until { cancelled == 1 }
        rule.waitForIdle()
        assertEquals("" to 0, typed() to count(sent))

        for (next in listOf(Fake(), null)) {
            rule.runOnUiThread { secretary = fake }
            rule.waitForIdle()
            hang()
            send(fee)
            rule.waitUntil(6_000) { count(hasContentDescription("멈추기")) == 1 }
            rule.runOnUiThread { secretary = next }
            rule.waitForIdle()
            assertEquals(0 to fee, count(typing) to typed())
        }
        until { cancelled == 3 }
        rule.onNodeWithText("내 기록 · 외부 AI에 보냈어요").assertExists()

        rule.runOnUiThread { secretary = fake }
        rule.waitForIdle()
        fake.answers.add { throw CancellationException("연결이나 동의가 바뀌었어요") }
        send(fee)
        until { typed() == fee }
        rule.waitForIdle()
        gone("비서가 답하지 못해")
        assertEquals(0 to 0, count(typing) to count(sent))
    }

    // ---- 답하지 못한 때 ----

    @Test fun aFailureShowsThePhoneAnswerWithOneLineAndCanBeTriedAgain() {
        fake.fails("답을 만드는 데 시간이 너무 오래 걸렸어요")
        fake.answers.add { error("뜻밖의 고장") }
        fake.says("구독 한 개에 9,900원이 나가요")
        show()
        ask(fee)
        await("비서가 답하지 못해 앱이 답했어요. 답을 만드는 데 시간이 너무 오래 걸렸어요.")
        rule.onNodeWithText(feeOnPhone, substring = true).assertExists()
        gone("AI가 만든 답")
        tap("다시 시도")
        await("답을 만들다가 문제가 생겼어요.")
        rule.onNodeWithText(feeOnPhone, substring = true).assertExists()
        tap("다시 시도")
        await("구독 한 개에 9,900원이 나가요")
        for (old in listOf(feeOnPhone, "비서가 답하지 못해", "다시 시도")) gone(old)
        assertEquals(1, count(sent))
        assertEquals(listOf(fee, fee, fee), fake.asked.map { it.question })
    }

    /** 200자를 넘는 말은 기기가 읽지 않고 비서에게 보낸다. */
    @Test fun aLongQuestionGoesToTheSecretaryUpToSixHundred() {
        val long = "이번 달에는 여행도 가야 하고 부모님 생신도 있어서 걱정이에요. ".repeat(12).take(400)
        fake.says("여행과 생신을 함께 준비해 볼게요")
        fake.fails("답을 만드는 데 시간이 너무 오래 걸렸어요")
        show()
        ask(long)
        await("여행과 생신을 함께 준비해 볼게요")
        assertEquals(long.trim(), fake.asked.single().question)
        ask(long)
        await("앱은 긴 말을 읽지 못해요")
        type("가".repeat(601))
        rule.onNodeWithText("질문은 600자까지 입력할 수 있어요.").assertIsDisplayed()
        rule.onNodeWithContentDescription("보내기").assertIsNotEnabled()
        rule.runOnUiThread { secretary = null }
        rule.onNodeWithText("질문은 200자까지 입력할 수 있어요.").assertIsDisplayed()
    }

    /** 기기가 되묻던 중이거나 확인을 기다리는 카드가 있어도 긴 말은 기기가 가로채지 않는다. */
    @Test fun aLongQuestionInTheMiddleOfARecordAlsoGoesToTheSecretary() {
        fake.says("여행과 생신을 함께 준비해 볼게요")
        show()
        ask("시험구독 12,000원으로 바꿔줘")
        await("저장 전이에요")
        ask("이번 달에는 여행도 가야 하고 부모님 생신도 있어서 걱정이에요. ".repeat(8))
        await("여행과 생신을 함께 준비해 볼게요")
    }

    // ---- 제안과 기록 ----

    @Test fun aNewProposalReplacesTheOneThatWasWaiting() {
        fake.says("12,000원으로 바꿀까요?", cards = listOf(dear))
        fake.says("11,000원으로 고쳤어요", cards = listOf(cheap))
        show()
        ask("요금제를 바꿔 보고 싶어")
        ask("조금 더 싼 걸로 해 줘")
        await("11,000원으로 고쳤어요")
        rule.onAllNodesWithText("아래에서 고친 내용을 확인해 주세요").assertCountEquals(1)
        rule.onAllNodesWithText("기록하기").assertCountEquals(1)
        ask("응")
        await("기록했어요")
        assertEquals(listOf(listOf(cheap.entry)), saved)
        // 앞의 카드를 비서가 알고 고칠 수 있게 카드의 내용과 상태를 알려 준다.
        val before = fake.asked[1].before
        assertEquals(listOf("요금제를 바꿔 보고 싶어", "12,000원으로 바꿀까요?"), before.map { it.text })
        assertEquals(listOf(dear) to "저장 전", before[1].cards to before[1].state)
    }

    /** 번호가 든 말을 막은 뒤에도 앞의 카드에 "응"이라고 할 수 있다. */
    @Test fun aBlockedMessageDoesNotForgetTheProposal() {
        fake.says("요금제를 바꿀게요", cards = listOf(dear))
        show()
        ask("요금제를 바꿔 보고 싶어")
        send("110-123-456789 이 계좌야")
        await("입력을 지웠어요")
        ask("응")
        await("기록했어요")
        assertEquals(1 to 1, saved.size to fake.asked.size)
    }

    /** 묻는 사이에 할 일만 바뀌어도 저장할 수 없다. 이미 저장한 카드의 되돌리기와 답은 결제 알림이 새로 와도 남는다. */
    @Test fun aCardFromOldRecordsCannotBeSavedAndANewReceiptHidesNothing() {
        val answer = CompletableDeferred<Unit>()
        fake.answers.add { answer.await(); AgentOutcome.Answered(Reply("이렇게 바꿀까요?", "", cards = listOf(dear)), emptyList()) }
        fake.says("새 기록으로 다시 봤어요", cards = listOf(cheap))
        show()
        send("요금제를 바꿔 보고 싶어")
        until { fake.asked.size == 1 }
        rule.runOnUiThread { tasks = listOf(CheckTask("t", "카드 명세서 확인", today + 3)) }
        answer.complete(Unit)
        await("그 사이에 기록이 바뀌었어요.")
        rule.onNodeWithText("기록하기").assertDoesNotExist()
        ask("응")
        await("그 사이에 기록이 바뀌어 저장하지 않았어요.")
        assertTrue(saved.isEmpty())
        tap("다시 물어보기")
        await("새 기록으로 다시 봤어요")
        assertEquals("요금제를 바꿔 보고 싶어", fake.asked.last().question)
        assertEquals("지금 기록을 보여 준다", 1, fake.asked.last().book.ledger.tasks.size)
        tap("기록하기")
        assertEquals(1, saved.size)

        val paid = today * 86_400_000L
        rule.runOnUiThread { receipts = listOf(Payment("n", "netflix", 13_500, today, paid)) }
        rule.waitForIdle()
        rule.onNodeWithText("새 기록으로 다시 봤어요").assertExists()
        gone("감지 내역이나 접근 상태가 변경됐어요")
        rule.runOnUiThread { tasks = emptyList() }
        rule.waitForIdle()
        tap("되돌리기")
        assertTrue(saved.isEmpty())
    }

    // ---- 하루에 물을 수 있는 횟수 ----

    /** 비서가 켜져 있을 때의 첫 말. 기록을 찾아 주는 도구가 아니라 일을 맡는 비서로 묻는다. */
    private val serving = SemanticsMatcher("맡을 일을 묻는 첫 말") { node ->
        node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { Regex("(맡아|챙겨|정리해) 드릴까요\\?").containsMatchIn(it.text) }
    }

    /** 한도가 없는 앱에는 아무것도 보이지 않는다. 다섯 번부터 화면 읽기에도 알리고, 다 쓰면 소용없는 단추를 뺀다. */
    @Test fun theNumberLeftIsQuietUntilItIsFew() {
        val spoken = SemanticsMatcher.keyIsDefined(SemanticsProperties.LiveRegion)
        show()
        gone("더 물을 수")
        rule.onNode(serving).assertExists()
        rule.runOnUiThread { fake.left = 0 }
        rule.waitForIdle()
        rule.onNode(serving).assertDoesNotExist()
        rule.runOnUiThread { fake.left = 6 }
        rule.waitForIdle()
        rule.onNode(hasText("오늘 6번 더 물을 수 있어요") and !spoken).assertExists()
        rule.runOnUiThread { fake.left = 5 }
        rule.waitForIdle()
        rule.onNode(hasText("오늘은 5번만 더 물을 수 있어요") and spoken).assertExists()
        fake.fails("지금은 비서가 답할 수 없어요.")
        ask("이번 달 어때 보여?")
        await("비서가 답하지 못해 앱이 답했어요. 지금은 비서가 답할 수 없어요.")
        rule.onNode(hasText("다시 시도") and hasClickAction()).assertExists()
        rule.runOnUiThread { fake.left = 0 }
        rule.waitForIdle()
        rule.onNode(hasText("한국 시각으로 자정이 지나면", substring = true) and spoken).assertExists()
        gone("다시 시도")
    }

    // ---- 비서에게 알려 주는 앞말 ----

    /** 기기의 답에는 결제한 곳과 금액이 있다. 비서에게는 답했다는 것만 알린다. */
    @Test fun theSecretaryIsNotToldWhatThePhoneAnswered() {
        receipts = listOf(Payment("n", "shop", 48_000, today, today * 86_400_000L, shop = "별빛정신과"))
        val recent = "최근 어디서 결제했어?"
        secretary = null
        show()
        ask("동의하기 전에 물은 말")
        rule.runOnUiThread { secretary = fake }
        rule.waitForIdle()
        fake.fails("답을 만드는 데 시간이 너무 오래 걸렸어요")
        ask(recent)
        await("별빛정신과")
        await("48,000원")
        fake.says("시험구독이 가장 커요", "한 달에 9,900원이에요.", cards = listOf(dear))
        fake.says("그렇게 하면 돼요")
        ask("그중 뭐가 제일 커?")
        ask("응")
        ask("다음 달에는 어떻게 될까?")
        await("그렇게 하면 돼요")
        assertEquals(emptyList<String>() to listOf(recent, "앱이 답함"), fake.asked[0].before.map { it.text } to fake.asked[1].before.map { it.text })
        val before = fake.asked[2].before
        assertEquals(listOf(recent, "앱이 답함", "그중 뭐가 제일 커?", "시험구독이 가장 커요\n한 달에 9,900원이에요.", "응", "앱이 답함"), before.map { it.text })
        assertEquals(listOf(true, false, true, false, true, false), before.map { it.mine })
        assertEquals(listOf(null, null, null, "저장함", null, null), before.map { it.state })
        assertFalse(fake.asked.any { asked -> asked.before.any { "별빛정신과" in it.text || "동의하기 전" in it.text } })

        // 회사, 동의나 범위가 바뀌면 앞말을 비운다.
        val next = Fake(share = Share(shops = true)).apply { says("처음 뵙겠습니다") }
        rule.runOnUiThread { secretary = next }
        rule.waitForIdle()
        ask("그럼 어떻게 할까?")
        await("처음 뵙겠습니다")
        assertEquals(emptyList<Said>() to true, next.asked.single().let { it.before to it.book.share.shops })
    }

    private fun noProviderInChat() {
        for (name in listOf("Anthropic", "Claude")) {
            rule.onNodeWithText(name, substring = true, useUnmergedTree = true).assertDoesNotExist()
            rule.onNodeWithContentDescription(name, substring = true, useUnmergedTree = true).assertDoesNotExist()
        }
    }

    // ---- 첫 화면 ----

    /** 비서가 할 수 있는 일의 예는 고쳐 쓰게 입력란에 넣는다. 기기가 먼저 받아 적는 말을 권하지 않는다. */
    @Test fun theFirstScreenSuggestsWhatTheSecretaryCanDo() {
        show()
        rule.onNode(serving).assertIsDisplayed()
        rule.onNodeWithText("내 기록 · 외부 전송 켜짐").assertIsDisplayed()
        rule.onNodeWithText("전송 내역은 이 기기에 최대 90일 남아요. 계좌·카드번호는 적지 마세요.").assertIsDisplayed()
        noProviderInChat()
        val helps = listOf("이번 달 여유 있게 쓰려면 뭘 줄이면 좋을까?", "5월까지 200만 원을 모으려면 뭘 바꾸면 좋을까?")
        for (help in helps) {
            rule.onNode(hasText(help) and hasClickAction()).performScrollTo().performClick()
            rule.waitForIdle()
            assertEquals(help, typed())
            fake.says("비서의 답이에요")
            press()
            await("비서의 답이에요")
            rule.onNodeWithContentDescription("대화 지우기").performClick()
            rule.waitForIdle()
        }
        assertEquals(helps, fake.asked.map { it.question })
        rule.onNodeWithText("더 보기").performClick()
        rule.waitForIdle()
        for (words in listOf("비서에게 맡기기", "비서에게 물으면 질문, 비서를 켠 뒤 나눈 앞의 대화, 비서가 찾은 기록을 Anthropic에 보내요.")) rule.onNodeWithText(words, substring = true).assertExists()
        gone("보내기를 누를 때만")
    }

    @Test fun whatWasLookedAtTodayEntersTheChatOnlyWhenPressed() {
        daily = AgentOutcome.Reviewed(listOf(TodayItem("시험구독 결제가 나흘 뒤예요", "9,900원이 빠져요.", AssistantLink.Monthly, null)), listOf(dear),
            listOf(Checked("정기지출", listOf("시험구독 9,900원 매달 5일"))))
        show()
        rule.onNodeWithTag("greeting").assertIsDisplayed()
        gone("시험구독 결제가 나흘 뒤예요")
        assertFalse(session.started)
        tap("오늘 할 일 1가지를 찾았어요")
        rule.onNodeWithText("시험구독 결제가 나흘 뒤예요", substring = true).assertExists()
        rule.onAllNodesWithText("AI가 만든 답").assertCountEquals(2) // 오늘의 답과 제안 카드
        noProviderInChat()
        for (part in listOf("확인한 기록 1가지", "정기지출 보기")) rule.onNodeWithText(part).assertExists()
        ask("응")
        await("기록했어요")
        assertEquals(1 to 0, saved.size to fake.asked.size)
        // 살펴볼 때 기록은 이미 나갔다. 비서를 꺼도 기기에서만 처리했다고 적지 않는다.
        rule.runOnUiThread { secretary = null }
        rule.onNodeWithText("내 기록 · 외부 AI에 보냈어요").assertExists()
    }

    /** 아침에 살펴본 글의 합계와 지금 합계를 빼면 그 사이의 결제 한 건이 나온다. 합계를 보내지 않는 앱에는 뺄 것이 없다. */
    @Test fun theMorningTotalsAreNotToldAfterAnotherPayment() {
        receipts = listOf(paid("별빛의원"), paid("달빛책방"))
        daily = AgentOutcome.Reviewed(listOf(TodayItem("이번 달에 46,800원을 썼어요", "지난달보다 많아요.", AssistantLink.Monthly, null)), emptyList(), emptyList())
        dailyNoticed = AgentBook(Ledger(records, emptyList()), io.github.xkg4real.leap.date.LocalDate.ofEpochDay(today), receipts).noticed()
        show()
        fun before(helper: Fake): List<String> {
            rule.runOnUiThread { secretary = helper }
            rule.waitForIdle()
            if (session.started) rule.onNodeWithContentDescription("대화 지우기").performClick()
            rule.waitForIdle()
            tap("오늘 할 일 1가지를 찾았어요")
            helper.says("그렇게 하면 돼요")
            ask("그럼 뭐부터 줄이면 좋을까?")
            await("그렇게 하면 돼요")
            return helper.asked.last().before.map { it.text }
        }
        val told = listOf("오늘 할 일 1가지를 찾았어요\n이번 달에 46,800원을 썼어요\n지난달보다 많아요.")
        assertEquals("그 뒤로 달라진 것이 없으면 이어 묻는다", told, before(Fake()))
        rule.runOnIdle { receipts = receipts + paid("새봄약국") }
        assertEquals(emptyList<String>(), before(Fake()))
        assertEquals(told, before(Fake(share = Share(notices = false))))
        assertEquals(told, before(Fake(share = Share(shops = true))))
        // 앱을 고치기 전에 살펴본 글처럼 그때 무엇을 보았는지 모른다.
        rule.runOnIdle { dailyNoticed = null }
        assertEquals(emptyList<String>(), before(Fake()))
        assertEquals(told, before(Fake(share = Share(shops = true))))
    }

    /** 비서가 없으면 새로 받는 것이 있어도 화면이 그대로이고, 직접 적은 말도 기기가 답한다. */
    @Test fun withoutASecretaryNothingChanges() {
        secretary = null
        daily = AgentOutcome.Reviewed(listOf(TodayItem("보이지 않는다", "", null, null)), emptyList(), emptyList())
        show()
        val shown = rule.onRoot().captureToImage().asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, false)
        rule.runOnUiThread {
            rule.activity.setContent {
                AssistantScreen(emptyList(), today, {}, {}, session = session, demo = false,
                    samples = listOf(SampleCharge("trial", "시험구독", 9_900, 5, false, 0, CUSTOM_SERVICE)), onRecord = { _, _ -> })
            }
        }
        rule.waitForIdle()
        assertTrue(shown.sameAs(rule.onRoot().captureToImage().asAndroidBitmap().copy(android.graphics.Bitmap.Config.ARGB_8888, false)))
        show()
        ask(fee)
        await(feeOnPhone)
        rule.onNodeWithText("내 기록 · 기기에서만 처리").assertExists()
        for (words in listOf("비서", "AI가 만든 답", "멈추기")) gone(words)
        rule.onNodeWithContentDescription("멈추기").assertDoesNotExist()
        assertTrue(fake.asked.isEmpty())
    }
}
