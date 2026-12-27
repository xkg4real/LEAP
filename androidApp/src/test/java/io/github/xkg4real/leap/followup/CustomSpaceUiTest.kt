package io.github.xkg4real.leap.followup

import android.app.Application
import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.ConceptModel
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.answer
import io.github.xkg4real.leap.concept.tapTab
import org.junit.Assert.*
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
class CustomSpaceUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val original = Ledger(
        records = emptyList(), expenses = listOf(Expense("mobile", "통신비", 24_000, 5, fixed = true)),
        bankPlans = listOf(
            BankPlan("monthly", BankKind.SALARY, "월급", 3_000_000, 22),
            BankPlan("save", BankKind.SAVINGS, "여행 적금", 500_000, 7),
        ),
    )

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(context, original)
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

    private fun await(text: String) {
        rule.waitUntil(6_000) { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun tap(text: String) {
        await(text)
        val node = rule.onNode(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    @Test fun assistantRequiresAChosenDestinationAndExplicitSameDayReplacement() {
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("가족 여행 자금 계획")
        tap("선택한 상황 체험하기")
        tap("다시 시작")
        tap("계획 보기")
        tap("공간에 계산 저장")
        // 어디에 담을지 정하기 전에는 저장할 수 없다.
        rule.onNodeWithText("이 공간에 계획 저장").assertDoesNotExist()
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.answer("spaceTitle", "여행 준비")
        fun state() = rule.runOnIdle { ViewModelProvider(rule.activity)[ConceptModel::class.java].state }
        assertTrue(state().spaces.isEmpty())
        tap("이 공간에 계획 저장")
        await("현재 등록액과 같아요")
        val saved = state()
        val space = saved.spaces.single()
        assertEquals("여행 준비", space.title)
        assertTrue(space.goalIds.isEmpty())
        assertEquals(2_104_000L, space.snapshots.single().unallocated)
        tap("이번 달 전체 자금 계획 검토")
        await("같은 날짜에 저장한 계산을 교체해요.")
        tap("오늘 계산 교체")
        await("현재 등록액과 같아요")
        assertEquals(saved.spaces, state().spaces)
        assertEquals(original, FollowUpStore.read(context))
    }

    @Test fun independentSpaceAndOptedInSnapshotSurviveRestartWithoutChangingSources() {
        rule.tapTab("공간")
        tap("새로운 공간 만들기")
        rule.onNodeWithTag("spaceTitle").performTextReplacement("인증번호 123456")
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.answer("spaceTitle", "여행 경비")
        tap("여행 적금")
        tap("다음")
        tap("공간 만들기")
        await("공간 편집")
        fun space() = FollowUpStore.read(context).spaces.single()
        assertTrue(space().goalIds.isEmpty())
        assertEquals(setOf("save"), space().planIds)
        tap("이번 달 전체 자금 계획 검토")
        await("이 공간에 계획 저장")
        assertTrue(space().snapshots.isEmpty())
        tap("이 공간에 계획 저장")
        await("현재 등록액과 같아요")
        assertEquals(2_476_000L, space().snapshots.single().unallocated)

        rule.activityRule.scenario.close()
        ActivityScenario.launch(MainActivity::class.java).use {
            rule.tapTab("공간")
            tap("여행 경비")
            tap("보기")
            await("2,476,000원")
            tap("저장한 계산 삭제")
            tap("삭제")
            await("저장한 계산을 삭제했어요.")
            assertTrue(space().snapshots.isEmpty())
            tap("공간 삭제")
            tap("삭제")
            await("공간을 삭제했어요.")
            assertEquals(original, FollowUpStore.read(context))
        }
    }
}
