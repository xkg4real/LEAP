package io.github.xkg4real.leap.concept

import androidx.activity.compose.setContent
import androidx.compose.runtime.key
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.assistant.QuestionRouter
import io.github.xkg4real.leap.assistant.Reach
import io.github.xkg4real.leap.assistant.RecordCode
import io.github.xkg4real.leap.assistant.RouteResult
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.ui.AssistantScreen
import io.github.xkg4real.leap.automation.Payment
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** 아직 어떤 앱도 연결하지 않는 바깥 해석을 가짜 통로로 시험한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RouteOfferTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private class FakeRouter(vararg answers: RouteResult, override val reach: Reach = Reach.RECORDS, override val takesRecords: Boolean = false,
        override val ownKey: Boolean = false) : QuestionRouter {
        override val provider = "OpenAI"
        override val terms = listOf("받는 곳" to "OpenAI(미국)")
        var prepared = 0
        override var needsConsent = false
        override fun agree() { needsConsent = false }
        override suspend fun prepare() { prepared++ }
        val sent = mutableListOf<String>()
        val answers = ArrayDeque(answers.toList())
        var gate: CompletableDeferred<Unit>? = null
        override suspend fun record(masked: String) = route(masked)
        override suspend fun route(question: String): RouteResult {
            sent += question
            gate?.await()
            return answers.removeFirstOrNull() ?: error("닫힌 연결")
        }
    }

    private val today = LocalDate.of(2026, 12, 24)
    private val unclear = "넷플 예전 그거"
    private val netflix = RouteResult.Found("SUBSCRIPTIONS", "netflix", "last_month")

    private fun show(router: QuestionRouter?, demo: Boolean = false, access: DetectionAccess = DetectionAccess.READY) {
        val paid = LocalDate.of(2026, 11, 3).toEpochDay()
        rule.runOnUiThread {
            // 같은 자리에 다시 그리면 이전 대화가 남으므로 매번 새 화면으로 시작한다.
            val visit = Any()
            rule.activity.setContent { key(visit) {
                AssistantScreen(emptyList(), today.toEpochDay(), {}, {}, router = router, demo = demo, access = access,
                    samples = listOf(SampleCharge("netflix", "넷플릭스", 17_000, 25, false, 0)),
                    receipts = listOf(Payment("n", "netflix", 13_500, paid, paid * 86_400_000L)))
            } }
        }
        rule.waitForIdle()
    }

    private fun ask(question: String) {
        rule.onNodeWithTag("assistant-input").performTextInput(question)
        rule.onNodeWithContentDescription("보내기").performClick()
        // 답이 나온 뒤에 확인해야 "없다"는 단언이 뜻을 가진다.
        rule.waitUntil(6_000) { rule.onAllNodesWithContentDescription("답을 준비하고 있어요").fetchSemanticsNodes().isEmpty() }
        rule.waitForIdle()
    }

    private fun await(text: String) = rule.waitUntil(6_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun send() = rule.onNodeWithText("이 문장 보내기").performScrollTo().performClick()

    private fun assertLabelTellsTheSentenceLeft() {
        rule.onNodeWithText("내 기록 · 보낸 문장만 외부에서 해석").assertExists()
        rule.onNodeWithText("기기에서만 처리", substring = true).assertDoesNotExist()
    }

    @Test fun theFirstSendingShowsEveryTermAndAsksForConsent() {
        val router = FakeRouter(RouteResult.Unavailable, netflix).apply { needsConsent = true }
        show(router)
        ask(unclear)
        await("동의하고 보내기")
        rule.onNodeWithText("OpenAI(미국)").assertExists()
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        rule.onNodeWithText("자세한 내용 접기").assertDoesNotExist()
        assertTrue(router.needsConsent && router.sent.isEmpty() && router.prepared == 0)
        rule.onNodeWithText("동의하고 보내기").performScrollTo().performClick()
        await("지금은 확인하지 못했어요")
        assertEquals(listOf(unclear), router.sent)
        assertEquals(false, router.needsConsent)
        // 동의는 한 번만 받지만 문장은 계속 한 번씩 허락받는다.
        rule.onNodeWithText("OpenAI(미국)").assertDoesNotExist()
        send()
        await("13,500원")
        assertEquals(2, router.sent.size)
    }

    @Test fun theSentenceLeavesOnlyAfterItIsShownAndSentByHand() {
        val router = FakeRouter(netflix)
        show(router)
        ask(unclear)
        await("외부 AI에게 뜻을 물어볼까요?")
        rule.onNodeWithText("“$unclear”").assertExists()
        rule.onNodeWithText("LEAP 서버를 거쳐 OpenAI에 보내요.", substring = true).assertExists()
        assertTrue(router.sent.isEmpty())
        rule.onNodeWithText("내 기록 · 기기에서만 처리").assertExists()
        send()
        await("11월 넷플릭스 13,500원")
        assertLabelTellsTheSentenceLeft()
        assertEquals(listOf(unclear), router.sent)
        rule.onNodeWithText("외부 AI(OpenAI)가 ‘지난달 넷플릭스 얼마였지?’로 해석했어요.", substring = true).assertExists()
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
    }

    /** 감지 내역을 읽지 못했으면 어느 말이 가게의 이름인지 몰라 보내기를 권하지 않는다. */
    @Test fun nothingIsOfferedWhileTheShopNamesAreUnknown() {
        val router = FakeRouter(netflix)
        show(router, access = DetectionAccess.FAILED)
        ask(unclear)
        await("감지 내역을 읽지 못해 결제한 곳의 이름을 가릴 수 없어서 외부 AI에 보낼 수 없어요. 감지 설정에서 다시 읽어 주세요.")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        rule.onNodeWithText("외부 AI로 읽기", substring = true).assertDoesNotExist()
        assertTrue(router.sent.isEmpty())
    }

    @Test fun nothingIsOfferedWithoutARouterInTheWalkthroughOrForAnUnderstoodQuestion() {
        show(null)
        ask(unclear)
        await("어떤 걸 알려드릴까요?")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        val router = FakeRouter(netflix)
        show(router, demo = true)
        ask(unclear)
        await("어떤 걸 알려드릴까요?")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        show(router)
        ask("넷플릭스 요금 얼마야?")
        await("구독료 예정")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        ask("계좌번호 1234 5678 뭐였지")
        await("입력을 지웠어요")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        assertTrue(router.sent.isEmpty())
    }

    @Test fun aRouterForTheExamplesWorksOnlyThereAndAnOwnKeyExplainsItself() {
        val router = FakeRouter(RouteResult.Failed("키가 맞지 않아요."), netflix, reach = Reach.EXAMPLES, ownKey = true)
        show(router)
        ask(unclear)
        await("어떤 걸 알려드릴까요?")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        assertEquals(0, router.prepared)
        show(router, demo = true)
        ask(unclear)
        await("본인 API 키로 OpenAI에 바로 보내요.")
        assertEquals(1, router.prepared)
        rule.onNodeWithText("OpenAI(미국)").assertDoesNotExist()
        rule.onNodeWithText("받는 곳과 보관 기간 보기").performScrollTo().performClick()
        rule.onNodeWithText("OpenAI(미국)").assertExists()
        send()
        await("키가 맞지 않아요.")
        rule.onNodeWithText("예시 내역 · 보낸 문장만 외부에서 해석").assertExists()
        send()
        await("11월 넷플릭스 13,500원")
        assertEquals(listOf(unclear, unclear), router.sent)
    }

    // 아래 탭과 글자판을 뺀 만큼 작은 화면에서도 보낼 문장이 가려지지 않아야 한다.
    @Test @Config(qualifiers = "ko-rKR-w360dp-h620dp-xhdpi") fun aRecordLeavesMaskedAndOnlyFromTheServedConversations() {
        val (watcha, tving) = listOf("왓챠", "티빙").map { RecordCode.of("add", "subscription", it, "금액1", "set", "날짜1", "month", false)!! }
        val router = FakeRouter(RouteResult.Records(listOf(watcha)), RouteResult.Records(emptyList()),
            RouteResult.Records(listOf(tving)), RouteResult.Records(listOf(watcha)), reach = Reach.BOTH, takesRecords = true, ownKey = true)
        val said = "왓챠를 요새 본다고 매달 3일에 9900원"
        val masked = "왓챠를 요새 본다고 매달 [날짜1]에 [금액1]"
        // 예시만 맡는 통로에는 내 기록에서 맡기는 버튼이 없고, 내 기록만 맡는 통로에는 예시에서 맡기는 버튼이 없다.
        for ((reach, demo) in listOf(Reach.EXAMPLES to false, Reach.RECORDS to true)) {
            show(FakeRouter(reach = reach, takesRecords = true), demo)
            ask(said)
            rule.onNodeWithText("외부 AI로 읽기", substring = true).assertDoesNotExist()
        }
        for ((shown, demo) in listOf("금액과 날짜는 이 휴대폰에서 채웠어요." to true, "기록할 내용이 없다고 읽었어요" to true,
            "외부 AI의 답을 쓰지 않았어요" to true, "금액과 날짜는 이 휴대폰에서 채웠어요." to false)) {
            show(router, demo)
            ask(said)
            rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
            rule.onNodeWithText("잘못 읽었나요? 외부 AI로 읽기").performScrollTo().performClick()
            await("“$masked”")
            // 보낼 문장과 버튼이 스크롤 없이 보여야 한다.
            rule.onNodeWithText("이 문장 보내기").assertIsDisplayed()
            rule.onNodeWithText("“$masked”").assertIsDisplayed()
            send()
            await(shown)
        }
        assertEquals(List(4) { masked }, router.sent)
        // 가리지 못한 숫자가 있으면 버튼 대신 이유를 보여 준다.
        show(router, demo = true)
        ask("회원 12345번 그거 뭐더라")
        await("가리지 못한 숫자나 표현이 있어 외부 AI에 보낼 수 없어요.")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        assertEquals(4, router.sent.size)
    }

    @Test fun anUnderstoodAnswerCanBeReadAgainOnlyWhenThatCouldHelp() {
        val router = FakeRouter(netflix, reach = Reach.BOTH, takesRecords = true, ownKey = true)
        val link = "잘못 읽었나요? 외부 AI로 읽기"
        show(router)
        ask("넷플릭스 요금 얼마야?")
        rule.onNodeWithText(link).performScrollTo().performClick()
        await("이 문장 보내기")
        // 열어 본 사람이 보내지 않기로 하면 앞의 답으로 돌아간다.
        rule.onNodeWithText("보내지 않고 닫기").performScrollTo().performClick()
        rule.waitForIdle()
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        rule.onNodeWithText("구독료 예정", substring = true).assertExists()
        rule.onNodeWithText(link).assertExists()
        // 인사와 쓰는 방법, 해지한 개수는 바깥의 코드에 없어 맡겨도 나아지지 않는다.
        for (said in listOf("안녕", "고마워", "너는 누구야?", "내 정보 다른 사람이 볼 수 있어?", "구독 몇 개 해지했어?")) {
            ask(said)
            rule.onNodeWithText("외부 AI로 읽기", substring = true).assertDoesNotExist()
        }
        // 앱이 권한 질문은 앱이 만든 말이라 잘못 읽을 일이 없다.
        show(router)
        rule.onNodeWithText("이번 달 정기지출 얼마야?").performScrollTo().performClick()
        rule.waitUntil(6_000) { rule.onAllNodesWithContentDescription("답을 준비하고 있어요").fetchSemanticsNodes().isEmpty() }
        await("12월 정기지출")
        rule.onNodeWithText("외부 AI로 읽기", substring = true).assertDoesNotExist()
        // 못 알아들은 말의 카드는 답을 대신하므로 닫지 않는다.
        ask(unclear)
        await("이 문장 보내기")
        rule.onNodeWithText("보내지 않고 닫기").assertDoesNotExist()
        assertTrue(router.sent.isEmpty())
    }

    @Test fun aQuestionWithAnAmountStaysOnThePhoneAndSaysWhy() {
        val router = FakeRouter(netflix, reach = Reach.BOTH, takesRecords = true, ownKey = true)
        show(router)
        rule.onNodeWithText("내 기록 · 외부 AI는 보내기를 누를 때만").assertExists()
        ask("저번에 13500원 뜯긴 거 뭐려나")
        await("묻는 말에 금액이나 날짜, 직접 지은 이름이 있으면 외부 AI에 보내지 않아요.")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        rule.onNodeWithText("외부 AI로 읽기", substring = true).assertDoesNotExist()
        assertTrue(router.sent.isEmpty())
    }

    @Test fun aFailureKeepsTheAnswerAndTheUserDecidesWhetherToSendAgain() {
        val router = FakeRouter(RouteResult.Unavailable, RouteResult.Limit)
        show(router)
        ask(unclear)
        await("이 문장 보내기")
        send()
        await("지금은 확인하지 못했어요.")
        assertLabelTellsTheSentenceLeft()
        rule.onNodeWithText("어떤 걸 알려드릴까요?").assertExists()
        assertEquals(1, router.sent.size)
        send()
        await("오늘 보낼 수 있는 횟수를 모두 썼어요.")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        // 연결 코드가 예외를 던져도 화면은 그대로다.
        show(FakeRouter())
        ask(unclear)
        await("이 문장 보내기")
        send()
        await("지금은 확인하지 못했어요.")
    }

    @Test fun anUnsupportedOrUnknownCodeIsNotTurnedIntoAnotherAnswer() {
        for (route in listOf(RouteResult.Found("UNSUPPORTED", "none", "none"), RouteResult.Found("PAID", "other", "last_month"), RouteResult.Found("지우기", "none", "none"))) {
            show(FakeRouter(route))
            ask(unclear)
            await("이 문장 보내기")
            send()
            await("아직 답할 수 없는 질문이에요")
            rule.onNodeWithText("앱이 답하지 않는 주제로 해석했어요.", substring = true).assertExists()
            rule.onNodeWithText("원", substring = true).assertDoesNotExist()
        }
    }

    @Test fun aSecondTapOrClearingTheChatWhileWaitingDoesNothingMore() {
        val router = FakeRouter(netflix).apply { gate = CompletableDeferred() }
        show(router)
        ask(unclear)
        await("이 문장 보내기")
        send()
        await("보낸 문장의 뜻을 확인하고 있어요")
        rule.onNodeWithText("이 문장 보내기").assertDoesNotExist()
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        router.gate!!.complete(Unit)
        rule.waitForIdle()
        rule.onNodeWithText("11월 넷플릭스", substring = true).assertDoesNotExist()
        assertEquals(1, router.sent.size)
    }
}
