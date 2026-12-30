package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.automation.payeeMarks
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.Stage
import io.github.xkg4real.leap.followup.subscriptionServices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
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
        // 업종을 모르는 결제처만 영수증 그림을 쓴다. 나머지 이름이 그 그림으로 떨어지면 그림을 빠뜨린 것이다.
        for (name in payeeMarks - PayeeCategory.OTHER.mark) assertNotEquals(name, R.drawable.pay_other, picture(name))
        assertEquals(R.drawable.pay_other, picture(PayeeCategory.OTHER.mark))
        assertEquals(R.drawable.pay_other, picture("unknown"))
        assertEquals(listOf(R.drawable.pay_ai, R.drawable.pay_ai, R.drawable.pay_video),
            listOf("chatgpt", "claude", "netflix").map { id -> picture(subscriptionServices.first { it.id == id }.mark) })
        assertEquals(R.drawable.ic_receipt, glyph("unknown"))
        // LEAP의 표시와 허락받은 로고만 앱에 들어간다. 로고를 넣을 때는 docs/brand-services.md에 근거를 적고 여기에 더한다.
        assertEquals(listOf("brand_figma", "brand_mark"), R.drawable::class.java.fields.map { it.name }.filter { it.startsWith("brand_") }.sorted())
    }

    @Test fun everyKindTheAppNamesHasItsOwnPicture() {
        val kinds = AssetKind.entries.map { "자산 ${it.label}" to it.icon } + BankKind.entries.map { "입출금 ${it.title}" to it.icon } +
            GoalKind.entries.map { "목표 ${it.label}" to it.icon } + Space.entries.map { "공간 ${it.title}" to it.picture }
        for ((name, icon) in kinds) assertNotEquals(name, R.drawable.pay_other, picture(icon))
        // 같은 목록에 나란히 놓이는 종류끼리는 그림이 달라야 구별된다.
        assertEquals(AssetKind.entries.size, AssetKind.entries.map { picture(it.icon) }.toSet().size)
        assertEquals(BankKind.entries.size, BankKind.entries.map { picture(it.icon) }.toSet().size)
        assertEquals(GoalKind.entries.size, GoalKind.entries.map { picture(it.icon) }.toSet().size)
        assertEquals(Space.entries.size, Space.entries.map { picture(it.picture) }.toSet().size)
    }

    /** 아이폰은 공용 코어의 [kindPictures]로 그림을 찾는다. 안드로이드도 같은 이름에 같은 그림을 쓴다. */
    @Test fun bothAppsUseTheSamePictureForEveryKind() {
        val files = R.drawable::class.java.fields.filter { it.name.startsWith("kind_") }.associate { it.name.replace('_', '-') to it.getInt(null) }
        assertEquals(files.keys, kindPictures.values.toSet())
        for ((name, file) in kindPictures) assertEquals(name, files[file], picture(name))
    }

    /** 모르는 이름은 조용히 영수증이 된다. 이름을 잘못 적거나 없앤 그림을 다시 부르면 여기서 알려 준다. */
    @Test fun screensNameOnlyPicturesThatExist() {
        val marks = Regex("""(?:icon = |\bMark\()"([^"]+)"""")
        // 본인 키 연결 화면의 설명 줄도 그림 이름을 넘긴다.
        val symbols = Regex("""\b(?:Symbol|Fact)\("([a-z_]+)"""")
        val missing = listOf("src/main/kotlin", "src/preview/kotlin", "src/online/kotlin", "src/debug/kotlin").flatMap { File(it).walk().filter { file -> file.extension == "kt" } }.flatMap { file ->
            val code = file.readText()
            fun names(regex: Regex) = regex.findAll(code).map { it.groupValues[1] }
            val lost = names(marks).filter { picture(it) == R.drawable.pay_other } + names(symbols).filter { it != "receipt" && glyph(it) == R.drawable.ic_receipt }
            lost.map { "${file.name} $it" }
        }
        assertEquals(emptyList<String>(), missing)
    }

    @Test fun ideasUseThePictureOfTheAssetOrGoalTheyName() {
        val today = LocalDate.of(2026, 12, 27)
        val month = YearMonth.of(2026, 12)
        fun holding(id: String, kind: AssetKind) =
            Holding(id, kind, kind.label, mapOf(month to 1_000_000L), today.toEpochDay(), maturity = today.toEpochDay() + 5)
        val state = ConceptUiState(today = today.toEpochDay(), records = emptyList(), candidate = null, demo = false,
            expenses = listOf(Expense("netflix", "넷플릭스", 17_000, 28), Expense("tving", "티빙", 13_900, 28)),
            goals = listOf(Goal("g", "구독 하나만", GoalKind.SUBSCRIPTION_CAP, 1, month)),
            holdings = listOf(holding("d", AssetKind.DEPOSIT), holding("s", AssetKind.SAVINGS)))
        val icons = state.ideas(emptyList(), emptyList()).filter { it.id in setOf("d", "s", "g") }.associate { it.id to state.icon(it) }
        assertEquals(mapOf("d" to "deposit", "s" to "savings", "g" to "subs"), icons)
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
