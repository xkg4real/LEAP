package io.github.xkg4real.leap.concept

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.util.AtomicFile
import androidx.compose.ui.graphics.asAndroidBitmap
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
import java.io.ByteArrayInputStream
import java.io.File
import java.nio.charset.Charset

class StatementEncodingTest {
    @Test fun bundledSampleShowsDuplicateRefundAndCashFlowAfterExclusions() {
        val report = requireNotNull(javaClass.getResourceAsStream("/leap-statement-sample.csv")).use { readStatement(it) }
        val march = report.months.first()
        assertEquals(3, report.months.size)
        assertEquals(1, report.reversals)
        assertEquals(0, report.skipped)
        assertEquals(1, march.duplicates)
        assertEquals(3_000_000L, march.unique.income)
        assertEquals(2_000_000L, march.unique.spending)
        assertEquals(2_050_000L, march.all.spending)
        assertEquals(700_000L, march.unique.categories["식비·카페"])
        assertEquals(1_300_000L, march.unique.categories["금융·이체"])
    }

    @Test fun utf8AndWindows949ProduceIdenticalResults() {
        val csv = "거래일,입금액,출금액,거래처\n20261003,,8500,계산대"
        val expected = parseStatement(csv)
        assertEquals(expected, readStatement(("\uFEFF" + csv).byteInputStream()))
        assertEquals(expected, readStatement(csv.byteInputStream(Charset.forName("x-windows-949"))))
    }

    @Test fun malformedBomAndOverlongStreamsDoNotProducePartialResults() {
        val valid = "\uFEFF거래일,입금액,출금액\n20261003,,8500\n".toByteArray()
        for (suffix in listOf(byteArrayOf(0x80.toByte()), ByteArray(STATEMENT_LIMIT) { 32 })) {
            assertThrows(Exception::class.java) { readStatement(ByteArrayInputStream(valid + suffix)) }
        }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StatementScreenTest {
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
        tap("CSV 파일 고르기")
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

    @Test fun reviewThenPassOnlySelectedTotalsWithoutChangingLedger() {
        val model = ViewModelProvider(rule.activity)[ConceptModel::class.java]
        val nav = ViewModelProvider(rule.activity)[Navigation::class.java]
        rule.waitUntil(8_000) { rule.waitForIdle(); !model.loading && !model.state.demo }
        rule.runOnIdle { nav.push(Page.STATEMENT, "", null) }
        await("CSV 파일 고르기")
        pick(Uri.parse("file:///private/statement.csv"))
        await("내역을 읽지 못했어요")
        val csv = """
            거래일,입금,출금,계좌번호
            20260401,,1000,12345678901234
            20260305,3000000,,12345678901234
            20260306,,7500,12345678901234
            20260306,,7500,12345678901234
        """.trimIndent()
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { csv.byteInputStream() }
        pick(uri)
        await("2026년 4월")
        tap("이전 내역")
        await("2026년 3월")
        rule.onNodeWithText("12345678901234", substring = true).assertDoesNotExist()
        await("7,500원")
        tap("같은 행도 모두 포함")
        await("15,000원")
        if (System.getenv("LEAP_ACTION_SHOTS") == "1") {
            val image = rule.onRoot().captureToImage().asAndroidBitmap()
            val folder = File("build/action-shots").apply { mkdirs() }
            assertTrue(File(folder, "statement.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) })
        }
        rule.runOnIdle {
            assertEquals(Page.STATEMENT, nav.current.page)
            assertNull(nav.current.draft.statementMonth)
        }
        tap("선택한 달로 예측하기")
        rule.runOnIdle {
            assertEquals(Page.FORECAST, nav.current.page)
            assertEquals("2026-03", nav.current.draft.statementMonth)
            assertEquals(3_000_000L, nav.current.draft.statementIncome)
            assertEquals(15_000L, nav.current.draft.statementSpending)
        }
        await("총출금에서 제외할 금액")
        rule.onNodeWithTag("forecastExclude").performTextReplacement("5000")
        tap("차액 10,000원을 생활비로 사용")
        await("입력 10,000원")
        assertEquals(ledger, FollowUpStore.read(app))
    }
}
