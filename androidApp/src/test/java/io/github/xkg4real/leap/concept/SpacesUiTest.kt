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
class SpacesUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before fun openDemoSpaces() {
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("선택한 상황 체험하기")
        tap("다시 시작")
        rule.tapTab("공간")
        rule.onNodeWithText("나의 공간").assertIsDisplayed()
    }

    private fun click(matcher: SemanticsMatcher) {
        val node = rule.onNode(matcher and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    private fun tap(text: String) = click(hasText(text))
    private fun back() = click(hasContentDescription("뒤로"))

    private fun awaitReply(title: String) {
        rule.waitUntil(6_000) { rule.onAllNodesWithText(title).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun openChat(space: String) {
        click(hasText("AI에게 묻기") and hasText("$space 공간에서만 답변"))
        rule.onNode(bottomTab("LEAP AI")).assertIsSelected()
        rule.onNodeWithText("$space 공간").assertIsDisplayed()
        rule.onNodeWithText("전체 재정").assertDoesNotExist()
    }

    private fun release(space: String) {
        click(hasContentDescription("$space 공간 해제하고 전체 재정 보기"))
        rule.onNodeWithText("$space 공간").assertDoesNotExist()
        rule.onNodeWithText("전체 재정").assertIsDisplayed()
        rule.onNodeWithText("추천 질문").assertExists()
    }

    @Test fun expenseChatReturnsFromTheLedgerWithItsScopeAndBackOpensTheOriginalSpace() {
        tap("정기지출")
        openChat("정기지출")
        rule.onNodeWithText("오늘 확인할 구독은?").assertDoesNotExist()
        tap("이번 달 정기지출 얼마야?")
        awaitReply("12월 정기지출 96,000원")
        tap("정기지출 보기")
        rule.onNodeWithText("지출 구성").assertExists()
        back()
        rule.onNodeWithText("정기지출 공간").assertIsDisplayed()
        release("정기지출")
        rule.onNodeWithText("오늘 확인할 구독은?").assertExists()
        back()
        rule.onNode(bottomTab("공간")).assertIsSelected()
        rule.onNodeWithText("이번 달 등록한 구독료와 고정비의 합계예요.").assertExists()
        back()
        rule.onNodeWithText("나의 공간").assertIsDisplayed()
    }

    @Test fun savingsChatShowsOnlyItsPlanUntilTheScopeIsExplicitlyReleased() {
        tap("예·적금")
        tap("예·적금 일정 추가")
        rule.onNode(hasText("적금") and isSelected()).assertExists()
        rule.onNodeWithTag("bankLabel").performTextInput("여행 적금")
        rule.onNodeWithTag("bankAmount").performTextInput("500000")
        rule.onNodeWithTag("bankDay").performTextInput("7")
        tap("일정 저장")
        rule.onNodeWithText("여행 적금").assertExists()
        openChat("예·적금")
        val expenses = "이번 달 정기지출 얼마야?"
        rule.onNodeWithText(expenses).assertDoesNotExist()
        tap("이번 달 적금 납입액은 얼마야?")
        awaitReply("12월 적금 납입 예정 500,000원")
        rule.onNodeWithTag("assistant-input").performTextInput(expenses)
        click(hasContentDescription("보내기"))
        awaitReply("선택한 범위에서 답하기 어려워요")
        rule.onNodeWithText("96,000원", substring = true).assertDoesNotExist()
        rule.onNodeWithText("정기지출 보기").assertDoesNotExist()

        release("예·적금")
        rule.onNodeWithText("12월 적금 납입 예정 500,000원").assertDoesNotExist()
        rule.onNodeWithText("선택한 범위에서 답하기 어려워요").assertDoesNotExist()
        tap(expenses)
        awaitReply("12월 정기지출 96,000원")
    }

    private fun assertCardOrder(vararg titles: String) {
        val builtIn = hasText("정기지출") or hasText("수입·이체") or hasText("예·적금") or hasText("자산")
        val cards = rule.onAllNodes(builtIn and hasClickAction())
        cards.assertCountEquals(titles.size)
        titles.forEachIndexed { index, title -> cards[index].assert(hasText(title)) }
    }

    @Test fun hiddenAndPinnedCardsRetainTheirOrderAcrossNavigationAndCanBeRestored() {
        assertCardOrder("정기지출", "수입·이체", "예·적금", "자산")
        tap("편집")
        val assets = hasText("자산") and isToggleable()
        rule.onNode(assets).assertIsOn()
        click(assets)
        rule.onNode(assets).assertIsOff()
        click(hasContentDescription("예·적금 위로"))
        click(hasContentDescription("예·적금 고정"))
        tap("완료")
        assertCardOrder("예·적금", "정기지출", "수입·이체")
        rule.onNodeWithText("자산").assertDoesNotExist()
        tap("예·적금")
        rule.onNodeWithText("예·적금 일정 추가").assertExists()
        back()
        rule.tapTab("오늘")
        rule.tapTab("공간")
        assertCardOrder("예·적금", "정기지출", "수입·이체")

        tap("편집")
        click(hasContentDescription("예·적금 고정 해제"))
        click(assets)
        rule.onNode(assets).assertIsOn()
        tap("완료")
        assertCardOrder("정기지출", "예·적금", "수입·이체", "자산")
        tap("자산")
        rule.onNodeWithText("첫 자산 적기").assertExists()
        rule.onNodeWithText("CMA 이체 일정 추가").assertExists()
    }
}
