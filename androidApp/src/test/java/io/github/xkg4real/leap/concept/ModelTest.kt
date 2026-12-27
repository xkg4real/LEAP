package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.automation.payeeMarks
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.Stage
import io.github.xkg4real.leap.followup.subscriptionServices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ModelTest {
    private val model = ConceptModel()

    @Test fun scenariosReproduceTheExpectedReviewQueue() {
        fun stages() = model.state.run { records.map { it.stage(today) } }
        assertEquals(LocalDate.of(2026, 12, 20), LocalDate.ofEpochDay(model.state.today))
        assertEquals(listOf(Stage.DUE, Stage.DUE), stages())
        model.reset(Scenario.NORMAL)
        assertEquals(listOf(Stage.UPCOMING), stages())
        model.reset(Scenario.CHARGED)
        assertEquals(listOf(Stage.CHARGED, Stage.UPCOMING), stages())
        model.reset(Scenario.FIRST)
        assertTrue(stages().isEmpty())
        assertTrue(model.state.expenses.isEmpty())
        assertNull(model.state.candidate)
        assertEquals(0, model.state.total)
    }

    @Test fun monthlyBreakdownUsesOnlyTrackedAmounts() {
        with(model.state) {
            assertEquals(96_000, total)
            assertEquals(57_000, paid)
            assertEquals(39_000, planned)
            assertEquals(27_000, subscriptions)
            assertEquals(69_000, bills)
            assertEquals(65_000, expenses.filter { it.fixed }.sumOf { it.previous })
            assertEquals("spotify", candidate?.id)
            assertFalse(expenses.any { it.id == "spotify" })
        }
        model.track()
        model.track()
        with(model.state) {
            assertNull(candidate)
            assertEquals(1, expenses.count { it.id == "spotify" })
            assertEquals(106_900, total)
            assertEquals(67_900, paid)
            assertEquals(39_000, planned)
            assertEquals(37_900, subscriptions)
            assertEquals(69_000, bills)
        }
    }

    @Test fun payeesShowPicturesInsteadOfUnlicensedLogos() {
        for (name in payeeMarks) assertNotNull(name, picture(name))
        assertNull("아이콘은 그림이 아니다", picture("receipt"))
        assertEquals(listOf(R.drawable.pay_ai, R.drawable.pay_ai, R.drawable.pay_video),
            listOf("chatgpt", "claude", "netflix").map { id -> picture(subscriptionServices.first { it.id == id }.mark) })
        assertEquals(R.drawable.ic_receipt, glyph("unknown"))
        // LEAP의 표시와 허락받은 로고만 앱에 들어간다. 로고를 넣을 때는 docs/brand-services.md에 근거를 적고 여기에 더한다.
        assertEquals(listOf("brand_figma", "brand_mark"), R.drawable::class.java.fields.map { it.name }.filter { it.startsWith("brand_") }.sorted())
    }

    @Test fun trackingAndIgnoringCanBeUndoneWithoutRevertingOtherWork() {
        val original = model.state
        model.track()
        model.setReminders(false)
        model.setDocument("신분증", true)
        val record = original.records.first().recordResult(Outcome.CHARGED, original.today)
        assertTrue(model.save(record))
        model.undoCandidate()
        with(model.state) {
            assertEquals(original.candidate, candidate)
            assertEquals(original.expenses, expenses)
            assertFalse(reminders)
            assertEquals(setOf("신분증"), documents)
            assertEquals(record, records.first())
        }

        model.ignore()
        model.track()
        assertNull(model.state.candidate)
        assertEquals(original.total, model.state.total)
        model.undoCandidate()
        val restored = model.state
        assertEquals(original.candidate, restored.candidate)
        model.undoCandidate()
        assertEquals(restored, model.state)
    }

    @Test fun changingScenarioDropsTheUndoHistoryAndKeepsOnlyTheme() {
        model.setMode(DisplayMode.DARK)
        model.track()
        model.setDocument("신청서", true)
        model.setApplied(true)
        model.setSource("문자", false)
        model.setReminders(false)
        model.reset(Scenario.FIRST)
        model.undoCandidate()
        val expected = ConceptModel().apply { reset(Scenario.FIRST) }.state
        assertEquals(expected.copy(mode = DisplayMode.DARK), model.state)
    }

    @Test fun settingsAreSimulatedAndDoNotDeleteExistingCandidates() {
        val original = model.state
        original.sources.forEach { model.setSource(it, false) }
        assertTrue(model.state.sources.isEmpty())
        assertEquals(original.candidate, model.state.candidate)
        model.setSource("문자", true)
        model.setDocument("신청서", true)
        model.setApplied(true)
        assertEquals(setOf("문자"), model.state.sources)
        assertTrue(model.state.applied)
        model.setApplied(false)
        model.setDocument("신청서", false)
        assertFalse(model.state.applied)
        assertTrue(model.state.documents.isEmpty())
        assertEquals(original.expenses, model.state.expenses)
    }

    @Test fun duplicateAndConflictingEditsAreRejectedWithoutOverwriting() {
        val initial = model.state
        val existing = initial.records.first()
        val duplicate = existing.copy(id = "second", remind = false)
        assertFalse(model.save(duplicate))
        assertEquals(initial, model.state)
        val different = duplicate.copy(dueDay = initial.today + 1)
        assertTrue(model.save(different))
        val inserted = model.state
        assertFalse(model.save(duplicate))
        assertEquals(inserted, model.state)
        model.delete(different.id)
        assertEquals(initial.records, model.state.records)
        assertTrue(model.state.log.first().contains("삭제"))
    }

    @Test fun statementReviewDoesNotInventPaymentsOrChangeTheMonthlyLedger() {
        val initial = model.state
        val original = initial.records.first()
        for (next in listOf(Outcome.NO_CHARGE, Outcome.CHARGED, Outcome.RESOLVED, Outcome.WAITING)) {
            val changed = model.state.records.first().recordResult(next, initial.today)
            assertTrue(model.save(changed))
            assertEquals(changed, model.state.records.first())
            assertEquals(initial.records.size, model.state.records.size)
            assertEquals(initial.expenses, model.state.expenses)
            assertEquals(initial.total, model.state.total)
        }
        assertEquals(original, model.state.records.first())
    }
}
