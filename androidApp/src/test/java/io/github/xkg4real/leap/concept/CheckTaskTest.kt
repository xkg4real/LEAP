package io.github.xkg4real.leap.concept

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class CheckTaskTest {
    private val jan = LocalDate.of(2028, 1, 31).toEpochDay()
    private val feb = LocalDate.of(2028, 2, 29).toEpochDay()
    private val mar = LocalDate.of(2028, 3, 31).toEpochDay()
    private val task = CheckTask("task", "가족 여행 점검", jan)

    @Test fun oneTimeRequiresExplicitConfirmationAndRepeatedTapIsIdempotent() {
        assertSame(task, task.complete(jan - 1))
        assertEquals(jan, task.nextDue(feb))
        assertFalse(task.done)
        val checked = task.complete(jan + 2)
        assertTrue(checked.done)
        assertEquals(listOf(jan + 2), checked.completedDays)
        assertSame(checked, checked.complete(mar))
    }

    @Test fun monthlyKeepsAnchorAndDoesNotInventMissedCompletions() {
        val recurring = task.copy(monthly = true)
        assertEquals(jan, recurring.nextDue(jan - 1))
        assertEquals(jan, recurring.nextDue(feb - 1))
        assertEquals(feb, recurring.nextDue(mar - 1))
        assertEquals(mar, recurring.nextDue(mar))
        val late = recurring.complete(feb + 1)
        assertEquals(mar, late.dueDay)
        assertEquals(listOf(feb + 1), late.completedDays)
        assertSame(late, late.complete(feb + 1))
        assertSame(late, late.complete(jan))
        val first = recurring.complete(jan)
        assertEquals(feb, first.dueDay)
        assertEquals(mar, first.complete(feb).dueDay)
        assertEquals(31, first.anchorDay)
        assertFalse(first.done)
        val single = first.copy(monthly = false)
        assertFalse(single.done)
        assertTrue(single.complete(feb).done)
    }

    @Test fun invalidNamesOrRecurrenceAreRejectedBeforePersistence() {
        for (title in listOf(" ", "여행\n계획", "계좌번호", "인증 ３４５６", "a@b.co", "저축 123456", "가".repeat(33))) {
            assertThrows(IllegalArgumentException::class.java) { task.copy(title = title) }
        }
        assertThrows(IllegalArgumentException::class.java) { task.copy(anchorDay = 32) }
        assertThrows(IllegalArgumentException::class.java) { task.copy(monthly = true, anchorDay = 12) }
        assertThrows(IllegalArgumentException::class.java) { task.copy(completedDays = listOf(jan, jan)) }
    }
}
