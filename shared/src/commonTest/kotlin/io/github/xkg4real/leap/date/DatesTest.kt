package io.github.xkg4real.leap.date

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 안드로이드와 아이폰에서 함께 돈다. java.time과의 전수 비교는 JavaTimeTest에 있다. */
class DatesTest {
    @Test fun daysAndDatesConvertBothWays() {
        assertEquals("1970-01-01", LocalDate.ofEpochDay(0).toString())
        assertEquals("1969-12-31", LocalDate.ofEpochDay(-1).toString())
        assertEquals(20_807L, LocalDate.of(2026, 12, 20).toEpochDay())
        for ((year, month, day) in listOf(Triple(1, 1, 1), Triple(1600, 2, 29), Triple(1900, 2, 28), Triple(2000, 2, 29), Triple(2026, 12, 31), Triple(9999, 12, 31))) {
            val date = LocalDate.of(year, month, day)
            assertEquals(Triple(year, month, day), LocalDate.ofEpochDay(date.toEpochDay()).run { Triple(this.year, monthValue, dayOfMonth) })
        }
    }

    @Test fun monthArithmeticStopsAtTheLastDayOfAShortMonth() {
        assertEquals(LocalDate.of(2027, 2, 28), LocalDate.of(2026, 12, 31).plusMonths(2))
        assertEquals(LocalDate.of(2028, 2, 29), LocalDate.of(2028, 3, 31).minusMonths(1))
        assertEquals(LocalDate.of(2026, 12, 31), LocalDate.of(2027, 1, 1).minusDays(1))
        assertEquals("2027-01", YearMonth.of(2026, 12).plusMonths(1).toString())
        assertEquals(-13L, YearMonth.of(2027, 1).monthsUntil(YearMonth.of(2025, 12)))
        assertEquals(YearMonth.of(2026, 9), YearMonth.parse("2026-09"))
        assertTrue(YearMonth.of(2026, 9) < YearMonth.of(2026, 10) && LocalDate.of(2026, 9, 30) < LocalDate.of(2026, 10, 1))
    }

    // 저장 파일이 깨졌을 때 엉뚱한 날짜로 계산을 이어 가지 않는다.
    @Test fun impossibleValuesAreRejected() {
        for (bad in listOf<() -> Any>({ LocalDate.ofEpochDay(Long.MAX_VALUE) }, { LocalDate.ofEpochDay(Long.MIN_VALUE) }, { LocalDate.of(2026, 2, 29) },
            { LocalDate.of(2026, 13, 1) }, { LocalDate.of(9999, 12, 31).plusDays(1) }, { YearMonth.of(0, 12) }, { YearMonth.of(1, 1).minusMonths(1) },
            { YearMonth.of(2026, 1).plusMonths(Long.MAX_VALUE) }, { YearMonth.of(2026, 1).plusMonths(Long.MIN_VALUE) },
            { YearMonth.parse("2026-13") }, { YearMonth.parse("2026-1") }, { YearMonth.parse(" 2026-01") }, { YearMonth.parse("") })) {
            assertFailsWith<IllegalArgumentException> { bad() }
        }
    }
}
