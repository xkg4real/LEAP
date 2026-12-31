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
}
