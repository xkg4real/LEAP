package io.github.xkg4real.leap.concept

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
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
        rule.waitUntil(6_000) { rule.onAllNodesWithText("기타").fetchSemanticsNodes().isNotEmpty() }
        tap("기타")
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
        tap("기타")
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
        rule.onNodeWithText("12월 정기지출 96,000원").assertDoesNotExist()
        back()
        rule.onNodeWithText("기타").assertIsSelected()

        tap("전체")
        tap("Spotify Premium")
        tap("추적하기")
        openAssistant()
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

    @Test fun oversizedQuestionsAreNotSilentlyTruncatedOrSent() {
        openAssistant()
        rule.onNodeWithTag("assistant-input").performTextInput("가".repeat(201))
        rule.onNodeWithContentDescription("보내기").assertIsNotEnabled()
        rule.onNodeWithText("질문은 200자까지 입력할 수 있어요.").assertIsDisplayed()
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        rule.onNodeWithText("질문은 200자까지 입력할 수 있어요.").assertDoesNotExist()
    }

    @Test fun rechargedDraftKeepsTheServiceAndBothDatesWhenDeviceAiIsUnavailable() {
        tap("기타")
        tap("체험 시나리오")
        tap("재결제 발생")
        tap("선택한 상황 체험하기")
        tap("다시 시작")
        openAssistant()
        ask("재결제 문의 문구 써줘")
        awaitReply("ChatGPT 문의 초안")
        val draft = rule.onNode(
            hasText("2026년 12월 15일에 ChatGPT 구독 해지를 신청했습니다", substring = true) and
                hasText("다음 결제 예정일은 2026년 12월 20일", substring = true)
        )
        draft.assertExists()
        // Robolectric has no device model. The original draft must remain usable.
        tap("문장 다듬기")
        awaitReply("기본 초안", timeoutMillis = 12_000)
        draft.assertExists()
        rule.onNodeWithText("초안 복사").assertIsEnabled()
    }
}
