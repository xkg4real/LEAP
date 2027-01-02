package io.github.xkg4real.leap.followup

import android.app.Application
import android.app.NotificationManager
import android.graphics.Bitmap
import android.util.AtomicFile
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.concept.press
import io.github.xkg4real.leap.concept.tapTab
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AttentionUiTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val today = LocalDate.now().toEpochDay()
    private val now = System.currentTimeMillis()
    private val card = "com.kbcard.cxh.appcard"
    private val source = paymentSources.getValue(card)
    private val record = FollowUp("review", "netflix", BillingChannel.WEB, today - 12, today, true)
        .recordResult(Outcome.CHARGED, today, now - 5_000)
        .expectRefund(10_000, Currency.KRW, today + 5, today, now - 2_000)
    private val book = Ledger(listOf(record), emptyList())

    @get:Rule(order = 0)
    val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            shadowOf(context.getSystemService(NotificationManager::class.java)!!)
                .setNotificationListenerAccessGranted(listenerComponent(context), true)
            FollowUpStore.write(context, book)
            val receipts = listOf(1, 8, 15, 22, 29, 0).map { ago ->
                Payment("sale-$ago", SHOP, if (ago == 0) 75_000L else 12_000L, today - ago,
                    now - ago * 86_400_000L, source = source, shop = "예시 마트")
            }
            val credit = Payment("part", "netflix", 3_000, today, now, cancelled = true, partial = true, source = source)
            DetectionStore.update(context) {
                DetectionState(enabled = true, sources = setOf(card), includeShops = true, payments = receipts + credit)
            }
            Reminders.configureWatch(context, WatchRules(), WatchRules(attention = true))
        }

        override fun after() {
            try {
                WatchStore.clear(context)
                DetectionStore.clear(context)
                AtomicFile(File(context.noBackupFilesDir, "follow-ups.v1")).delete()
            } finally { TestKeys.unregister() }
        }
    }

    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    @Test fun candidatesOpenTheRightRecordAndNeverWriteToTheLedger() {
        rule.tapTab("목표")
        rule.press("자동 점검")
        rule.waitUntil(10_000) {
            rule.onAllNodesWithText("중앙값 12,000원", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("환불과 평소보다 큰 결제").performScrollTo()
        rule.onNodeWithText("75,000원", substring = true).assertExists()
        rule.waitForIdle()
        if (System.getenv("LEAP_ACTION_SHOTS") == "1") {
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            val folder = File("build/action-shots").apply { mkdirs() }
            assertTrue(File(folder, "attention.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) })
        }
        rule.press("명세서 대조")
        rule.waitUntil(8_000) {
            rule.onAllNodesWithText("알림과 명세서 대조하기").fetchSemanticsNodes().isNotEmpty()
        }
        assertEquals(book, FollowUpStore.read(context))
    }
}
