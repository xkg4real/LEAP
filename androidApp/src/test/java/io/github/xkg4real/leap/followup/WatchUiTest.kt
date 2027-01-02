package io.github.xkg4real.leap.followup

import android.app.Application
import android.app.NotificationManager
import android.graphics.Bitmap
import android.util.AtomicFile
import androidx.activity.compose.setContent
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.automation.listenerComponent
import io.github.xkg4real.leap.automation.paymentSources
import io.github.xkg4real.leap.concept.ConceptTheme
import io.github.xkg4real.leap.concept.DisplayMode
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.RuleExplanationPanel
import io.github.xkg4real.leap.concept.RuleVault
import io.github.xkg4real.leap.concept.SavingsRule
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.device.DeviceExplanation
import kotlinx.coroutines.CompletableDeferred
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WatchUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val first = LocalDate.now().withDayOfMonth(1)
    private val month = YearMonth.of(first.year, first.monthValue)
    private val salary = BankPlan("pay", BankKind.SALARY, "월급", 2_500_000, 1, checkedMonth = month.toString())
    private val plan = BankPlan("save", BankKind.SAVINGS, "여행 적금", 500_000, 20)
    private val goal = Goal("trip", "여행 자금", GoalKind.SAVINGS, 2_250_000, month, month.plusMonths(2), setOf(plan.id))
    private val rent = Expense("rent", "월세", 850_000, 5, fixed = true, service = CUSTOM_SERVICE)
    private val original = Ledger(emptyList(), listOf(rent), listOf(salary, plan), listOf(goal))
    private val card = "com.kbcard.cxh.appcard"

    private fun receipt(date: LocalDate) = Payment("example-$date", SHOP, 690_000, date.toEpochDay(),
        date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        source = paymentSources.getValue(card), shop = "예시 마트")

    private val emergency = Goal("safety", "비상금", GoalKind.COMBINED, 100_000, month, month.plusMonths(9))
    private val multiple = original.copy(goals = listOf(goal, emergency))

    @get:Rule(order = -1) val name = org.junit.rules.TestName()

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        // Robolectric 안에서만 허용한다. 실제 기기와 금융 앱에는 연결하지 않는다.
        private fun grant(enabled: Boolean) {
            shadowOf(context.getSystemService(NotificationManager::class.java)!!)
                .setNotificationListenerAccessGranted(listenerComponent(context), enabled)
        }

        override fun before() {
            TestKeys.register()
            grant(true)
            FollowUpStore.write(context, if (name.methodName.startsWith("compound")) multiple else original)
            DetectionStore.update(context) {
                DetectionState(enabled = true, sources = setOf(card), includeShops = true,
                    payments = listOf(receipt(first.minusMonths(1)), receipt(first)))
            }
        }

        override fun after() {
            try {
                grant(false)
                AtomicFile(File(context.noBackupFilesDir, "money-rules.v1")).delete()
                WatchStore.clear(context)
                DetectionStore.clear(context)
                AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1")).delete()
            } finally {
                TestKeys.unregister()
            }
        }
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    private fun await(text: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun shot(name: String) {
        if (System.getenv("LEAP_ACTION_SHOTS") != "1") return
        rule.waitForIdle()
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        val folder = File("build/action-shots").apply { mkdirs() }
        assertTrue(File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) })
    }

    private fun checkNoExternalAction() {
        assertEquals(original, FollowUpStore.read(context))
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }

    @Test fun rejectedReplacementCannotApproveThePreviousRuleEvenAfterRecreation() {
        rule.tapTab("목표")
        rule.press("자동화 규칙")
        await("조건 확인하고 추가")
        val field = rule.onNodeWithTag("rule-input")
        field.assert(hasContentDescription("알림 조건") and hasSetTextAction())
        field.performTextReplacement("잔액이 30만 원 미만이면 알려줘")
        field.assert(hasContentDescription("알림 조건") and hasText("잔액이 30만 원 미만이면 알려줘"))
        rule.onNodeWithText("조건 확인하고 추가").assertIsEnabled()
        rule.onNodeWithTag("rule-input").performTextReplacement("가".repeat(161))
        await("160자 이내")
        rule.onNodeWithText("조건 확인하고 추가").assertIsNotEnabled()
        rule.activityRule.scenario.recreate()
        await("160자 이내")
        rule.onNodeWithText("조건 확인하고 추가").assertIsNotEnabled()
        assertFalse(File(context.noBackupFilesDir, "money-rules.v1").exists())
        rule.onNodeWithTag("rule-input").performTextReplacement("구독 결제 3일 전에 알려줘".padEnd(160))
        rule.onNodeWithText("160자 이내", substring = true).assertDoesNotExist()
        rule.press("조건 확인하고 추가")
        await("점검 중인 규칙 1개")
        rule.onNodeWithContentDescription("구독 결제 3일 전 규칙 삭제").assertExists()
        rule.onNodeWithContentDescription("입출금·현금 잔액 300,000원 미만 규칙 삭제").assertDoesNotExist()
        checkNoExternalAction()
    }

    @Test fun selectingAnotherExampleWhileSavingPreservesTheNewDraftWithoutApprovingIt() {
        selectWhileSaving("월급일 2일 전에 알려줘")
        rule.onNodeWithText("조건 확인하고 추가").assertIsEnabled()
        rule.onNodeWithContentDescription("월급일 2일 전 규칙 삭제").assertDoesNotExist()
    }

    @Test fun selectingTheSameExampleWhileSavingStillCreatesANewDraft() {
        selectWhileSaving("구독 결제 3일 전에 알려줘")
        await("같은 조건이 이미 있어요")
        rule.onNodeWithText("조건 확인하고 추가").assertIsNotEnabled()
    }

    private fun selectWhileSaving(next: String) {
        rule.tapTab("목표")
        rule.press("자동화 규칙")
        await("조건 확인하고 추가")
        rule.onNodeWithTag("rule-input").performTextReplacement("구독 결제 3일 전에 알려줘")
        // 파일 쓰기를 지연해 승인 요청과 완료 사이에 다음 예시를 선택한다.
        synchronized(RuleVault) {
            rule.press("조건 확인하고 추가")
            rule.onNodeWithText("조건 확인하고 추가").assertIsNotEnabled()
            rule.press("예시 5개 보기")
            rule.press(next)
            rule.onNodeWithTag("rule-input").assertTextContains(next)
        }
        await("점검 중인 규칙 1개")
        rule.onNodeWithTag("rule-input").assertTextContains(next)
        rule.onNodeWithContentDescription("구독 결제 3일 전 규칙 삭제").assertExists()
        checkNoExternalAction()
    }

    @Test fun newDeviceCheckHidesThePreviousResultUntilTheNextAnswerArrives() {
        val second = CompletableDeferred<DeviceExplanation>()
        var calls = 0
        rule.runOnUiThread {
            rule.activity.setContent {
                ConceptTheme(DisplayMode.LIGHT) {
                    RuleExplanationPanel {
                        if (++calls == 1) DeviceExplanation("첫 번째 설명", generated = true)
                        else second.await()
                    }
                }
            }
        }
        rule.press("예시 설명 확인")
        await("기기 내 AI가 고른 설명")
        rule.press("예시 설명 확인")
        rule.onNodeWithText("기기 확인 중").assertIsNotEnabled()
        rule.onNodeWithText("기기 내 AI가 고른 설명", substring = true).assertDoesNotExist()
        second.complete(DeviceExplanation("두 번째 설명", generated = false))
        await("기본 설명\n두 번째 설명")
        rule.onNodeWithText("예시 설명 확인").assertIsEnabled()
        assertEquals(2, calls)
    }

    @Test fun localRuleRequiresApprovalAndRemainsIdempotentAcrossReopen() {
        val file = File(context.noBackupFilesDir, "money-rules.v1")
        rule.tapTab("목표")
        rule.press("자동화 규칙")
        await("조건 확인하고 추가")
        val command = "매월 정기지출이 50만 원을 넘으면 알려줘"
        rule.onNodeWithTag("rule-input").performTextReplacement(command)
        assertFalse(file.exists())
        rule.press("조건 확인하고 추가")
        await("점검 중인 규칙 1개")
        await("그달 등록한 원화 청구 예정액")
        assertTrue(file.exists())
        assertFalse(file.readBytes().decodeToString().contains("500000"))
        val first = file.readBytes()
        rule.onNodeWithTag("rule-input").performTextReplacement("정기지출이 500,001원 이상이면 알려줘")
        await("같은 조건이 이미 있어요")
        rule.onNodeWithText("조건 확인하고 추가").assertIsNotEnabled()
        rule.activityRule.scenario.recreate()
        // 회전하면 Navigation의 같은 경로에서 편집을 이어간다.
        await("같은 조건이 이미 있어요")
        rule.onNodeWithTag("rule-input").assertTextContains("정기지출이 500,001원 이상이면 알려줘")
        await("그달 등록한 원화 청구 예정액")
        assertArrayEquals(first, file.readBytes())
        rule.press(hasContentDescription("매월 원화 정기지출 500,000원 초과 규칙 삭제"))
        rule.press("취소")
        assertTrue(file.exists())
        rule.press(hasContentDescription("매월 원화 정기지출 500,000원 초과 규칙 삭제"))
        rule.press("삭제")
        await("규칙과 실행 기록을 삭제했어요.")
        assertFalse(file.exists())
        checkNoExternalAction()
    }

    @Test fun monthlySavingsShowsARealEstimateAndClosesOnlyThisMonthsReview() {
        rule.tapTab("목표")
        rule.press("자동 점검")
        rule.press("매월 추가 저축 계산")
        rule.onNodeWithTag("watchReserve").performTextReplacement("300000")
        rule.onNodeWithTag("watchLimit").performTextReplacement("200000")
        assertFalse(WatchStore.read(context).rules.active)
        shot("watch-settings")
        rule.press("점검 설정 저장")

        // 목표 부족분 25만 원, 추가 한도 20만 원, 예비비 30만 원을 남긴 월 여유액 16만 원.
        await("이번 달 점검 마치기")
        await("160,000원")
        assertEquals(SavingsRule(goal.id, 300_000, 200_000), WatchStore.read(context).rules.savings)
        assertNull(WatchStore.read(context).rules.closedMonth)
        checkNoExternalAction()
        val amount = rule.onAllNodesWithText("160,000원", substring = true).onFirst()
        if (!amount.isDisplayed()) amount.performScrollTo()
        shot("watch")
        rule.press("이번 달 점검 마치기")
        await("이번 달 점검을 마쳤어요.")
        assertEquals(month.toString(), WatchStore.read(context).rules.closedMonth)
        assertEquals(SavingsRule(goal.id, 300_000, 200_000), WatchStore.read(context).rules.savings)
        rule.onNodeWithText("이번 달 점검 마치기").assertDoesNotExist()
        checkNoExternalAction()
    }

    @Test fun replanOnlyRemembersExplicitFeedbackAndDoesNotChangeTheGoalOnOpen() {
        rule.tapTab("목표")
        rule.press("자동 점검")
        rule.press("매월 추가 저축 계산")
        rule.onNodeWithTag("watchReserve").performTextReplacement("300000")
        rule.onNodeWithTag("watchLimit").performTextReplacement("200000")
        rule.press("점검 설정 저장")
        await("부족한 금액 다시 계획하기")
        await("295,000원")
        await("30,000원")
        assertNull(WatchStore.read(context).rules.preference)
        rule.onNodeWithText("여행 자금 기한 변경안 검토").performScrollTo()
        shot("replan")
        rule.press("다음 재계획에 내 선호 기억하기")
        rule.press("월 납입을 늘리기 부담돼요")
        await("기억한 선호 · 월 납입을 늘리기 부담돼요")
        assertEquals(PlanPreference.LOWER, WatchStore.read(context).rules.preference)
        rule.press("기억한 선호 수정")
        rule.press("기한을 미루고 싶지 않아요")
        await("기억한 선호 · 기한을 미루고 싶지 않아요")
        rule.press("기억한 선호 수정")
        rule.press("기억한 선호 삭제")
        await("다음 재계획에 내 선호 기억하기")
        assertNull(WatchStore.read(context).rules.preference)
        rule.press("여행 자금 기한 변경안 검토")
        await("수정 저장")
        checkNoExternalAction()
    }

    @Test fun compoundChatAllocatesOnceAndOnlyManualPaymentChangesTheLedger() {
        rule.tapTab("LEAP AI")
        val request = "월급이 들어오면 생활비 72만 원을 확보하고, 비상금이 10만 원이 될 때까지 여행 자금보다 비상금을 우선해. 이번 달에 병원비가 30만 원을 넘으면 저축은 쉬어."
        rule.onNodeWithTag("assistant-input").performTextReplacement(request)
        rule.waitUntil(8_000) { rule.onAllNodes(hasContentDescription("보내기") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithContentDescription("보내기").performClick()
        await("대화에서 가져온 조건")
        rule.onNodeWithTag("watchReserve").performTextReplacement("260000")
        rule.onNodeWithTag("watchLimit").performTextReplacement("170000")
        assertFalse(WatchStore.read(context).rules.active)
        assertEquals(multiple, FollowUpStore.read(context))
        shot("compound-draft")
        rule.press("점검 설정 저장")
        await("1순위 · 비상금")
        await("170,000원")
        assertEquals(SavingsRule(emergency.id, 260_000, 170_000, listOf(goal.id), 720_000, 300_000,
            medicalOnly = true, priorityUntilFull = true, pauseMonth = month), WatchStore.read(context).rules.savings)
        rule.onNode(hasText("2순위 · 여행 자금") and hasText("70,000원")).assertExists()
        assertEquals(multiple, FollowUpStore.read(context))
        rule.onNodeWithText("1순위 · 비상금").performScrollTo()
        shot("allocation")
        rule.press("1순위 · 비상금")
        rule.press("추가 납입 기록")
        rule.press("제안대로 넣었다면 누계 100,000원 입력")
        assertEquals(multiple, FollowUpStore.read(context))
        rule.onNodeWithTag("extraPaid").performTextReplacement("60000")
        rule.press("실제 납입액 저장")
        await("이번 달 전체 추가 납입 60,000원")
        rule.onNodeWithText("추가 납입 기록").performScrollTo()
        shot("actual-saving")
        val book = FollowUpStore.read(context)
        assertEquals(multiple.copy(goals = listOf(goal, emergency.copy(additional = mapOf(month to 60_000L)))), book)
        rule.runOnIdle { rule.activity.onBackPressedDispatcher.onBackPressed() }
        await("추가 저축 제안 110,000원")
        rule.onNode(hasText("1순위 · 비상금") and hasText("40,000원")).assertExists()
        rule.onNode(hasText("2순위 · 여행 자금") and hasText("70,000원")).assertExists()
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }
}
