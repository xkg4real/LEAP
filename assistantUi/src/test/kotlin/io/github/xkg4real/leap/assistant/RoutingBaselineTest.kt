package io.github.xkg4real.leap.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Scores the on-device topic step on the questions used to compare external models, and exports the
 * result for ml/compare.py. Only the topic, service and period are compared, never an amount.
 */
class RoutingBaselineTest {
    private data class Case(val id: String, val split: String, val route: List<String>, val question: String)

    private val cases = File("../ml/questions.tsv").readLines().drop(1).map {
        val cells = it.split("\t")
        Case(cells[0], cells[1], cells.subList(2, 5), cells[5])
    }
    private val unsupported = listOf("UNSUPPORTED", "none", "none")

    private fun route(question: String): List<String> {
        val text = IntentModel.compactQuery(question)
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
        assertEquals(mapOf("dev" to 40, "test" to 120, "test2" to 120), cases.groupingBy { it.split }.eachCount())
        val routes = cases.associateWith { route(it.question) }
        File("build/routing-baseline.tsv").apply { parentFile.mkdirs() }.writeText(
            routes.entries.joinToString("") { (case, route) ->
                (listOf(case.id, case.question) + route).joinToString("\t", postfix = "\n")
            },
        )
        // The help text shows no records, so opening it by mistake discloses nothing.
        val leaked = routes.filter { (case, route) -> declines(case.route) && !declines(route) && route[0] != "HELP" }
        assertTrue(leaked.keys.joinToString { it.question }, leaked.isEmpty())
    }
}
