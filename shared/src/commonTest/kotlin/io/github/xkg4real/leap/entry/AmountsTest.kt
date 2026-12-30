package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AmountsTest {
    @Test
    fun pastedAmountsLoseOnlyTheirDecoration() {
        for (text in listOf("3,000,000 원", " ₩3,000,000", "3 000 000원", "3000000")) assertEquals("3000000", typedAmount(text))
        // 읽을 수 없는 글자는 남겨서 잘못 적었다고 알린다.
        assertEquals("300만", typedAmount("300만원"))
        assertEquals("", typedAmount(" 원"))
    }

    @Test
    fun commasGoIntoTheLeadingDigitsOnly() {
        assertEquals(listOf("", "0", "999", "1,000", "12,345", "1,234,567", "1,234,567.5", "12.3456", "abc", "1,000만"),
            listOf("", "0", "999", "1000", "12345", "1234567", "1234567.5", "12.3456", "abc", "1000만").map(::groupedAmount))
    }

    @Test
    fun largeAmountsAreReadOutInWords() {
        assertNull(amountReading(null))
        assertNull(amountReading(9_999))
        assertEquals("300만 원", amountReading(3_000_000))
    }

    @Test
    fun chipsNameWhatTheyAdd() {
        assertEquals(listOf("+1천", "+1만", "+1,000만", "+1억"), wonChips(listOf(1_000, 10_000, 10_000_000, 100_000_000)).map { it.label })
        assertEquals("1만 원 더하기", wonChips(listOf(10_000)).single().spoken)
        assertEquals(listOf(1_000L, 5_000L, 10_000L), Currency.KRW.chips(housing = false).map { it.size })
        assertEquals(listOf("+1만", "+5만", "+10만"), Currency.KRW.chips(housing = true).map { it.label })
        assertEquals(listOf("+1", "+5", "+10"), Currency.USD.chips(housing = false).map { it.label })
        assertEquals("1 미국 달러 더하기", Currency.USD.chips(housing = true).first().spoken)
        assertEquals(listOf("+100", "+500", "+1000"), Currency.JPY.chips(housing = false).map { it.label })
    }

    @Test
    fun addingStartsFromWhatIsTyped() {
        assertEquals("13000", Currency.KRW.added("3000", 10_000))
        assertEquals("10000", Currency.KRW.added("", 10_000))
        assertEquals("10000", Currency.KRW.added("300만", 10_000))
        assertEquals("21.50", Currency.USD.added("20.5", 100))
        assertEquals("600", Currency.JPY.added("100", 500))
    }

    @Test
    fun termsCountFromThePickedDayOrToday() {
        val today = LocalDate.of(2026, 12, 29).toEpochDay()
        assertEquals(listOf("+1개월", "+6개월", "+1년", "+5년"), termChips(listOf(1, 6, 12, 60)).map { it.label })
        assertEquals("1년 뒤로", termChips(listOf(12)).single().spoken)
        assertEquals(LocalDate.of(2027, 1, 29).toEpochDay(), later(null, today, 1))
        assertEquals(LocalDate.of(2027, 2, 28).toEpochDay(), later(LocalDate.of(2027, 1, 31).toEpochDay(), today, 1))
    }
}
