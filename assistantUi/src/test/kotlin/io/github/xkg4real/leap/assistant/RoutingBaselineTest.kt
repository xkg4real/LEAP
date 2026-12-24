package io.github.xkg4real.leap.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/**
 * Scores the on-device topic step on the questions used to compare external models, and keeps the
 * result in ml/device.tsv for ml/compare.py. Only the topic, service and period are compared, never an amount.
 */
class RoutingBaselineTest {
    private data class Case(val id: String, val split: String, val route: List<String>, val question: String)

    private val cases = File("../ml/questions.tsv").readLines().drop(1).map {
        val cells = it.split("\t")
        Case(cells[0], cells[1], cells.subList(2, 5), cells[5])
    }
    private val unsupported = listOf("UNSUPPORTED", "none", "none")

    private val spoken = IntentModel.serviceAliases.values.flatten() + CompareQuestion.spoken.keys

    private fun service(name: String) =
        IntentModel.serviceAliases.entries.firstOrNull { name in it.value }?.key ?: CompareQuestion.spoken.getValue(name)

    // The same order as the app: a comparison is read before the general topic step.
    private fun comparison(text: String): List<String>? = when (val asked = CompareQuestion.read(text, spoken, LocalDate.of(2026, 12, 23))) {
        is Comparison.Months -> when (asked.kinds.singleOrNull()) {
            null -> listOf("COMPARE_TOTAL", "none", "none")
            SpendKind.SUBSCRIPTION -> listOf("COMPARE_SUBSCRIPTIONS", "none", "none")
            SpendKind.FIXED -> listOf("COMPARE_FIXED", "none", "none")
            SpendKind.SHOP -> unsupported
        }
        is Comparison.Item -> listOf("COMPARE_TOTAL", service(asked.name), "none")
        is Comparison.Previous -> when (asked.kinds) {
            emptySet<SpendKind>() -> listOf("PAID", "none", "last_month")
            setOf(SpendKind.SUBSCRIPTION) -> listOf("SUBSCRIPTIONS", "none", "last_month")
            setOf(SpendKind.FIXED) -> listOf("FIXED", "none", "last_month")
            setOf(SpendKind.SUBSCRIPTION, SpendKind.FIXED) -> listOf("TOTAL", "none", "last_month")
            else -> unsupported
        }
        is Comparison.PreviousItem -> service(asked.name).let {
            listOf(if (it in fixedBills.values) "FIXED" else "SUBSCRIPTIONS", it, "last_month")
        }
        Comparison.Categories -> listOf("BREAKDOWN", "none", "none")
        Comparison.Places -> listOf("TOP_PLACES", "none", "none")
        // The app opens the comparison screen without an amount, so the question still goes to a model.
        Comparison.Unclear -> unsupported
        null -> null
    }

    private fun route(asked: String): List<String> {
        val question = IntentModel.everyday(asked)
        val text = IntentModel.compactQuery(question)
        comparison(question)?.let { return it }
        val intent = IntentModel.predict(question)
        val named = IntentModel.serviceAliases.filterValues { names -> names.any { it in text } }.keys +
            fixedBills.filterKeys { it in text }.values
        val understood = intent == QuestionIntent.HELP ||
            intent != QuestionIntent.UNKNOWN && IntentModel.supportsScope(question)
        if (!understood || named.size > 1) return unsupported
        val period = when (QueryPeriod.requested(text)) {
            QueryPeriod.DEFAULT -> "none"
            QueryPeriod.TODAY -> "today"
            QueryPeriod.THIS_MONTH -> "this_month"
            QueryPeriod.LAST_MONTH -> "last_month"
            QueryPeriod.UNSUPPORTED -> "other"
        }
        return listOf(intent.name, named.singleOrNull() ?: "none", period)
    }

    private fun declines(route: List<String>) = route[0] == "UNSUPPORTED" || "other" in route.drop(1)

    @Test fun deviceNeverAnswersAQuestionItShouldDecline() {
        assertEquals(setOf("dev", "seen", "test"), cases.map { it.split }.toSet())
        val routes = cases.associateWith { route(it.question) }
        val export = routes.entries.joinToString("") { (case, route) ->
            (listOf(case.id, case.question) + route).joinToString("\t", postfix = "\n")
        }
        val fresh = File("build/device.tsv").apply { parentFile.mkdirs(); writeText(export) }
        // The comparison runs on a PC without an Android build, so its copy is kept in the repository.
        val saved = File("../ml/device.tsv").takeIf { it.isFile }?.readText()?.replace("\r\n", "\n")
        assertTrue("기기 해석이 바뀌었습니다. ${fresh.path}를 ml/device.tsv로 복사하세요.", saved == export)
        // The help text shows no records, so opening it by mistake discloses nothing. The final set stays
        // out of this check: fixing a rule after seeing it would spoil the comparison it was written for.
        val leaked = routes.filter { (case, route) ->
            case.split != "test" && declines(case.route) && !declines(route) && route[0] != "HELP"
        }
        assertTrue(leaked.keys.joinToString { it.question }, leaked.isEmpty())
    }

    /** Merges codes that open the same screen, like shown() in ml/compare.py. */
    private fun shown(route: List<String>): List<String> {
        val (topic, service, period) = route
        val single = topic == "TOTAL" || topic == "PAID" && period == "last_month"
        val intent = when {
            service != "none" && single -> if (service in fixedBills.values) "FIXED" else "SUBSCRIPTIONS"
            service != "none" && topic.startsWith("COMPARE_") -> "COMPARE_TOTAL"
            else -> topic
        }
        val scheduled = intent in setOf("BREAKDOWN", "TOP_PLACES", "TOTAL", "PAID", "UPCOMING", "SUBSCRIPTIONS", "FIXED")
        return listOf(intent, service, if (intent.startsWith("COMPARE_") || period == "this_month" && scheduled) "none" else period)
    }

    /**
     * Synthetic questions written and labelled without seeing the implementation. The d rows were scored once
     * (1 wrong, 52 of 110 answered) and then used for fixes. The e rows were scored once on the code of 0.9.2:
     * 0 wrong, 41 of 90 answered. Both are public now, so the next evaluation needs new questions.
     */
    @Test fun unseenQuestionsNeverGetAnotherAnswer() {
        val rows = requireNotNull(javaClass.getResource("/routing-092.tsv")).readText().trim().lines().drop(1).map { it.split("\t") }
        assertEquals(mapOf('d' to 160, 'e' to 200), rows.groupingBy { it[0].first() }.eachCount())
        val answered = rows.filter { cells ->
            val expected = cells.subList(1, 4)
            val actual = route(cells[4])
            if (!declines(actual)) assertTrue("${cells[4]}: $expected → $actual", !declines(expected) && shown(actual) == shown(expected))
            !declines(actual)
        }.groupingBy { it[0].first() }.eachCount()
        assertTrue("$answered", answered.getValue('d') >= 77 && answered.getValue('e') >= 41)
    }
}
