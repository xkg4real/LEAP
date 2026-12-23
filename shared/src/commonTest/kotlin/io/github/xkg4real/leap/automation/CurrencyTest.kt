package io.github.xkg4real.leap.automation

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CurrencyTest {
    @Test fun amountsKeepEveryDigit() {
        assertEquals("0원", Currency.KRW.format(0))
        assertEquals("999원", Currency.KRW.format(999))
        assertEquals("3,000,000,000원", Currency.KRW.format(3_000_000_000))
        assertEquals("-1,500원", Currency.KRW.format(-1_500))
        assertEquals("USD 0.05", Currency.USD.format(5))
        assertEquals("USD 1,234.50", Currency.USD.format(123_450))
        assertEquals("USD -20.00", Currency.USD.format(-2_000))
        assertEquals("JPY 1,490", Currency.JPY.format(1_490))
    }

    @Test fun typedAmountsAreNeverRounded() {
        assertEquals(2_000, Currency.USD.parse("20"))
        assertEquals(2_050, Currency.USD.parse("20.5"))
        assertEquals(123_456, Currency.USD.parse(" 1,234.56 "))
        assertEquals(13_500, Currency.KRW.parse("13500"))
        for (bad in listOf("", ".", "20.", ".5", "20.123", "-20", "1,23", "2O", "99999999999999")) assertNull(Currency.USD.parse(bad), bad)
        assertNull(Currency.KRW.parse("13500.5"))
        assertNull(Currency.JPY.parse("10.00"))
        for (currency in Currency.entries) for (amount in listOf(1L, 99L, 100L, 123_456L)) {
            assertEquals(amount, currency.parse(currency.plain(amount)))
        }
    }

    @Test fun totalsKeepCurrenciesApart() {
        val items = listOf(Currency.USD to 2_000L, Currency.KRW to 29_900L, Currency.USD to 1_199L)
        assertEquals("29,900원 + USD 31.99", items.sumByCurrency({ it.first }, { it.second }).text())
        assertEquals("USD 31.99", mapOf(Currency.USD to 3_199L, Currency.KRW to 0L).text())
        assertEquals("0원", emptyMap<Currency, Long>().text())
    }
}
