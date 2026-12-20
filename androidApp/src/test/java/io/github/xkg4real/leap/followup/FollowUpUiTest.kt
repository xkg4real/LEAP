package io.github.xkg4real.leap.followup

import android.app.Application
import android.app.DatePickerDialog
import android.content.DialogInterface
import android.util.AtomicFile
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.github.xkg4real.leap.MainActivity
import org.junit.Test
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.robolectric.RuntimeEnvironment
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FollowUpUiTest {
    // The Compose rule launches the activity before @Before. Install the test provider first,
    // and scope the encrypted file to the same lifetime as its key in the Robolectric sandbox.
    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        private fun clearTestFile() {
            val context = RuntimeEnvironment.getApplication()
            AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1")).delete()
        }

        override fun before() {
            clearTestFile()
            TestKeys.register()
        }

        override fun after() {
            try { clearTestFile() } finally { TestKeys.unregister() }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun tap(label: String) {
        val node = rule.onNodeWithText(label)
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
        rule.waitForIdle()
    }

    private fun selectDate(date: LocalDate) {
        rule.runOnIdle {
            val dialog = ShadowDialog.getLatestDialog() as DatePickerDialog
            dialog.updateDate(date.year, date.monthValue - 1, date.dayOfMonth)
            dialog.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
        }
        rule.waitForIdle()
    }

    private fun await(label: String) {
        rule.waitUntil(6_000) { rule.onAllNodesWithText(label, substring = true).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun ask(question: String) {
        rule.onNodeWithTag("assistant-input").performTextInput(question)
        rule.onNodeWithContentDescription("보내기").performClick()
    }

    @Test
    @Config(application = Application::class)
    fun assistantOpensCancellationGuideWithoutCreatingARecord() {
        tap("AI에게 묻기")
        await("오늘 확인할 구독은?")
        ask("넷플릭스 해지 방법 알려줘")
        await("해지 방법 보기")
        rule.onNodeWithContentDescription("대화 지우기").performClick()
        rule.onNodeWithText("해지 방법 보기").assertDoesNotExist()
        ask("넷플릭스 해지 방법 알려줘")
        await("해지 방법 보기")
        tap("해지 방법 보기")
        rule.onNodeWithText("넷플릭스").assertExists()
        rule.onNodeWithText("처음 구독을 결제한 곳을 선택하세요.").assertExists()
        rule.onNodeWithContentDescription("뒤로").performClick()
        tap("내 기록")
        await("아직 해지 기록이 없어요")
    }

    @Test fun assistantUsesSavedRecordAndReturnsToOriginatingTab() {
        tap("ChatGPT")
        tap("Google Play")
        tap("해지 신청 기록하기")
        tap("다음 결제 예정일")
        selectDate(LocalDate.now())
        tap("기록 저장")
        await("기록 상세")
        rule.onNodeWithContentDescription("뒤로").performClick()
        tap("AI에게 묻기")
        await("오늘 확인할 구독은?")
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("명세서 확인 필요").assertExists()
        tap("AI에게 묻기")
        tap("오늘 확인할 구독은?")
        await("기록 확인하기")
        tap("기록 확인하기")
        rule.onNodeWithText("기록 상세").assertExists()
        rule.onNodeWithText("ChatGPT").assertExists()
        rule.onNodeWithText("명세서 확인 필요").assertExists()
    }

    @Test fun manualCancellationReviewAndDeletion() {
        tap("ChatGPT")
        tap("잘 모르겠어요")
        rule.onNodeWithText("해지 신청 기록하기").assertDoesNotExist()
        tap("Google Play")
        tap("해지 신청 기록하기")
        rule.onNodeWithText("기록 저장").assertIsNotEnabled()
        tap("해지 신청일")
        selectDate(LocalDate.now().plusDays(1))
        rule.onNodeWithText("신청일은 오늘까지 선택할 수 있어요.").assertExists()
        tap("해지 신청일")
        selectDate(LocalDate.now().minusDays(5))
        tap("다음 결제 예정일")
        selectDate(LocalDate.now().minusDays(2))
        tap("기록 저장")
        await("기록 상세")
        tap("결제 내역이 있어요")
        await("문의 초안")
        rule.onNodeWithContentDescription("뒤로").performClick()
        tap("ChatGPT")
        tap("문의가 해결됐어요")
        await("문의 해결")
        tap("확인 전으로 되돌리기")
        await("명세서 확인 필요")
        tap("결제 내역이 없어요")
        await("결제 내역 없음")
        tap("추가 결제가 있었어요")
        await("문의 초안")
        tap("확인 전으로 되돌리기")
        await("명세서 확인 필요")
        tap("날짜 및 알림 수정")
        tap("다음 결제 예정일")
        selectDate(LocalDate.now().plusDays(7))
        tap("수정 저장")
        await("확인 예정")
        rule.onNodeWithText("결제 내역이 없어요").assertDoesNotExist()
        tap("기록 삭제")
        tap("취소")
        rule.onNodeWithText("확인 예정").assertExists()
        tap("기록 삭제")
        tap("삭제")
        await("아직 해지 기록이 없어요")
        tap("서비스 선택")
    }

    @Test
    @Config(qualifiers = "ko-rKR-w320dp-h640dp-xhdpi")
    fun debugApplicationOffersCollection() {
        rule.onNodeWithText("AI에게 묻기").assertIsDisplayed()
        rule.onNodeWithText("수집 시험").assertIsDisplayed()
        tap("수집 시험")
        rule.onNodeWithText("LEAP 수집 시험").assertExists()
    }

    // 체험판처럼 기본 Application을 쓰면 수집 화면을 제공하지 않는다.
    @Test
    @Config(application = Application::class)
    fun standardApplicationHasNoCollection() {
        rule.onNodeWithText("ChatGPT").assertExists()
        rule.onNodeWithText("수집 시험").assertDoesNotExist()
    }
}
