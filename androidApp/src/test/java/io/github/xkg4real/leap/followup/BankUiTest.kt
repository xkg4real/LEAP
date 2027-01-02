package io.github.xkg4real.leap.followup

import android.app.Application
import android.util.AtomicFile
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.PaymentIntake
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.concept.ConceptModel
import io.github.xkg4real.leap.concept.Navigation
import io.github.xkg4real.leap.concept.answer
import io.github.xkg4real.leap.concept.assertRow
import io.github.xkg4real.leap.concept.bottomTab
import io.github.xkg4real.leap.concept.fix
import io.github.xkg4real.leap.concept.pickDay
import io.github.xkg4real.leap.concept.tapTab
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
import java.time.YearMonth

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BankUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private fun ledger() = FollowUpStore.read(context)
    private fun journal() = DetectionStore.read(context)

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() = TestKeys.register()
        override fun after() {
            try {
                AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1")).delete()
                DetectionStore.clear(context)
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

    private fun tap(label: String) {
        val matcher = hasText(label) and hasClickAction()
        await(matcher)
        val node = rule.onNode(matcher)
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    private fun openBank() {
        rule.tapTab("공간")
        tap("입출금")
        rule.onNode(bottomTab("공간")).assertIsSelected()
    }

    private fun tapInFeed(matcher: SemanticsMatcher) {
        await(hasTestTag("bank-feed"))
        val node = rule.onNode(matcher)
        if (!node.isDisplayed()) rule.onNodeWithTag("bank-feed").performScrollToNode(matcher)
        node.assertIsDisplayed().performClick()
        rule.waitForIdle()
    }

    @Test fun monthlyComparisonUsesLocalPlansAndKeepsSecretsOutOfTheChat() {
        tap("정기지출 추가")
        tap("넷플릭스")
        rule.answer("expenseAmount", "13500")
        tap("매월")
        rule.pickDay(15)
        tap("건너뛰기")
        tap("지출 저장")
        await(hasText("이번 달 정기지출"))
        openBank()
        tapInFeed(hasText("일정 추가") and hasClickAction())
        tap("월급")
        rule.answer("bankAmount", "3000000")
        rule.pickDay(25)
        rule.onNodeWithTag("bankLabel").performTextReplacement("123-456-789")
        rule.onNodeWithText("다음").assertIsNotEnabled()
        rule.answer("bankLabel", "매월 급여")
        tap("건너뛰기")
        tap("일정 저장")
        await(hasTestTag("bank-feed"))
        val before = ledger()
        rule.tapTab("내 정보")
        tap("AI에게 묻기")
        val input = rule.onNodeWithTag("assistant-input")
        input.performTextInput("OTP 543210")
        rule.onNodeWithContentDescription("보내기").performClick()
        await(hasText("입력을 지웠어요", substring = true))
        rule.onNodeWithText("543210", substring = true).assertDoesNotExist()
        rule.onNodeWithContentDescription("질문 수정하기").assertDoesNotExist()
        tap("더 보기")
        tap("월급에서 정기지출 빼면 얼마 남아?")
        await(hasText("정기지출을 빼면 2,986,500원 남아요"))
        rule.onNodeWithText("입력을 지웠어요", substring = true).assertDoesNotExist()
        input.performTextInput("넷플릭스 해지하면 1년에 얼마 아껴?")
        rule.onNodeWithContentDescription("보내기").performClick()
        await(hasText("162,000원", substring = true))
        rule.onNodeWithText("해지 방법 보기").assertExists()
        assertEquals(before, ledger())
    }

    @Test fun anUnsubmittedPlanSurvivesRecreationButNeverEntersTheLedger() {
        openBank()
        tapInFeed(hasText("일정 추가") and hasClickAction())
        tap("월급")
        rule.answer("bankAmount", "3141592")
        rule.pickDay(28)
        rule.onNodeWithTag("bankLabel").performTextReplacement("연습용 월급")
        rule.activityRule.scenario.recreate()
        // 적던 질문에서 이어지고, 앞의 답도 그대로다.
        await(hasTestTag("bankLabel"))
        rule.onNodeWithTag("bankLabel").assertTextContains("연습용 월급")
        rule.assertRow("금액", "3,141,592원")
        rule.assertRow("날짜", "매월 28일")
        assertTrue(ledger().bankPlans.isEmpty())
        rule.runOnIdle { ViewModelProvider(rule.activity)[Navigation::class.java].pop() }
        tapInFeed(hasText("일정 추가") and hasClickAction())
        rule.onNodeWithText("3,141,592", substring = true).assertDoesNotExist()
        tap("월급")
        rule.onNodeWithTag("bankAmount").assert(hasText(""))
    }

    @Test fun manualSavingsPlanCanBeCheckedEditedAndDeletedWithoutEnablingDetection() {
        openBank()
        tapInFeed(hasText("일정 추가") and hasClickAction())
        tap("적금")
        rule.answer("bankAmount", "500000")
        rule.pickDay(31)
        rule.answer("bankLabel", "여행 적금")
        tap("건너뛰기")
        tap("일정 저장")
        await(hasTestTag("bank-feed"))
        rule.onNodeWithTag("bank-feed").performScrollToNode(hasText("일정 추가") and hasClickAction())
        rule.onNode(hasText("일정 추가") and hasClickAction()).assertIsDisplayed()
        val original = ledger().bankPlans.single()
        assertEquals(BankKind.SAVINGS, original.kind)
        assertEquals("여행 적금", original.label)
        assertEquals(500_000L, original.amount)
        assertEquals(31, original.day)
        assertNull(original.eventId)
        assertNull(original.checkedMonth)
        assertTrue(ledger().expenses.isEmpty())

        val row = hasTestTag("bank-plan-${original.id}")
        tapInFeed(row)
        rule.assertRow("이름", "여행 적금")
        rule.fix("금액", "bankAmount", "600000")
        tap("이번 달 확인 완료")
        tap("수정 저장")
        await(hasTestTag("bank-feed"))
        assertEquals(original.copy(amount = 600_000L, checkedMonth = YearMonth.now().toString()),
            ledger().bankPlans.single())

        // Launch a new activity, so the plan must come from the ledger, not the old ViewModel.
        rule.activityRule.scenario.close()
        ActivityScenario.launch(MainActivity::class.java).use {
            openBank()
            tapInFeed(row)
            rule.assertRow("금액", "600,000원")
            rule.onNode(hasText("이번 달 확인 완료") and isToggleable()).assertIsOn()
            tap("일정 삭제")
            tap("삭제")
            await(hasTestTag("bank-feed"))
            rule.onNode(row).assertDoesNotExist()
        }
        assertEquals(Ledger(emptyList(), emptyList()), ledger())
        assertEquals(DetectionState(), journal())
    }

    @Test fun salaryNotificationBecomesAPlanOnlyAfterConfirmation() {
        openBank()
        await(hasTestTag("bank-feed"))
        val source = "com.kakaobank.channel"
        DetectionStore.update(context) { it.copy(enabled = true, bankApps = setOf(source)) }
        val salary = RawNotification(
            platform = Platform.ANDROID, sourceApp = source, postedAtEpochMillis = System.currentTimeMillis(),
            key = "synthetic-salary", text = "급여 3,215,000원 입금",
        )
        assertTrue(PaymentIntake.accept(context, salary))
        val event = journal().bankEvents.single()
        assertTrue(event.incoming)
        assertTrue(journal().payments.isEmpty())
        val model = rule.runOnIdle { ViewModelProvider(rule.activity)[ConceptModel::class.java] }
        await(hasText("알림에서 일정 찾기"))
        rule.runOnIdle { assertTrue(event in model.journal.bankEvents) }
        tapInFeed(hasText("입출금 내역") and hasClickAction())
        tapInFeed(hasText("일정 등록") and hasClickAction())
        rule.assertRow("금액", "3,215,000원")
        assertTrue(ledger().bankPlans.isEmpty())
        tap("일정 저장")
        await(hasTestTag("bank-feed"))
        val saved = ledger().bankPlans.single()
        assertEquals(BankKind.SALARY, saved.kind)
        assertEquals(3_215_000L, saved.amount)
        assertEquals(event.id, saved.eventId)
        assertTrue(ledger().expenses.isEmpty())
        tapInFeed(hasText("매월 일정") and hasClickAction())
        rule.onNodeWithTag("bank-feed").performScrollToNode(hasTestTag("bank-plan-${saved.id}"))
        rule.onNodeWithTag("bank-plan-${saved.id}").assertIsDisplayed()
    }

    /** 글자를 키워도 금액이 숫자 가운데에서 끊기지 않는다. 자릿수를 잘못 읽게 하기 때문이다. */
    @Test @Config(fontScale = 2f, qualifiers = "ko-rKR-w320dp-h780dp-xhdpi") fun anAmountStaysOnOneLineWithLargeText() {
        openBank()
        tapInFeed(hasText("예시 입출금 보기") and hasClickAction())
        val amount = hasText("300,000원")
        rule.onNodeWithTag("bank-feed").performScrollToNode(amount)
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onAllNodes(amount).onFirst().fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action!!(layouts)
        assertEquals(1, layouts.single().lineCount)
    }

    @Test fun sampleCmaPairCanBeComparedWithLastMonthWithoutChangingTheLiveLedger() {
        openBank()
        tapInFeed(hasText("예시 입출금 보기") and hasClickAction())
        tapInFeed(hasText("반복 후보 3건만 보기") and hasClickAction())
        rule.onAllNodes(hasText("일정 등록") and hasClickAction()).onFirst().performClick()
        await(hasText("일정 저장"))
        rule.assertRow("금액", "300,000원")
        tap("일정 저장")
        tapInFeed(hasText("입출금 내역") and hasClickAction())
        val all = hasText("전체 알림 보기") and hasClickAction()
        if (rule.onAllNodes(all).fetchSemanticsNodes().isNotEmpty()) tapInFeed(all)
        tapInFeed(hasText("일정 대조") and hasClickAction())
        await(hasText("알림과 일정 대조"))
        rule.onNodeWithText("저장한 일정 · 매월 17일 300,000원").assertExists()
        rule.onNode(hasText("이번 달 확인 완료") and isToggleable()).assertIsOff()
        assertTrue(ledger().bankPlans.isEmpty())
        assertEquals(DetectionState(), journal())
    }

    @Test fun selectingAndRevokingABankDoesNotGrantCardConsent() {
        openBank()
        tapInFeed(hasText("감지 설정") and hasClickAction())
        val bank = hasText("KB스타뱅킹") and isToggleable()
        await(bank)
        rule.onNode(bank).assertIsOff()
        tap("KB스타뱅킹")
        await(bank and isOn())
        assertFalse(journal().enabled)
        tap("자동 감지 켜기")
        await(hasText("입출금 알림을\n읽어도 될까요?"))
        assertFalse(journal().enabled)
        tap("동의하고 계속")
        // The journal is committed before the UI refreshes and removes its busy overlay.
        // Wait for the visible consent state before trying to turn the bank off again.
        await(hasText("감지 요청 취소"))
        assertTrue(journal().enabled)
        assertEquals(setOf("com.kbstar.kbbank"), journal().bankApps)
        assertTrue(journal().sources.isEmpty())
        tap("KB스타뱅킹")
        await(bank and isOff())
        assertEquals(DetectionState(), journal())
    }
}
