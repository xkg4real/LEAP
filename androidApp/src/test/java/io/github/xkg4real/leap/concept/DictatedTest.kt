package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Recorded
import org.junit.Assert.*
import org.junit.Test

/** 읽은 말을 저장하는 규칙은 `shared`의 LedgerEntriesTest가 확인한다. */
class DictatedTest {
    private fun new(name: String) = Entry.Charge(null, CUSTOM_SERVICE, name, amount = 9_900, day = 3)

    @Test fun undoWorksOnlyUntilSomethingElseChanges() {
        val vm = ConceptModel()
        val before = vm.state
        fun record(entry: Entry): Recorded { var out: Recorded? = null; vm.record(listOf(entry)) { out = it }; return out!! }
        fun undo(done: Recorded): Boolean { var out: Boolean? = null; (done as Recorded.Done).undo { out = it }; return out!! }
        val first = record(new("헬스장"))
        assertEquals(before.expenses.size + 1, vm.state.expenses.size)
        assertTrue(undo(first))
        assertEquals(before.expenses, vm.state.expenses)
        val second = record(new("헬스장"))
        record(new("신문"))
        assertFalse("나중에 적은 기록을 지우지 않는다", undo(second))
        assertEquals(before.expenses.size + 2, vm.state.expenses.size)
        val same = vm.state
        assertTrue((record(new("신문")) as Recorded.Failed).reason.contains("같은 이름"))
        assertEquals(same.expenses, vm.state.expenses)
    }
}
