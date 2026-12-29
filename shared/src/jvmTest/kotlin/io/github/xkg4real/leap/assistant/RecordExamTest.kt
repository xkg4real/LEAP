package io.github.xkg4real.leap.assistant

import java.io.File
import kotlin.test.*

/** 가상의 말 185개로 말로 기록하기를 채점한다. 처음 채점한 결과와 읽는 법은 docs/ai-gate.md에 있다. */
class RecordExamTest {
    private class Row(val split: String, val id: String, val sentence: ExamSentence)

    private val rows = File("../ml/records.tsv").readLines().drop(1).map { line ->
        val cells = line.split("\t")
        Row(cells[0], cells[1], ExamSentence(cells[2], cells[3], cells[4], cells[5]))
    }
    /** 대리 모델이 가린 문장을 읽고 고른 답. 휴대폰이 값을 채우는 쪽만 다시 시험한다. */
    private val answers = File("../ml/record_answers.tsv").readLines().associate { line ->
        val (id, codes) = line.split("\t")
        id to codes.split(";").filter { it.isNotEmpty() }.map {
            val f = it.split("|")
            assertNotNull(RecordCode.of(f[0], f[1], f[2], f[3], f[4], f[5], f[6], f[7] == "true"), line)
        }
    }

    private fun List<Pair<Row, ExamResult>>.count(record: Boolean, mark: ExamMark) = count { (row, result) -> row.sentence.want.isNotEmpty() == record && result.mark == mark }

    @Test fun thePhoneAloneReadsNoWorseThanBefore() {
        for ((split, right, controls) in listOf(Triple("dev", 43, 15), Triple("test", 52, 23))) {
            val results = rows.filter { it.split == split }.map { it to it.sentence.judge(it.sentence.assistant.respond(it.sentence.text, null)) }
            assertTrue(results.count(true, ExamMark.RIGHT) >= right, results.report())
            assertTrue(results.count(false, ExamMark.RIGHT) >= controls, results.report())
            assertEquals(emptyList(), results.filter { it.second.wrongAmount }.map { it.first.id }, results.report())
        }
    }

    @Test fun withTheRecordedAnswersTheCardsHoldTheSaidAmounts() {
        for ((split, right) in listOf("dev" to 50, "test" to 82)) {
            val results = rows.filter { it.split == split }.map { row ->
                val engine = row.sentence.assistant
                val masked = assertNotNull(engine.mask(row.sentence.text, Reach.EXAMPLES), row.id)
                row to row.sentence.judge(engine.fill(masked, answers.getValue(row.id)))
            }
            assertTrue(results.count(true, ExamMark.RIGHT) >= right, results.report())
            assertEquals(0, results.count(false, ExamMark.WRONG), results.report())
            assertEquals(emptyList(), results.filter { it.second.wrongAmount }.map { it.first.id }, results.report())
        }
    }

    @Test fun noFigureIsLeftInAMaskedSentence() {
        val spoken = Regex("[일이삼사오육칠팔구십백천만억]{2,}\\s*원|(매달|매월)\\s*([0-9이삼]?십)?[일이삼사오육칠팔구]일")
        for (row in rows) {
            val masked = assertNotNull(row.sentence.assistant.mask(row.sentence.text, Reach.EXAMPLES), row.id).text
            val rest = masked.replace(Regex("\\[[^]]*]"), " ")
            assertFalse(rest.any { it.isDigit() } || spoken.containsMatchIn(rest), masked)
        }
    }

    private fun List<Pair<Row, ExamResult>>.report() = filter { it.second.mark != ExamMark.RIGHT || it.second.wrongAmount }
        .joinToString("\n", "\n") { (row, result) -> "${row.id} ${result.mark} ${if (result.wrongAmount) "금액 " else ""}${row.sentence.text} → ${result.shown}" }
}
