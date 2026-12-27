package io.github.xkg4real.leap.followup

import android.app.Application
import android.util.AtomicFile
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.concept.answer
import io.github.xkg4real.leap.concept.fix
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
class TaskUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun ledger() = FollowUpStore.read(context)

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() = TestKeys.register()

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
        rule.waitUntil(8_000) { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun tap(label: String) {
        val matcher = hasText(label) and hasClickAction()
        await(matcher)
        val node = rule.onNode(matcher)
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    @Test fun manualReviewNeedsConfirmationAndOnlyChangesTaskHistory() {
        rule.tapTab("목표")
        tap("점검 일정")
        tap("점검 추가")
        rule.onNodeWithTag("taskTitle").performTextReplacement("비밀번호 1234")
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.answer("taskTitle", "월말 정산")
        tap("다음")
        tap("한 번만")
        tap("건너뛰기")
        tap("점검 저장")
        await(hasText("검토 완료") and hasClickAction())
        val initial = ledger()
        val task = initial.tasks.single()
        assertFalse(task.remind || task.monthly || task.done)
        tap("수정")
        rule.fix("이름", "taskTitle", "월말 지출 확인")
        tap("수정 저장")
        await(hasText("검토 완료") and hasClickAction())
        val edited = ledger()
        assertEquals(task.copy(title = "월말 지출 확인"), edited.tasks.single())

        tap("검토 완료")
        tap("나중에")
        assertEquals(edited, ledger())
        tap("검토 완료")
        tap("검토 기록")
        await(hasText("지난 점검"))
        assertEquals(edited.copy(tasks = listOf(edited.tasks.single().complete(task.dueDay))), ledger())
        tap("월말 지출 확인")
        tap("점검 기록 삭제")
        tap("기록 삭제")
        await(hasText("예정된 점검이 없어요"))
        assertEquals(initial.copy(tasks = emptyList()), ledger())
    }
}
