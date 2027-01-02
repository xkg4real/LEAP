package io.github.xkg4real.leap.concept

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PlanningUiTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun tap(label: String) {
        val target = hasText(label) and hasClickAction()
        rule.waitUntil(10_000) { rule.onAllNodes(target).fetchSemanticsNodes().isNotEmpty() }
        val node = rule.onNode(target)
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    @Test fun tripFromTodayToReviewAndSavedSpaceDoesNotCountContributionsTwice() {
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("가족 여행 자금 계획")
        tap("선택한 상황 체험하기")
        tap("둘러보기")
        tap("제안 관리")
        rule.onNodeWithContentDescription("이번 달 자금 계획 오늘은 숨기기").performScrollTo().performClick()
        rule.onNodeWithText("계획 보기").assertDoesNotExist()
        tap("오늘 숨긴 제안 다시 보기")
        tap("닫기")
        tap("계획 보기")
        tap("계산 근거 보기")
        rule.onNodeWithText("2,104,000원").assertExists()
        rule.onNodeWithText("− 96,000원").assertExists()
        tap("가족 여행 목표 검토")
        rule.onNodeWithText("64% 달성", substring = true).assertExists()
        rule.onNodeWithText("이번 달 등록한 일정으로 월 목표액을 채울 수 있어요.").assertExists()
        rule.onNodeWithText("추가 저축 추정액", substring = true).assertDoesNotExist()
        tap("다음 점검 예약")
        rule.onNodeWithText("자금 계획도 공간에 보관").assertIsOff()
        tap("매월 반복")
        tap("자금 계획도 공간에 보관")
        tap("점검 저장")
        rule.runOnIdle {
            val s = ViewModelProvider(rule.activity)[ConceptModel::class.java].state
            assertTrue(s.demo)
            val task = s.tasks.single()
            assertEquals(LocalDate.of(2027, 1, 5).toEpochDay(), task.dueDay)
            assertTrue(task.monthly && !task.remind && !task.done)
            assertEquals(s.goals.single().id, task.goalId)
            assertEquals(800_000L, s.goalProgress(s.goals.single()).value)
            assertEquals(s.planSnapshot(), s.spaces.single().snapshots.single())
        }
        rule.onNodeWithContentDescription("뒤로").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("follow-ups").assertIsDisplayed()
        // 목록에 다녀와도 대화는 그대로 이어진다.
        rule.onNodeWithText("2,104,000원").assertExists()
        tap("어떻게 계산했어?")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("2,104,000원").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        rule.onNodeWithTag("follow-ups").assertDoesNotExist()
        rule.tapTab("공간")
        tap("가족 여행")
        rule.onNodeWithText("목표 점검").assertExists()
        rule.onNodeWithText("저장한 계획").assertExists()
    }
}
