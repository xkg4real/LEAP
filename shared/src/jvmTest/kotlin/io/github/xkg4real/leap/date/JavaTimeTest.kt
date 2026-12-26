package io.github.xkg4real.leap.date

import java.time.LocalDate as JavaDate
import java.time.YearMonth as JavaMonth
import java.time.temporal.ChronoUnit
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** 직접 만든 날짜 계산이 안드로이드가 쓰던 java.time과 하루도 어긋나지 않는지 확인한다. */
class JavaTimeTest {
    private val days = JavaDate.of(1, 1, 1).toEpochDay()..JavaDate.of(9999, 12, 31).toEpochDay()

    @Test fun everyDayFromYear1To9999Matches() {
        var java = JavaDate.ofEpochDay(days.first)
        for (day in days) {
            val ours = LocalDate.ofEpochDay(day)
            check(ours.year == java.year && ours.monthValue == java.monthValue && ours.dayOfMonth == java.dayOfMonth) { "$java: $ours" }
            check(LocalDate.of(java.year, java.monthValue, java.dayOfMonth).toEpochDay() == day) { "$java" }
            if (day < days.last) java = java.plusDays(1)
        }
    }

    @Test fun everyMonthMatches() {
        var java = JavaMonth.of(1, 1)
        while (java.year <= 9999) {
            val ours = YearMonth.of(java.year, java.monthValue)
            assertEquals(java.toString(), ours.toString())
            assertEquals(java.lengthOfMonth(), ours.lengthOfMonth())
            assertEquals(java.atEndOfMonth().toString(), ours.atEndOfMonth().toString())
            assertEquals(ours, YearMonth.parse(java.toString()))
            java = java.plusMonths(1)
        }
    }

    @Test fun arithmeticMatches() {
        val random = Random(1)
        val near = JavaDate.of(1990, 1, 1).toEpochDay()..JavaDate.of(2100, 12, 31).toEpochDay()
        repeat(200_000) {
            val (a, b) = List(2) { random.nextLong(near.first, near.last) }
            val months = random.nextLong(-600, 600)
            val java = JavaDate.ofEpochDay(a)
            val ours = LocalDate.ofEpochDay(a)
            assertEquals(java.plusMonths(months).toString(), ours.plusMonths(months).toString())
            assertEquals(java.minusMonths(months).toString(), ours.minusMonths(months).toString())
            assertEquals(java.withDayOfMonth(1).toString(), ours.withDayOfMonth(1).toString())
            val month = JavaMonth.from(java)
            assertEquals(month.plusMonths(months).toString(), YearMonth.from(ours).plusMonths(months).toString())
            assertEquals(ChronoUnit.MONTHS.between(month, JavaMonth.from(JavaDate.ofEpochDay(b))),
                YearMonth.from(ours).monthsUntil(YearMonth.from(LocalDate.ofEpochDay(b))))
        }
    }
}
