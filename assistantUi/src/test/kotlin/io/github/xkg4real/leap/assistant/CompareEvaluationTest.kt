package io.github.xkg4real.leap.assistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 구현을 보지 않은 작성자가 만든 합성 질문 295개. dev는 개발용이고 first와 second는 각각 한 번씩만 채점한 뒤 공개했다.
 * first의 첫 점수는 62/120이었다. 여기 적힌 first의 값은 그 결과를 보고 고친 뒤의 점수라 성능의 근거로 쓰지 않는다.
 * second의 87/130이 처음 보는 질문에 대한 점수다. 이제 모두 공개됐으므로 다음 평가는 새 질문으로 한다.
 */
class CompareEvaluationTest {
    private val names = IntentModel.serviceAliases.values.flatten() + CompareQuestion.spoken.keys

    private fun label(question: String) = when (val asked = CompareQuestion.read(question, names, LocalDate.of(2026, 12, 23))) {
        null -> "decline"
        Comparison.Unclear -> "guided"
        is Comparison.Previous, is Comparison.PreviousItem -> "last month"
        is Comparison.Months -> when (asked.kinds.singleOrNull()) { null -> "total"; SpendKind.SUBSCRIPTION -> "subscription"; SpendKind.FIXED -> "fixed"; SpendKind.SHOP -> "shops" }
        is Comparison.Item -> "item"
        Comparison.Categories -> "category"
        Comparison.Places -> "top"
    }

    @Test fun noQuestionIsAnsweredOnTheWrongSubject() {
        val rows = requireNotNull(javaClass.getResource("/compare-questions.tsv")).readText().trim().lines().drop(1).map { it.split("\t") }
        val correct = mutableMapOf<String, Int>()
        for ((split, expected, question) in rows) {
            val actual = label(question)
            assertTrue("$question: $expected → $actual", actual in setOf(expected, "decline", "guided"))
            if (actual == expected) correct[split] = (correct[split] ?: 0) + 1
        }
        assertEquals(mapOf("dev" to 45, "first" to 120, "second" to 130), rows.groupingBy { it[0] }.eachCount())
        println("COMPARE $correct")
        for ((split, least) in mapOf("dev" to 45, "first" to 108, "second" to 87)) assertTrue("$split ${correct[split]}", correct.getValue(split) >= least)
    }
}
