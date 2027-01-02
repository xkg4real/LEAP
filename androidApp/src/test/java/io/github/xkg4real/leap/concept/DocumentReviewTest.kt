package io.github.xkg4real.leap.concept

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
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
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DocumentReviewTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val ledger = Ledger(emptyList(), listOf(Expense("movie", "영화 구독", 13_500, 5)))
    private val uri = Uri.parse("content://io.github.xkg4real.files/document/statement")
    @get:Rule(order = 0) val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(app, ledger)
        }
        override fun after() {
            try {
                AtomicFile(File(app.noBackupFilesDir, "follow-ups.v1")).delete()
            } finally {
                TestKeys.unregister()
            }
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private fun tap(text: String) {
        val node = rule.onNode(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.assertIsEnabled().performClick()
        rule.waitForIdle()
    }

    private fun pick(place: Uri) {
        tap("영수증·화면 이미지 고르기")
        val shadow = shadowOf(rule.activity)
        val request = requireNotNull(shadow.nextStartedActivityForResult)
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, request.intent.action)
        rule.runOnUiThread { shadow.receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(place)) }
        rule.waitForIdle()
    }

    private fun await(text: String) {
        rule.waitUntil(8_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }

    private fun openReceipt(): Navigation {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        val nav = ViewModelProvider(rule.activity)[Navigation::class.java]
        rule.waitUntil(8_000) { rule.waitForIdle(); !model.loading && !model.state.demo }
        rule.runOnIdle { nav.push(Page.STATEMENT, "", null) }
        await("영수증·화면 이미지 고르기")
        val image = Bitmap.createBitmap(680, 320, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image)
        canvas.drawColor(Color.WHITE)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 46f; color = Color.BLACK }
        canvas.drawText("LEAP TEST", 48f, 82f, pen)
        canvas.drawText("12,900 KRW", 48f, 208f, pen)
        val output = ByteArrayOutputStream()
        assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, output))
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { output.toByteArray().inputStream() }
        pick(uri)
        await("원본과 대조해 주세요")
        assertEquals(ledger, FollowUpStore.read(app))
        return nav
    }

    @Test fun reviewAndCorrectOnePurchaseBeforeComparing() {
        val nav = openReceipt()
        rule.onNodeWithTag("documentPurchase").performTextReplacement("12900")
        rule.waitForIdle()
        if (System.getenv("LEAP_ACTION_SHOTS") == "1") {
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            val folder = File("build/action-shots").apply { mkdirs() }
            assertTrue(File(folder, "document.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) })
        }
        rule.runOnIdle { assertEquals(Page.STATEMENT, nav.current.page) }
        tap("확인한 금액으로 구매 시점 비교")
        rule.runOnIdle {
            assertEquals(Page.PURCHASE, nav.current.page)
            assertEquals(12_900L, nav.current.draft.purchaseAmount)
            assertNull(nav.current.draft.statementSpending)
        }
        assertEquals(ledger, FollowUpStore.read(app))
    }

    @Test fun switchingToMonthlyTotalsNeverReusesTheReceipt() {
        val nav = openReceipt()
        rule.onNodeWithTag("documentPurchase").performTextReplacement("12900")
        tap("월별 합계")
        rule.onNodeWithTag("documentMonth").performTextReplacement("202613")
        rule.onNodeWithTag("documentSpending").performTextReplacement("784000")
        rule.onNodeWithText("확인한 합계로 예측하기").assertIsNotEnabled()
        rule.onNodeWithTag("documentMonth").performTextReplacement("202604")
        tap("확인한 합계로 예측하기")
        rule.runOnIdle {
            assertEquals(Page.FORECAST, nav.current.page)
            assertEquals("2026-04", nav.current.draft.statementMonth)
            assertEquals(784_000L, nav.current.draft.statementSpending)
            assertNull(nav.current.draft.purchaseAmount)
            assertNull(nav.current.draft.statementIncome)
        }
        assertEquals(ledger, FollowUpStore.read(app))
    }
}
