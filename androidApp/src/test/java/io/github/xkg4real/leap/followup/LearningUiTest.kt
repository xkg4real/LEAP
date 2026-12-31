package io.github.xkg4real.leap.followup

import android.app.Application
import android.app.NotificationManager
import android.graphics.Bitmap
import android.util.AtomicFile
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
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.SavingsRule
import io.github.xkg4real.leap.concept.SavingsLearning
import io.github.xkg4real.leap.concept.SavingsOutcome
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.date.YearMonth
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
class LearningUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val first = LocalDate.now().withDayOfMonth(1)
    private val month = YearMonth.of(first.year, first.monthValue)
    private val salary = BankPlan("pay", BankKind.SALARY, "월급", 2_500_000, 1, checkedMonth = month.toString())
    private val plan = BankPlan("save", BankKind.SAVINGS, "여행 적금", 500_000, 20)
    private val goal = Goal("trip", "여행 자금", GoalKind.SAVINGS, 2_250_000, month.minusMonths(3), month.plusMonths(2), setOf(plan.id))
    private val rent = Expense("rent", "월세", 850_000, 5, fixed = true, service = CUSTOM_SERVICE)
    private val original = Ledger(emptyList(), listOf(rent), listOf(salary, plan), listOf(goal))
    private val card = "com.kbcard.cxh.appcard"

    private fun receipt(date: LocalDate) = Payment("example-$date", SHOP, 690_000, date.toEpochDay(),
        date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        source = paymentSources.getValue(card), shop = "예시 마트")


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
            FollowUpStore.write(context, original)
            if (name.methodName.startsWith("history")) WatchStore.save(context, WatchState(configured))
            DetectionStore.update(context) {
                DetectionState(enabled = true, sources = setOf(card), includeShops = true,
                    payments = listOf(receipt(first.minusMonths(1)), receipt(first)))
            }
        }

        override fun after() {
            try {
                grant(false)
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

    private val history = SavingsLearning(listOf(
        SavingsOutcome(month.minusMonths(3), 180_000L, 140_000L),
        SavingsOutcome(month.minusMonths(2), 140_000L, 60_000L),
        SavingsOutcome(month.minusMonths(1), 160_000L, 100_000L),
    ))
    private val configured = WatchRules(savings = SavingsRule(goal.id, 300_000L, 200_000L), learning = history)

    @Test fun optInRequiresSavingAndCollectsNothingFromEarlierMonths() {
        rule.tapTab("목표")
        rule.press("자동 점검")
        rule.press("매월 추가 저축 계산")
        rule.onNodeWithTag("watchReserve").performTextReplacement("300000")
        rule.onNodeWithTag("watchLimit").performTextReplacement("200000")
        rule.press("납입 결과로 제안 조정")
        assertNull(WatchStore.read(context).rules.learning)
        rule.press("점검 설정 저장")
        await("3개월분을 더 확인하면")
        await("추가 저축 제안 160,000원")
        assertEquals(SavingsLearning(), WatchStore.read(context).rules.learning)
        rule.waitUntil(10_000) { WatchStore.read(context).offer == 160_000L }
        checkNoExternalAction()
    }

    @Test fun historyLowersTheSuggestionAndCanBeEditedDeletedOrDisabledWithoutChangingTheLedger() {
        rule.tapTab("목표")
        rule.press("자동 점검")
        await("추가 저축 제안 100,000원")
        val encrypted = AtomicFile(File(context.noBackupFilesDir, "watch.v1")).readFully().decodeToString()
        assertFalse("100000" in encrypted || "learning" in encrypted)
        rule.press("근거 보기")
        val last = history.outcomes.last().month
        val label = "${last.year}년 ${last.monthValue}월"
        val anchor = "제안 180,000원 · 납입 140,000원"
        rule.onNodeWithText(anchor).performScrollTo()
        shot("savings-learning")
        rule.press(label)
        rule.onNodeWithTag("learningPaid").performTextReplacement("85000")
        rule.press("조정 금액 저장")
        await("조정에 쓸 납입액을 바꿨어요.")
        await("추가 저축 제안 85,000원")
        assertEquals(85_000L, WatchStore.read(context).rules.learning?.ceiling)
        rule.press(label)
        rule.press("이 달의 조정 기록 삭제")
        await("해당 월의 조정 기록을 지웠어요.")
        await("추가 저축 제안 160,000원")
        assertEquals(2, WatchStore.read(context).rules.learning?.outcomes?.size)
        rule.onNodeWithText("조정 끄고 기록 삭제").performScrollTo()
        rule.press("조정 끄고 기록 삭제")
        await("납입 결과에 따른 조정을 끌까요?")
        assertEquals(2, WatchStore.read(context).rules.learning?.outcomes?.size)
        rule.press("끄고 삭제")
        rule.waitUntil(8_000) { WatchStore.read(context).rules.learning == null }
        val disabled = WatchStore.read(context)
        assertNull(disabled.offer)
        assertEquals(configured.savings, disabled.rules.savings)
        checkNoExternalAction()
    }

    @Test fun historySurvivesAlertChangesButNotANewFinancialRuleOrRestore() {
        val preference = configured.copy(alerts = true)
        Reminders.configureWatch(context, configured, preference)
        assertEquals(history, WatchStore.read(context).rules.learning)
        val changed = preference.copy(savings = requireNotNull(preference.savings).copy(reserve = 450_000L))
        Reminders.configureWatch(context, preference, changed)
        assertEquals(SavingsLearning(), WatchStore.read(context).rules.learning)
        Reminders.configureWatch(context, null, WatchRules())
        assertEquals(WatchState(), WatchStore.read(context))
        checkNoExternalAction()
    }
}
