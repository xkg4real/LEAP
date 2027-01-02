package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Recorded
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.followup.BillingChannel
import org.junit.Assert.*
import org.junit.Test

/** 읽은 말을 저장하는 규칙은 `shared`의 LedgerEntriesTest가 확인한다. */
class DictatedTest {
    private fun new(name: String) = Entry.Charge(null, CUSTOM_SERVICE, name, amount = 9_900, day = 3)

    @Test fun theCancellationFormKeepsBothDatesFromTheCard() {
        val vm = ConceptModel()
        val nav = Navigation()
        val page = Concept(vm, nav.current, nav, false, null) {}
        val entry = Entry.Stop("netflix", BillingChannel.WEB, vm.state.today - 1, vm.state.today + 6)
        page.edit(entry) { _, _ -> }
        val form = checkNotNull(nav.current.draft.stop)
        assertEquals(entry.requested, form.requested.value)
        assertEquals(entry.due, form.due.value)
        assertTrue(form.steps.handed)
    }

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

    /** 비서의 제안은 확인 한 번에 모두 저장되고 되돌리기 한 번에 모두 돌아온다. */
    @Test fun aProposalIsSavedAndTakenBackAtOnce() {
        val vm = ConceptModel()
        val before = vm.state
        fun record(vararg entries: Entry): Recorded { var out: Recorded? = null; vm.record(entries.toList()) { out = it }; return out!! }
        val old = before.expenses.first()
        val proposal = arrayOf(
            Entry.Remove(Shelf.CHARGE, before.expenses.last().id, before), new("헬스장"),
            Entry.Charge(old.id, old.service, old.name, old.label, old.fixed, old.amount + 1_000, basis = before),
            Entry.Plan(null, BankKind.SAVINGS, "노트북 적금", 200_000, 5, key = "new1"),
            Entry.Goal("노트북", 1_200_000, before.currentMonth.plusMonths(5), setOf("new1")),
            Entry.Task(null, "명세서 확인", before.today + 9, false),
        )
        val saved = record(*proposal) as Recorded.Done
        assertEquals(before.expenses.size, vm.state.expenses.size)
        assertEquals(setOf(vm.state.bankPlans.single { it.label == "노트북 적금" }.id), vm.state.goals.single { it.title == "노트북" }.planIds)
        assertEquals(before.tasks.size + 1, vm.state.tasks.size)
        var undone: Boolean? = null
        saved.undo { undone = it }
        assertEquals(true, undone)
        assertEquals(listOf(before.expenses, before.bankPlans, before.goals, before.tasks), vm.state.run { listOf(expenses, bankPlans, goals, tasks) })
        // 묻는 사이에 고칠 기록이 바뀌었으면 하나도 저장하지 않는다.
        record(Entry.Charge(old.id, old.service, old.name, old.label, old.fixed, old.amount + 500))
        val now = vm.state
        assertTrue("바뀌었어요" in (record(*proposal) as Recorded.Failed).reason)
        assertEquals(now.expenses to now.goals, vm.state.expenses to vm.state.goals)
    }
}
