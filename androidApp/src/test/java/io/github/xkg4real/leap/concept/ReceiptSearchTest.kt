package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.SpendKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.automation.bankSources
import io.github.xkg4real.leap.automation.paymentSources
import io.github.xkg4real.leap.date.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class ReceiptSearchTest {
    private val today = LocalDate.of(2027, 1, 10)
    private var next = 0
    private fun pay(shop: String, amount: Long, day: String, source: String = "KB Pay", minute: Int = 600, cancelled: Boolean = false,
        merchant: String = SHOP, currency: Currency = Currency.KRW): Payment {
        val date = java.time.LocalDate.parse(day).toEpochDay()
        return Payment("p${next++}", merchant, amount, date, date * 86_400_000L + minute * 60_000L, cancelled, source = source,
            shop = shop.takeIf { merchant == SHOP }, currency = currency)
    }

    @Test fun theSumCountsOnePaymentOnceAndDropsCancellations() {
        val cafe = pay("(주)새봄카페 강남점", 4_500, "2027-01-05")
        val again = pay("(주)새봄카페 강남점", 4_500, "2027-01-05", source = "페이북", minute = 601)
        val mart = pay("푸른마트", 30_000, "2026-12-30")
        val back = pay("푸른마트", 30_000, "2027-01-02", cancelled = true)
        val gym = pay("한빛헬스장", 55_000, "2026-12-15")
        val dollars = pay("", 2_000, "2027-01-07", merchant = "chatgpt", currency = Currency.USD)
        val all = listOf(cafe, again, mart, back, gym, dollars)
        val item = Expense("custom-1", "헬스", 55_000, 15, fixed = true, service = "custom", merchant = "한빛헬스장")
        fun find(filter: ReceiptFilter) = all.search(filter, listOf(item.charge(today)), today).let { Triple(it.rows.size, it.count, it.sums) }

        assertEquals(Triple(6, 3, mapOf(Currency.KRW to 59_500L, Currency.USD to 2_000L)), find(ReceiptFilter()))
        assertEquals(Triple(2, 1, mapOf(Currency.KRW to 4_500L)), find(ReceiptFilter(name = "새봄 카페")))
        assertEquals(Triple(1, 1, mapOf(Currency.KRW to 4_500L)), find(ReceiptFilter(app = "페이북")))
        assertEquals(Triple(2, 0, emptyMap<Currency, Long>()), find(ReceiptFilter(name = "푸른마트")))
        assertEquals(Triple(4, 2, mapOf(Currency.KRW to 4_500L, Currency.USD to 2_000L)), find(ReceiptFilter(period = ReceiptPeriod.THIS_MONTH)))
        assertEquals(Triple(2, 1, mapOf(Currency.KRW to 55_000L)), find(ReceiptFilter(period = ReceiptPeriod.LAST_MONTH)))
        assertEquals(Triple(1, 1, mapOf(Currency.KRW to 55_000L)), find(ReceiptFilter(kind = SpendKind.FIXED)))
        assertEquals(Triple(1, 1, mapOf(Currency.USD to 2_000L)), find(ReceiptFilter(kind = SpendKind.SUBSCRIPTION)))
        assertEquals("외화는 원화 금액 조건과 비교하지 않는다", Triple(2, 1, mapOf(Currency.KRW to 4_500L)), find(ReceiptFilter(min = 1_000, max = 5_000)))
    }

    /** ‘앱 열기’가 새 앱에서도 동작하려면 매니페스트에 같은 패키지가 있어야 한다. */
    @Test fun everyPaymentAppCanBeOpenedAndNoOtherAppIsVisible() {
        val manifest = File("src/main/AndroidManifest.xml").readText().substringAfter("<queries>").substringBefore("</queries>")
        val listed = Regex("android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toList()
        assertEquals(paymentSources.keys.toList(), listed)
        assertEquals(emptySet<String>(), (bankSources.keys - paymentSources.keys).intersect(listed.toSet()))
    }
}
