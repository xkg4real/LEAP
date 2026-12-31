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
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.concept.tapTab
import java.io.File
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
class PurchaseUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val original = Ledger(emptyList(), listOf(Expense("rent", "월세", 800_000, 1, fixed = true, service = CUSTOM_SERVICE)),
        bankPlans = listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 1), BankPlan("save", BankKind.SAVINGS, "적금", 50_000, 14)))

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

    @Test fun bringsOnlyScenarioCostsAndBlocksARecommendationWhenCashRunsOutBeforePayday() {
        rule.tapTab("목표")
        rule.press("재정 시뮬레이션")
        input("forecastLiving", "200000")
        input("forecastPurchase", "400000")
        input("forecastExtra", "100000")
        rule.press("구매 시점 비교")
        await("오늘 확인한 현금 합계가 없어요")
        rule.onNodeWithText("오늘 최대", substring = true).assertDoesNotExist()
        input("purchaseCash", "3000000")
        await("400,000원을 오늘 쓴 뒤에도")
        rule.onNodeWithTag("purchaseLiving").assertTextContains("200,000", substring = true)
        rule.onNodeWithTag("purchaseExtra").assertTextContains("100,000", substring = true)
        rule.press("월급이 3일 늦으면")
        await("후보일 구매 후 최저")
        shot("purchase", "일별 잔액 보기")
        rule.press("일별 잔액 보기")
        rule.press("다음 7일")
        await("이전 7일")
        input("purchaseCash", "10000")
        await("구매하지 않아도 돈이 부족해져요.")
        rule.onNodeWithText("오늘 최대", substring = true).assertDoesNotExist()
        rule.onNodeWithText("후보일 구매 후 최저", substring = true).assertDoesNotExist()
        assertEquals(original, FollowUpStore.read(context))
        assertNull(shadowOf(rule.activity).nextStartedActivity)
    }
}
