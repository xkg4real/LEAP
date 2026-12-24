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

    // The same order as the app: a comparison is read before the general topic step.
    private fun comparison(text: String): List<String>? = when (val asked = CompareQuestion.read(text, spoken, LocalDate.of(2026, 12, 23))) {
        is Comparison.Months -> when (asked.kind) {
            null -> listOf("COMPARE_TOTAL", "none", "none")
            SpendKind.SUBSCRIPTION -> listOf("COMPARE_SUBSCRIPTIONS", "none", "none")
            SpendKind.FIXED -> listOf("COMPARE_FIXED", "none", "none")
            SpendKind.SHOP -> unsupported
        }
        is Comparison.Item -> listOf("COMPARE_TOTAL",
            IntentModel.serviceAliases.entries.firstOrNull { asked.name in it.value }?.key ?: CompareQuestion.spoken.getValue(asked.name), "none")
        Comparison.Categories -> listOf("BREAKDOWN", "none", "none")
        Comparison.Places -> listOf("TOP_PLACES", "none", "none")
        // The app opens the comparison screen without an amount, so the question still goes to a model.
        Comparison.Unclear -> unsupported
        null -> null
    }

    private fun route(question: String): List<String> {
        val text = IntentModel.compactQuery(question)
        comparison(text)?.let { return it }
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
}
