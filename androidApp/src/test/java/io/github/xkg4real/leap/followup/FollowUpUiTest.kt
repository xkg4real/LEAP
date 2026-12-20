package io.github.xkg4real.leap.followup

import android.app.Application
import android.app.DatePickerDialog
import android.content.DialogInterface
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import io.github.xkg4real.leap.MainActivity
import org.junit.Test
import org.junit.Rule
import org.junit.Before
import org.junit.After
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FollowUpUiTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Before fun register() = TestKeys.register()
    @After fun unregister() = TestKeys.unregister()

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

    @Test fun debugApplicationOffersCollection() {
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
