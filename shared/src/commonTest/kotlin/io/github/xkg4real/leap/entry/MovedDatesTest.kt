package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.fail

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
        // 새로 적는 항목과 따로 내지 않던 구독에는 되돌릴 결제일이 없다. 형식만 맞춘 1일을 결제일로 쓰지 않는다.
        assertEquals(MovedDates.fresh(12, paid), MovedDates.of(monthly.copy(amount = 0, day = 1), 12, paid, today))
        assertEquals(PaidDates("26", paid), MovedDates.fresh(12, paid).written)
        assertEquals(PaidDates("", null), MovedDates.fresh(null, null).filled)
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
        // 새로 적을 때도 직접 고친 날이 남는다. 글에 주기가 없어도 같다.
        assertEquals("20", MovedDates.fresh(12, paid).pay(1, PaidDates("26", picked)).now.day)
        val changed = MovedDates.fresh(null, paid).pay(12, PaidDates("26", paid))
        assertEquals("20", changed.moved.pay(1, changed.now.copy(next = picked)).now.day)
    }

    /** 주기와 날짜를 어떤 순서로 바꿔도, 보이는 날은 마지막에 직접 고친 날이거나 그 주기에 맞는 날이다. */
    @Test
    fun everyOrderOfChangesShowsTheRightDay() {
        val starts = listOf(paid, null).flatMap { day ->
            listOf(MovedDates.of(monthly, 12, day, today) to 12, MovedDates.of(yearly, 1, day, today) to 1,
                MovedDates.fresh(12, day) to 12, MovedDates.fresh(null, day) to 1)
        }
        for ((made, read) in starts) for (order in 0 until 6 * 6 * 6 * 6 * 6) {
            val start = assertNotNull(made)
            var moved = start
            var cycle = read
            var now = start.filled
            // 직접 고친 날. 주기를 바꾸기 전에 보이던 날로 되돌렸으면 고친 것이 아니다.
            var day: String? = null
            var next: Long? = null
            var rest = order
            var seen = now
            repeat(5) { step ->
                val move = rest % 6
                rest /= 6
                if (move < 3) {
                    if (now.day != seen.day) day = now.day
                    if (now.next != seen.next) {
                        next = now.next
                        day = next?.let { "${LocalDate.ofEpochDay(it).dayOfMonth}" }
                    }
                    cycle = listOf(1, 6, 12)[move]
                    moved.pay(cycle, now).let {
                        now = it.now
                        moved = it.moved
                    }
                    seen = now
                    val to = if (cycle == start.every) start.written else start.read
                    if (if (cycle == 1) now.day != (day ?: to.day) else now.next != (next ?: to.next)) fail("$start, $order, ${step + 1}번째: $now")
                } else {
                    // 새 날, 글의 날, 적어 둔 날을 고른다. 달력에서는 날짜를 비울 수 없다.
                    now = if (cycle == 1) now.copy(day = listOf("${10 + step}", start.read.day, start.written.day)[move - 3])
                        else now.copy(next = listOf(paid + 40 + step, start.read.next, start.written.next)[move - 3] ?: now.next)
                }
            }
        }
    }
}
