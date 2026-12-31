package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CheckMonthTest {
    private val january = LocalDate.of(2027, 1, 1)

    @Test fun permitsUnqualifiedAndCurrentChecks() {
        for (whenSaid in listOf("", "오늘", "이번 달", "이번달", "이달", "올해", "올해 1월에", "27년 01월",
            "2027년 1월 1일", "2027-01-01", "매월 11일", "매달 12일", "1개월짜리")) {
            assertFalse(outsideCheckMonth("$whenSaid 여행 적금 넣었어", january), whenSaid)
        }
    }

    @Test fun rejectsAnotherMonthOrYearEvenWhenTheMonthNumberMatches() {
        for (whenSaid in listOf("지난달", "지난 달에", "저번 달", "다음달", "다음 달 1일", "담달", "전월",
            "한 달 전", "작년", "지난해 1월에", "내년 1월", "26년 1월", "2026년 01월", "2026.12.31", "2027-02-01",
            "올해 십일월", "이번 달이랑 지난달", "1월과 11월")) {
            assertTrue(outsideCheckMonth("$whenSaid 여행 적금 넣었어", january), whenSaid)
        }
    }

    @Test fun checksTheEntireNumberForEachMonth() {
        for (current in 1..12) {
            val today = LocalDate.of(2026, current, 20)
            for (month in 1..12) {
                val text = "${month}월에 여행 적금 넣었어"
                assertEquals(month != current, outsideCheckMonth(text, today), "$today, $text")
            }
        }
    }

    @Test fun resolvesRelativeDaysAtMonthAndYearBoundaries() {
        assertTrue(outsideCheckMonth("어제 적금 넣었어", january))
        assertFalse(outsideCheckMonth("어제 적금 넣었어", january.plusDays(1)))
        assertTrue(outsideCheckMonth("내일 월급 입금 확인", january.plusDays(-1)))
        assertFalse(outsideCheckMonth("내일 월급 입금 확인", january))
    }
}
