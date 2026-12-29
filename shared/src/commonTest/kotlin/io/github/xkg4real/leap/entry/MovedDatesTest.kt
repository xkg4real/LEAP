package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class MovedDatesTest {
    private val today = LocalDate.of(2026, 12, 27).toEpochDay()
    private val paid = LocalDate.of(2026, 12, 26).toEpochDay()
    private val monthly = Expense("a", "새봄클래스", 17_000, 5)
    private val yearly = monthly.copy(every = 12, first = LocalDate.of(2026, 3, 5).toEpochDay())

    @Test
    fun onlyADifferentCycleMovesTheDates() {
        val moved = assertNotNull(MovedDates.of(monthly, 12, paid, today))
        assertEquals(listOf(PaidDates("5", null), PaidDates("26", paid), PaidDates("26", paid)), listOf(moved.written, moved.read, moved.filled))
        assertEquals(PaidDates("", null), MovedDates.of(monthly, 12, null, today)?.read)
        // 처음 결제일이 아니라 화면에 보여 주는 다음 결제일이다.
        assertEquals(PaidDates("5", LocalDate.of(2027, 3, 5).toEpochDay()), MovedDates.of(yearly, 1, paid, today)?.written)
        assertNull(MovedDates.of(monthly, null, paid, today))
        assertNull(MovedDates.of(monthly, 1, paid, today))
        assertNull(MovedDates.of(monthly.copy(amount = 0), 12, paid, today), "따로 내지 않던 구독")
        assertNull(MovedDates.of(yearly.copy(first = today + 5, trial = true, day = 1), 1, paid, today), "무료 체험 중")
    }

    @Test
    fun goingBackKeepsWhatTheUserChose() {
        // 글에 날짜가 없어 직접 고른 날은 매월로 되돌려도 남는다.
        val picked = LocalDate.of(2026, 12, 20).toEpochDay()
        val undated = assertNotNull(MovedDates.of(monthly, 12, null, today))
        assertEquals(PaidDates("5", null), undated.pay(1, PaidDates("", null)).now)
        assertEquals("20", undated.pay(1, PaidDates("", picked)).now.day)
        // 매월로 되돌린 뒤 글의 날짜와 같은 날로 고쳤으면, 주기를 다시 눌러도 그대로다.
        val back = assertNotNull(MovedDates.of(monthly, 12, paid, today)).pay(1, PaidDates("26", paid))
        assertEquals("5", back.now.day)
        val fixed = back.now.copy(day = "26")
        assertEquals("26", back.moved.pay(1, fixed).now.day)
        assertEquals("26", back.moved.pay(12, fixed).let { it.moved.pay(1, it.now) }.now.day)
    }

    /** 주기와 날짜를 어떤 순서로 바꿔도, 보이는 날은 마지막에 직접 고친 날이거나 그 주기에 맞는 날이다. */
    @Test
    fun everyOrderOfChangesShowsTheRightDay() {
        for (item in listOf(monthly, yearly)) for (day in listOf(paid, null)) for (order in 0 until 4096) {
            val read = if (item.every == 1) 12 else 1
            var moved = assertNotNull(MovedDates.of(item, read, day, today))
            var cycle = read
            var now = moved.filled
            var typed: String? = null
            var chosen: Long? = null
            repeat(6) { step ->
                when (val move = order shr (step * 2) and 3) {
                    3 -> if (cycle == 1) {
                        typed = "${10 + step}"
                        now = now.copy(day = "${10 + step}")
                    } else {
                        chosen = paid + 40 + step
                        now = now.copy(next = chosen)
                    }
                    else -> {
                        cycle = listOf(1, 6, 12)[move]
                        moved.pay(cycle, now).let {
                            now = it.now
                            moved = it.moved
                        }
                    }
                }
                val to = if (cycle == item.every) moved.written else moved.read
                val name = "${item.every}개월, $day, $order, ${step + 1}번째"
                if (cycle == 1) assertEquals(typed ?: chosen?.let { "${LocalDate.ofEpochDay(it).dayOfMonth}" } ?: to.day, now.day, name)
                else assertEquals(chosen ?: to.next, now.next, name)
            }
        }
    }
}
