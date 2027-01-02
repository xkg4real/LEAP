package io.github.xkg4real.leap.followup

import android.app.Application
import android.graphics.Bitmap
import android.util.AtomicFile
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.ForecastHistory
import io.github.xkg4real.leap.concept.LivingSample
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.concept.tapTab
import io.github.xkg4real.leap.date.YearMonth
import java.io.File
import java.time.LocalDate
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ForecastUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val month = LocalDate.now().let { YearMonth.of(it.year, it.monthValue) }
    private val original = Ledger(emptyList(), listOf(Expense("rent", "월세", 800_000, 7, fixed = true, service = CUSTOM_SERVICE)),
        bankPlans = listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 1), BankPlan("save", BankKind.SAVINGS, "적금", 500_000, 14)))
    private val file get() = AtomicFile(File(context.noBackupFilesDir, "forecast.v1"))

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(context, original)
        }
        override fun after() {
            try {
                ForecastStore.clear(context)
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

    private fun input(tag: String, amount: String) {
        rule.waitUntil(10_000) { rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(tag).performTextReplacement(amount)
        rule.waitForIdle()
    }

    private fun shot(name: String, anchor: String) {
        if (System.getenv("LEAP_ACTION_SHOTS") != "1") return
        rule.onNodeWithText(anchor, substring = true).performScrollTo()
        rule.waitForIdle()
        val image = rule.onRoot().captureToImage().asAndroidBitmap()
        val folder = File("build/action-shots").apply { mkdirs() }
        assertTrue(File(folder, "$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) })
    }

    private fun open() {
        rule.tapTab("목표")
        rule.press("재정 시뮬레이션")
        input("forecastLiving", "700000")
    }

    @Test fun changesHorizonAndShowsMonthlyDeficitWithoutChangingTheLedger() {
        open()
        input("forecastPurchase", "1200000")
        input("forecastExtra", "100000")
        await("기존 3,000,000원 · 차이 -1,500,000원")
        rule.onNodeWithText("1,500,000원").assertExists()
        rule.press("월별 비교 보기")
        await("기존 1,000,000원 → 변경 -300,000원")
        shot("forecast", "누적 차이 -1,500,000원")
        rule.press("월별 비교 닫기")
        rule.press("6개월")
        await("기존 6,000,000원 · 차이 -1,800,000원")
        rule.onNodeWithText("4,200,000원").assertExists()
        rule.press("12개월")
        await("기존 12,000,000원 · 차이 -2,400,000원")
        rule.onNodeWithText("9,600,000원").assertExists()
        assertEquals(ForecastHistory(), ForecastStore.read(context))
        assertEquals(original, FollowUpStore.read(context))
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }

    @Test fun thirdExplicitPairCorrectsTheNextPredictionAndOnlyEncryptedForecastsAreReset() {
        val history = ForecastHistory((3L downTo 2L).map { LivingSample(month.minusMonths(it), 500_000, 500_000, 550_000) })
        ForecastStore.save(context, ForecastHistory(), history)
        open()
        await("입력 700,000원 · 보정 후 700,000원")
        input("forecastPrior", "700000")
        input("forecastActual", "750000")
        rule.press("실적 기록")
        await("입력 700,000원 · 보정 후 750,000원")
        await("최근 3개월 · 평균 절대 오차 50,000원")
        rule.press("다음 달 생활비 예측 저장")
        await("다음 달 예측 저장됨")
        val next = month.plusMonths(1)
        assertEquals(LivingSample(next, 700_000, 750_000), ForecastStore.read(context).sample(next))
        val raw = file.readFully().decodeToString()
        assertFalse("750000" in raw || next.toString() in raw)
        shot("forecast-history", "예측 기록 초기화")
        rule.press("예측 기록 초기화")
        rule.press("기록 지우기")
        rule.waitUntil(10_000) { !file.baseFile.exists() }
        rule.waitForIdle()
        assertEquals(ForecastHistory(), ForecastStore.read(context))
        assertEquals(original, FollowUpStore.read(context))
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }
}
