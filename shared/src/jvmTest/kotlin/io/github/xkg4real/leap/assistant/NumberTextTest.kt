package io.github.xkg4real.leap.assistant

import java.math.BigDecimal
import java.math.RoundingMode
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

/** 답에 적는 금액, 비율, 날짜가 안드로이드가 쓰던 자바 형식과 글자까지 같은지 확인한다. */
class NumberTextTest {
    private val random = Random(1)

    @Test fun amountsMatchTheKoreanNumberFormat() {
        val format = NumberFormat.getIntegerInstance(Locale.KOREA)
        val picked = (0..18).flatMap { digits -> List(500) { random.nextLong(1, 10) * generateSequence(1L) { it * 10 }.elementAt(digits).coerceAtMost(Long.MAX_VALUE / 9) - random.nextLong(0, 3) } }
        for (value in picked + listOf(0L, 999L, 1_000L, Long.MAX_VALUE)) for (signed in listOf(value, -value)) assertEquals(format.format(signed) + "원", won(signed))
    }

    @Test fun percentagesRoundHalfUp() {
        fun java(part: Long, whole: Long) = BigDecimal.valueOf(part).movePointRight(2)
            .divide(BigDecimal.valueOf(whole), 1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString()
        for (whole in 1L..400) for (part in 0L..1_200) assertEquals(java(part, whole), percentOf(part, whole))
        repeat(200_000) {
            val part = random.nextLong(0, 1_000_000_000_000)
            val whole = random.nextLong(1, 1_000_000_000_000)
            assertEquals(java(part, whole), percentOf(part, whole))
        }
    }

    @Test fun datesMatchTheKoreanPattern() {
        val format = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN)
        for (day in LocalDate.of(1990, 1, 1).toEpochDay()..LocalDate.of(2100, 12, 31).toEpochDay()) assertEquals(LocalDate.ofEpochDay(day).format(format), date(day))
    }
}
