package io.github.xkg4real.leap.concept

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import io.github.xkg4real.leap.date.YearMonth
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class FinancialDocumentTest {
    @Test fun onlyRecognizedTotalsAndOneMonthRemain() {
        val result = documentAmounts("""
            2026년 4월 거래명세서
            개인 이름 0123456789
            입금 합계 : 3,000,000 원
            총 출금액 1,243,000원
            거래후 잔액 882,000원
            결제금액 5,000원
        """.trimIndent())
        assertEquals(DocumentAmounts(3_000_000, 1_243_000, null, YearMonth.of(2026, 4)), result)
        assertFalse(result.toString().contains("0123456789"))
        assertFalse(result.toString().contains("이름"))
    }

    @Test fun receiptIsNotAMonthlyTotal() {
        val result = documentAmounts("카드번호 1234-****\n합 계 금 액 12,350 원\n승인번호 2312")
        assertEquals(DocumentAmounts(purchase = 12_350), result)
        assertFalse(result.monthly)
        assertEquals(result, documentAmounts("결제금액\n12,350원"))
        assertFalse(documentAmounts("결제금액\n12350").found)
        assertEquals(result, documentAmounts("결제금액 12350원\n결제금액 12350원"))
    }

    @Test fun ambiguousInvalidAndReversedAmountsNeedManualReview() {
        for (text in listOf(
            "계좌 123456789\n잔액 5,000,000원", "승인취소\n결제금액 3,000원", "합계 999\n합계 998",
            "승인금액 4,20원", "결제금액 1234567890123", "합계 352.01", "총액 103\nUSD",
            "2025-01\n입금 합계 1,000원\n2025-02\n총출금 10,000원",
        )) assertFalse(documentAmounts(text).found)
        assertThrows(IllegalArgumentException::class.java) { documentAmounts("x".repeat(60_001)) }
    }

    @Test fun boundedImageDecoderAndNonContentUris() {
        val original = Bitmap.createBitmap(3000, 300, Bitmap.Config.ARGB_8888)
        val stream = ByteArrayOutputStream()
        assertTrue(original.compress(Bitmap.CompressFormat.PNG, 100, stream))
        val image = decodeDocumentImage(stream.toByteArray().inputStream())
        assertTrue(image.width in 1..2000 && image.height in 1..2000)
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentImage(ByteArray(DOCUMENT_BYTES + 1).inputStream()) }
        assertThrows(IllegalArgumentException::class.java) { decodeDocumentImage("not a picture".byteInputStream()) }
        for (pdf in listOf(true, false)) assertThrows(IllegalArgumentException::class.java) {
            readFinancialDocument(RuntimeEnvironment.getApplication(), Uri.parse("file:///private/sample.pdf"), pdf)
        }
    }
}
