package io.github.xkg4real.leap.followup

import android.app.Application
import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ActivityScenario
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.answer
import io.github.xkg4real.leap.concept.save
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.date.YearMonth
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class GoalUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun ledger() = FollowUpStore.read(context)
    private val plan = BankPlan("saving", BankKind.SAVINGS, "휴가 적금", 500_000, 31)

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(context, Ledger(emptyList(), emptyList(), listOf(plan)))
        }

        override fun after() {
            try {
                AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1")).delete()
            } finally {
                TestKeys.unregister()
            }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun await(matcher: SemanticsMatcher) {
        rule.waitUntil(6_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun tap(text: String) = tap(hasText(text))

    private fun tap(target: SemanticsMatcher) {
        val matcher = target and hasClickAction()
        await(matcher)
        val node = rule.onNode(matcher)
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    @Test fun demoCapsCannotSeeOrOverwritePrivateGoals() {
        fun addCap(title: String) {
            tap("목표 만들기")
            tap("정기지출 상한")
            rule.answer("goalAmount", "100000")
            rule.answer("goalTitle", title)
            rule.save("목표 저장")
            await(hasText(title))
        }
        rule.tapTab("목표")
        addCap("개인 지출 관리")
        val before = ledger()
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("자동 탐지 후보")
        tap("선택한 상황 체험하기")
        tap("둘러보기")
        await(hasText("새로 발견한 정기결제"))
        rule.tapTab("목표")
        rule.onNodeWithText("개인 지출 관리").assertDoesNotExist()
        rule.onNodeWithText(plan.label).assertDoesNotExist()
        addCap("예시 상한")
        rule.onNodeWithText("96,000원 / 100,000원", substring = true).assertExists()
        assertEquals(before, ledger())
        rule.tapTab("내 정보")
        tap("내 기록으로 돌아가기")
        rule.tapTab("목표")
        await(hasText("개인 지출 관리"))
        rule.onNodeWithText("예시 상한").assertDoesNotExist()
        assertEquals(before, ledger())
    }

    @Test fun checkedGoalSurvivesRestartAndUndoAndLimitsAssistantToItsOwnProgress() {
        rule.tapTab("목표")
        tap("목표 만들기")
        tap("통합 저축")
        rule.answer("goalAmount", "1000000")
        tap("다음")
        tap(plan.label)
        tap("다음")
        rule.onNodeWithTag("goalTitle").performTextReplacement("계좌번호 123456")
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.answer("goalTitle", "가족 여행")
        rule.save("목표 저장")
        await(hasText("가족 여행"))
        assertTrue(ledger().goals.single().history.isEmpty())
        tap(plan.label)
        tap("이번 달 확인 완료")
        tap("수정 저장")
        await(hasText("50% 달성", substring = true))
        val checked = ledger()
        assertEquals(mapOf(YearMonth.parse("${java.time.YearMonth.now()}") to plan.amount), checked.goals.single().history)

        rule.activityRule.scenario.close()
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.tapTab("공간")
            tap("가족 여행")
            await(hasText("내역 닫기"))
            tap(hasContentDescription("가족 여행 목표 수정"))
            tap("목표 삭제")
            tap("삭제")
            await(hasText("목표를 삭제했어요."))
            assertTrue(ledger().goals.isEmpty())
            tap("되돌리기")
            await(hasText("가족 여행"))
            assertEquals(checked, ledger())
            tap("AI에게 묻기")
            tap("목표 진행 상황 보여줘")
            await(hasText("모은 돈 500,000원 · 목표 1,000,000원", substring = true))
            rule.onNodeWithText(plan.label, substring = true).assertDoesNotExist()
            tap("다음 점검 예약해 줘")
            tap("점검 일정 열기")
            await(hasText("연결한 목표 · 가족 여행"))
            assertEquals(checked, ledger())
        }
    }
}
