package io.github.xkg4real.leap.concept

import android.content.ClipboardManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AssistantUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before fun openDemo() {
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("선택한 상황 체험하기")
        tap("다시 시작")
    }

    private fun tap(text: String) {
        val node = rule.onNode(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
        rule.waitForIdle()
    }

    private fun back() {
        rule.onNodeWithContentDescription("뒤로").performClick()
        rule.waitForIdle()
    }

    private fun openAssistant() {
        rule.tapTab("내 정보")
        tap("AI에게 묻기")
        rule.onNodeWithTag("assistant-input").assertIsDisplayed()
    }

    private fun ask(question: String) {
        rule.onNodeWithTag("assistant-input").performTextInput(question)
        rule.onNodeWithContentDescription("보내기").performClick()
    }

    private fun awaitReply(text: String, timeoutMillis: Long = 6_000) {
        rule.waitUntil(timeoutMillis) {
            rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test fun assistantTabReturnsToTodayEvenWhenOpenedFromAnotherTab() {
        rule.tapTab("내 정보")
        rule.tapTab("LEAP AI")
        rule.onNodeWithTag("assistant-input").assertIsDisplayed()
        rule.onNode(bottomTab("LEAP AI")).assertIsSelected()
        back()
        rule.onNode(bottomTab("오늘")).assertIsSelected()
    }

    @Test fun suggestionsCanBeCollapsedAndASentQuestionCanBeEditedAndResubmitted() {
        val question = "이번 달 정기지출 얼마야?"
        openAssistant()
        tap("접기")
        rule.onNodeWithText(question).assertDoesNotExist()
        tap("펼치기")
        tap(question)
        awaitReply("12월 정기지출 96,000원")
        rule.onNodeWithContentDescription("질문 수정하기").performClick()
        rule.onNodeWithTag("assistant-input").assertTextEquals(question).performTextReplacement("오늘 확인할 구독은?")
        rule.onNodeWithContentDescription("보내기").performClick()
        awaitReply("명세서를 확인할 구독 2건")
        rule.onNodeWithText("12월 정기지출 96,000원").assertExists()
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        rule.onNodeWithText("12월 정기지출 96,000원").assertDoesNotExist()
        rule.onNodeWithText("추천 질문").assertExists()
    }

    @Test fun monthlyAnswerOpensTheLedgerAndReflectsNewlyTrackedSubscriptions() {
        val question = "이번 달 정기지출 얼마야?"
        openAssistant()
        tap(question)
        awaitReply("12월 정기지출 96,000원")
        tap("정기지출 보기")
        rule.onNodeWithText("지출 구성").assertExists()
        rule.onNodeWithContentDescription("96,000원").assertIsDisplayed()
        back()
        rule.onNodeWithTag("assistant-input").assertIsDisplayed()
        // 다른 화면에 다녀와도 하던 대화가 남아 있다.
        rule.onNodeWithText("12월 정기지출 96,000원").assertExists()
        back()
        rule.onNode(bottomTab("내 정보")).assertIsSelected()

        rule.tapTab("오늘")
        tap("Spotify Premium")
        tap("추적하기")
        openAssistant()
        awaitReply("이 답 뒤에 기록이 바뀌었어요.")
        ask(question)
        awaitReply("12월 정기지출 106,900원")
    }

    @Test fun todaysReviewLinkSelectsPendingRecordsEvenWhenSubscriptionsAreActive() {
        openAssistant()
        tap("오늘 확인할 구독은?")
        awaitReply("명세서를 확인할 구독 2건")
        tap("내 기록 보기")
        rule.onNodeWithText("해지 진행").assertIsSelected()
        rule.onNodeWithText("ChatGPT").assertIsDisplayed()
        rule.onNodeWithText("넷플릭스").assertIsDisplayed()
    }

    @Test fun aGoalQuestionWithoutASelectedGoalOpensTheGoalTab() {
        openAssistant()
        ask("목표 금액을 달성하려면 매월 얼마를 저축해야 해?")
        awaitReply("아직 정한 목표가 없어요")
        tap("목표 보기")
        rule.onNode(bottomTab("목표")).assertIsSelected()
    }

    @Test fun oversizedQuestionsAreNotSilentlyTruncatedOrSent() {
        openAssistant()
        rule.onNodeWithTag("assistant-input").performTextInput("가".repeat(201))
        rule.onNodeWithContentDescription("보내기").assertIsNotEnabled()
        rule.onNodeWithText("질문은 200자까지 입력할 수 있어요.").assertIsDisplayed()
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        rule.onNodeWithText("질문은 200자까지 입력할 수 있어요.").assertDoesNotExist()
    }

    @Test fun offlineDraftPreservesFactsCopiesTheDisplayedVersionAndReverts() {
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("재결제 발생")
        tap("선택한 상황 체험하기")
        tap("다시 시작")
        openAssistant()
        ask("재결제 문의 문구 써줘")
        awaitReply("ChatGPT 문의 초안")
        val facts = "안녕하세요. 2026년 12월 15일에 ChatGPT 구독 해지를 신청했습니다. " +
            "다음 결제 예정일은 2026년 12월 20일입니다. 명세서에 추가 결제 내역이 보입니다. "
        val original = facts + "해지 처리 상태와 이번 결제의 이용 기간을 확인해 주세요. " +
            "취소나 환불이 가능하다면 절차도 안내 부탁드립니다."
        rule.onNodeWithText(original).assertExists()
        tap("문장 다듬기")
        val polished = facts + "구독 해지 처리 상태와 이번 결제에 해당하는 이용 기간을 확인해 주시겠어요? " +
            "취소 또는 환불이 가능한 경우 절차도 안내해 주시면 감사하겠습니다."
        rule.onNodeWithText(polished).assertExists()
        tap("초안 복사")
        rule.runOnIdle {
            val clip = requireNotNull(rule.activity.getSystemService(ClipboardManager::class.java)?.primaryClip)
            assertEquals(polished, clip.getItemAt(0).text.toString())
            assertTrue(clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true)
        }
        tap("원문 보기")
        rule.onNodeWithText(original).assertExists()
        rule.onNodeWithText(polished).assertDoesNotExist()
    }
}
