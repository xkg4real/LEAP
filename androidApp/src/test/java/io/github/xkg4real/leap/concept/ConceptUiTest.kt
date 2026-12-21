package io.github.xkg4real.leap.concept

import android.app.DatePickerDialog
import android.content.DialogInterface
import android.content.res.Configuration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import org.junit.Assert.assertEquals
import io.github.xkg4real.leap.MainActivity
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog

// A tab can share its name with a page title, shortcut or date in the schedule.
internal fun bottomTab(label: String) = hasText(label) and hasClickAction() and
    SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Tab)

internal fun ComposeTestRule.tapTab(label: String) {
    val target = bottomTab(label)
    waitUntil(6_000) { onAllNodes(target).fetchSemanticsNodes().isNotEmpty() }
    onNode(target).assertIsDisplayed().assertIsEnabled().performClick()
    waitForIdle()
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ConceptUiTest {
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

    @Test fun twoTapsOpenInquiryAndResolutionIsReversible() {
        tap("ChatGPT")
        tap("결제 내역이 있어요")
        rule.onNodeWithText("문의 초안").assertExists()
        tap("문구 복사하기")
        tap("문의가 해결됐어요")
        rule.onNodeWithText("문의 해결").assertExists()
        tap("확인 전으로 되돌리기")
        tap("결제 내역이 없어요")
        rule.onNodeWithText("확인 시점까지 청구 없음").assertExists()
        back()
        rule.onNodeWithText("1개 있어요", substring = true).assertExists()
        rule.tapTab("공간")
        tap("구독")
        tap("확인 완료")
        rule.onNodeWithText("ChatGPT").assertExists()
    }

    @Test fun candidateApprovalReconcilesBothTotals() {
        rule.onNodeWithContentDescription("96,000원").assertExists()
        tap("Spotify Premium")
        tap("추적하기")
        rule.onNodeWithText("내 구독").assertExists()
        rule.onNodeWithContentDescription("37,900원").assertExists()
        rule.tapTab("오늘")
        rule.onNodeWithContentDescription("106,900원").assertExists()
        rule.onNodeWithText("내 구독에 추가했어요").assertDoesNotExist()
        rule.onNodeWithText("새로 발견한 정기결제").assertDoesNotExist()
    }

    @Test fun monthlyTotalsAndScheduledDebitUseTheSameSampleAsHome() {
        tap("이번 달 정기지출")
        rule.onNodeWithText("57,000원").assertExists()
        rule.onNodeWithText("39,000원").assertExists()
        rule.onNodeWithText("27,000원").assertExists()
        rule.onNodeWithText("69,000원").assertExists()
        rule.onNodeWithText("Spotify Premium").assertDoesNotExist()
        tap("하나은행 자동이체")
        rule.onNodeWithText("하나은행").assertExists()
        rule.onNodeWithContentDescription("30,000원").assertExists()
        rule.onNodeWithText("납부 예정").assertExists()
        back()
        rule.onNodeWithText("지출 구성").assertExists()
        back()
        rule.onNode(bottomTab("오늘")).assertIsSelected()
    }

    @Config(qualifiers = "ko-rKR-w360dp-h780dp-night-xxhdpi")
    @Test fun dateAndBankLabelFitOnOneLineInThePaymentSchedule() {
        tap("이번 달 정기지출")
        for (caption in listOf("22일", "25일", "하나은행 자동이체")) {
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithText(caption, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { check(it(layouts)) }
            assertEquals(caption, 1, layouts.single().lineCount)
        }
        tap("22일")
        rule.onNodeWithText("하나은행").assertExists()
    }

    @Config(qualifiers = "ko-rKR-w390dp-h844dp-night-xxhdpi")
    @Test fun freshLaunchDefaultsToWhiteGlassEvenWhenDeviceIsDark() {
        assertEquals(Configuration.UI_MODE_NIGHT_YES,
            rule.activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK)
        rule.tapTab("내 정보")
        rule.onNodeWithText("화면 모드").assertExists()
        val modes = listOf("라이트", "기기 설정", "다크", "그레이", "화이트 글래스")
        fun assertMode(selected: String) {
            rule.onNodeWithText(selected).assertIsSelected()
            for (other in modes - selected) rule.onNodeWithText(other).assertIsNotSelected()
        }
        assertMode("화이트 글래스")
        for (mode in modes) {
            tap(mode)
            assertMode(mode)
            if (mode == "그레이" || mode == "화이트 글래스") {
                rule.tapTab("오늘")
                rule.tapTab("내 정보")
                assertMode(mode)
            }
        }
    }

    @Test fun darkModeKeepsTheRemainingBillSeparateFromPaidBills() {
        rule.tapTab("내 정보")
        tap("다크")
        rule.tapTab("공간")
        tap("고정비")
        rule.onNodeWithContentDescription("12월 20일까지 39,000원 납부, 남은 예정액 30,000원",
            substring = true).assertExists()
        tap("전기요금")
        rule.onNodeWithText("하나은행").assertExists()
        rule.onNodeWithText("지난달보다 6,000원 늘었어요").assertExists()
    }

    @Test fun newRecordAndDateValidation() {
        rule.tapTab("공간")
        tap("구독")
        tap("해지 방법 찾기")
        tap("Claude")
        tap("잘 모르겠어요")
        rule.onNodeWithText("해지 신청 기록하기").assertDoesNotExist()
        tap("결제처 다시 선택")
        tap("Google Play")
        tap("해지 신청 기록하기")
        rule.onNodeWithText("기록 저장").assertIsNotEnabled()
        fun day(value: Int) {
            tap("다음 결제 예정일")
            rule.runOnIdle {
                val d = ShadowDialog.getLatestDialog() as DatePickerDialog
                d.updateDate(2026, 11, value)
                d.getButton(DialogInterface.BUTTON_POSITIVE).performClick()
            }
            rule.waitForIdle()
        }
        day(16)
        rule.onNodeWithText("기록 저장").assertIsNotEnabled()
        day(25)
        tap("기록 저장")
        rule.onNodeWithText("확인 예정").assertExists()
        rule.onNodeWithText("결제 내역이 없어요").assertDoesNotExist()
        back()
        rule.onNodeWithText("내 구독").assertExists()
        tap("해지 진행")
        rule.onNodeWithText("Claude").assertExists()
    }

    @Test fun mockBenefitsRequireAllDocuments() {
        rule.tapTab("내 정보")
        tap("혜택")
        tap("필요한 서류 확인하기")
        tap("이용 내역서")
        tap("주소 확인서")
        rule.onNodeWithText("모의 신청하기").assertIsNotEnabled()
        tap("본인 명의 통장 사본")
        tap("모의 신청하기")
        rule.onNodeWithText("모의 신청 완료").assertExists()
    }

    @Test fun switchToFirstUseClearsOtherExamples() {
        rule.tapTab("내 정보")
        tap("체험 시나리오")
        tap("처음 사용")
        tap("선택한 상황 체험하기")
        tap("다시 시작")
        rule.onNodeWithText("어떤 구독을", substring = true).assertExists()
        rule.onNodeWithText("이번 달 정기지출").assertDoesNotExist()
        rule.onNodeWithText("결제 내역이 없어요").assertDoesNotExist()
    }

    @Test fun rejectingACandidateCanBeUndone() {
        tap("Spotify Premium")
        tap("아니에요")
        rule.onNodeWithText("새로 발견한 정기결제").assertDoesNotExist()
        tap("되돌리기")
        rule.onNodeWithText("Spotify Premium").assertExists()
        rule.onNodeWithContentDescription("96,000원").assertExists()
    }

    @Test fun notificationAndPaymentSourcePreferencesAreSeparate() {
        rule.tapTab("내 정보")
        tap("결제 알림")
        tap("결제일 알림")
        rule.onNodeWithText("알림 목록 보기").assertDoesNotExist()
        back()
        tap("감지 범위")
        tap("문자")
        back()
        rule.onNodeWithText("2곳").assertExists()
        rule.onNodeWithContentDescription("알림").performClick()
        rule.onNodeWithText("결제 알림이 꺼져 있어요.", substring = true).assertExists()
        back()
        rule.onNode(bottomTab("내 정보")).assertIsSelected()
    }

    @Config(sdk = [26, 35])
    @Test fun backRestoresSubscriptionFilterThenSpacesThenHome() {
        rule.tapTab("공간")
        tap("구독")
        tap("해지 진행")
        tap("넷플릭스")
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNodeWithText("해지 진행").assertIsSelected()
        rule.onNodeWithText("넷플릭스").assertExists()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNode(bottomTab("공간")).assertIsSelected()
        rule.onNode(hasText("구독") and hasClickAction()).assertExists()
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        rule.onNode(bottomTab("오늘")).assertIsSelected()
    }
}
