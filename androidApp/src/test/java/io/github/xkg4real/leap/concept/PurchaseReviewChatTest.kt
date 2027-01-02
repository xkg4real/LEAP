package io.github.xkg4real.leap.concept

import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Reply
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = DailyApp::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PurchaseReviewChatTest {
    private val app = ApplicationProvider.getApplicationContext<DailyApp>()
    private val ledger = Ledger(emptyList(),
        listOf(Expense("private", "비공개상점", 80_000, 7, fixed = true, service = CUSTOM_SERVICE)),
        bankPlans = listOf(BankPlan("pay", BankKind.SALARY, "비공개월급", 2_700_000, 1)))
    private data class Sent(val text: String, val before: List<Said>, val book: AgentBook)
    private val sent = CopyOnWriteArrayList<Sent>()
    private var fail = false
    private val helper = object : Secretary {
        override val provider = "시험용 비서"
        override val share = Share(shops = true, notices = true)
        override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch): AgentOutcome {
            sent.add(Sent(question, before, book))
            if (fail) return AgentOutcome.Failed("시험 중 연결 실패", again = true)
            return AgentOutcome.Answered(Reply("검토를 마쳤어요", "실제 입금일을 확인해 주세요."), emptyList())
        }
        override suspend fun review(book: AgentBook, watch: AgentWatch) = error("먼저 살펴보기 비활성화")
    }

    @get:Rule(order = 0) val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(app, ledger)
        }
        override fun after() {
            try {
                app.secretary = null
                AtomicFile(File(app.noBackupFilesDir, "follow-ups.v1")).delete()
            } finally { TestKeys.unregister() }
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private fun enter(tag: String, text: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(tag).performTextReplacement(text)
        rule.waitForIdle()
    }

    private fun open() {
        rule.tapTab("목표")
        rule.press("구매 시점 비교")
        enter("purchaseCash", "3456789")
        enter("purchaseLiving", "800000")
        enter("purchasePrice", "900000")
        rule.onNodeWithText("오늘 최대", substring = true).assertExists()
    }

    @Test fun explicitSendSharesOnlyTheQuestionAndLaterConversationOmitsIt() {
        rule.runOnIdle { app.secretary = helper }
        open()
        rule.press("비서와 검토하기")
        rule.onNodeWithText("구매 검토 질문 초안").assertExists()
        rule.onNodeWithText("일시불 900,000원", substring = true).assertExists()
        assertTrue(sent.isEmpty())
        rule.press("검토 질문 보내기")
        rule.waitUntil(10_000) { rule.waitForIdle(); sent.isNotEmpty() }
        val call = sent.single()
        assertTrue(call.text.contains("900,000원") && call.text.contains("첫 구매 후보일"))
        assertFalse("비공개" in call.text || "3,456,789" in call.text || "2,700,000" in call.text)
        assertTrue(call.before.isEmpty())
        assertEquals(Ledger(emptyList(), emptyList()), call.book.ledger)
        assertEquals(Share(notices = false), call.book.share)
        assertTrue(call.book.payments.isEmpty() && call.book.signals.isEmpty() && call.book.rows.isEmpty())
        rule.waitUntil(10_000) { rule.onAllNodesWithText("검토를 마쳤어요").fetchSemanticsNodes().isNotEmpty() }
        enter("assistant-input", "구독을 좀 정리하고 싶어")
        rule.press(hasContentDescription("보내기"))
        rule.waitUntil(10_000) { rule.waitForIdle(); sent.size == 2 }
        assertTrue(sent.last().before.isEmpty())
        assertEquals(ledger, FollowUpStore.read(app))
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }

    @Test fun consentMustStillBeActiveWhenSendingAndReconnectingDoesNotResurrectTheDraft() {
        open()
        rule.onNodeWithText("비서와 검토하기").assertDoesNotExist()
        rule.runOnIdle { app.secretary = helper }
        rule.press("비서와 검토하기")
        rule.onNodeWithText("검토 질문 보내기").assertExists()
        rule.runOnIdle { app.secretary = null }
        rule.waitForIdle()
        rule.onNodeWithText("검토 질문 보내기").assertDoesNotExist()
        rule.runOnIdle { app.secretary = helper }
        rule.waitForIdle()
        rule.onNodeWithText("구매 검토 질문 초안").assertDoesNotExist()
        assertTrue(sent.isEmpty())
        assertEquals(ledger, FollowUpStore.read(app))
    }

    @Test fun refusalStopsBeforeDraftConsentAndIsNotSharedOnTheNextQuestion() {
        rule.runOnIdle { app.secretary = helper }
        rule.tapTab("LEAP AI")
        enter("assistant-input", "가전 구매 20만 원으로 6개월 예측 초안을 만들지 마")
        rule.press(hasContentDescription("보내기"))
        rule.onNodeWithText("초안을 만들지 않았어요").assertExists()
        rule.onNodeWithText("조건 정리하기").assertDoesNotExist()
        assertTrue(sent.isEmpty())
        enter("assistant-input", "구독을 좀 정리하고 싶어")
        rule.press(hasContentDescription("보내기"))
        rule.waitUntil(10_000) { rule.waitForIdle(); sent.isNotEmpty() }
        assertTrue(sent.single().before.isEmpty())
        assertEquals(ledger, FollowUpStore.read(app))
    }

    @Test fun aMultiScreenDraftRequiresConsentAndWithholdsTheHistoryEvenOnFailure() {
        val message = "매달 버는 돈 300만원과 쓰는 돈 85만원으로 6개월 예측 입력 화면을 준비해 줘"
        rule.runOnIdle { app.secretary = helper }
        rule.tapTab("LEAP AI")
        enter("assistant-input", message)
        rule.press(hasContentDescription("보내기"))
        rule.press("다시 쓰기")
        assertTrue(sent.isEmpty())
        rule.onNodeWithTag("assistant-input").assertTextContains(message)
        rule.press(hasContentDescription("보내기"))
        rule.press("조건 정리하기")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("입력 조건을 확인하지 못했어요").fetchSemanticsNodes().isNotEmpty() }
        val request = sent.single()
        assertEquals(message, request.text)
        assertEquals(Ledger(emptyList(), emptyList()), request.book.ledger)
        assertEquals(Share(notices = false), request.book.share)
        assertTrue(request.before.isEmpty() && request.book.payments.isEmpty() && request.book.kept.isEmpty())
        rule.onNodeWithText("검토를 마쳤어요").assertDoesNotExist()
        rule.onNodeWithText("예측 조건 검토").assertDoesNotExist()
        enter("assistant-input", "구독을 좀 정리하고 싶어")
        rule.press(hasContentDescription("보내기"))
        rule.waitUntil(10_000) { rule.waitForIdle(); sent.size == 2 }
        assertTrue(sent.last().before.isEmpty())
        assertEquals(ledger, FollowUpStore.read(app))
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }

    @Test fun failedReviewCannotRetryViaNormalChatWithTheFullBook() {
        fail = true
        rule.runOnIdle { app.secretary = helper }
        open()
        rule.press("비서와 검토하기")
        rule.press("검토 질문 보내기")
        rule.waitUntil(10_000) {
            rule.waitForIdle()
            rule.onAllNodesWithText("구매 검토를 마치지 못했어요").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("다시 시도").assertDoesNotExist()
        rule.onNodeWithText("비서에게 맡기기").assertDoesNotExist()
        assertEquals(Ledger(emptyList(), emptyList()), sent.single().book.ledger)
        assertTrue(sent.single().before.isEmpty())
    }
}
