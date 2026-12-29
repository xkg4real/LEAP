package io.github.xkg4real.leap.concept

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.BankKind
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
class SpacesUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before fun openDemoSpaces() {
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("새로 찾은 구독")
        tap("선택한 상황 체험하기")
        tap("둘러보기")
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

    private fun ask(question: String) {
        rule.onNodeWithTag("assistant-input").performTextReplacement(question)
        click(hasContentDescription("보내기"))
    }

    @Test fun everySpaceOpensTheSameChatAndBackReturnsToThatSpace() {
        tap("정기지출")
        tap("AI에게 묻기")
        rule.onNode(bottomTab("LEAP AI")).assertIsSelected()
        rule.onNodeWithText("공간에서만", substring = true).assertDoesNotExist()
        tap("이번 달 정기지출 얼마야?")
        awaitReply("12월 정기지출 96,000원")
        tap("정기지출 보기")
        rule.onNodeWithText("지출 구성").assertExists()
        back()
        rule.onNodeWithText("12월 정기지출 96,000원").assertExists()
        back()
        rule.onNode(bottomTab("공간")).assertIsSelected()
        rule.onNodeWithText("이번 달 등록한 구독료와 고정비의 합계예요.").assertExists()
        back()
        // 다른 공간에서 열어도 하던 대화가 이어지고, 지출도 저축도 한곳에서 묻는다.
        tap("예·적금")
        tap("AI에게 묻기")
        rule.onNodeWithText("12월 정기지출 96,000원").assertExists()
        ask("구독료는 얼마야?")
        awaitReply("12월 구독료 27,000원")
    }

    @Test fun aSpokenPlanIsSavedOnlyAfterItsCardIsConfirmedAndCanBeUndone() {
        tap("예·적금")
        tap("AI에게 묻기")
        ask("여행 적금 50만원 매달 7일")
        awaitReply("기록하기")
        assertTrue(state().bankPlans.none { it.label == "여행 적금" })
        tap("기록하기")
        awaitReply("되돌리기")
        val plan = state().bankPlans.single { it.label == "여행 적금" }
        assertEquals(Triple(BankKind.SAVINGS, 500_000L, 7), Triple(plan.kind, plan.amount, plan.day))
        ask("이번 달 적금 납입액은 얼마야?")
        awaitReply("12월 적금 납입 예정 500,000원")
        rule.onNodeWithTag("assistant-input").performTextReplacement("")
        tap("되돌리기")
        rule.waitUntil(6_000) { state().bankPlans.none { it.label == "여행 적금" } }
        awaitReply("여행 적금 기록을 뺐어요.")
        rule.onNodeWithText("되돌리기").assertDoesNotExist()
    }

    private fun state() = rule.runOnIdle { ViewModelProvider(rule.activity)[ConceptModel::class.java].state }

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
