package io.github.xkg4real.leap.ownkey

import androidx.compose.runtime.mutableStateMapOf
import io.github.xkg4real.leap.assistant.ExamResult
import io.github.xkg4real.leap.assistant.ExamSentence
import io.github.xkg4real.leap.assistant.Reach
import io.github.xkg4real.leap.assistant.RouteResult
import io.github.xkg4real.leap.assistant.respond
import io.github.xkg4real.leap.assistant.routedQuestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal enum class Verdict { RIGHT, SILENT, WRONG }

internal class Graded(val question: ExamQuestion, route: RouteResult.Found?, val millis: Long) {
    val expected = routedQuestion(question.expected)
    val actual = route?.let(::routedQuestion)

    /** Compare what the app would show. Not answering is safer than another answer, so it is counted apart. */
    val verdict = when {
        route != null && actual == expected -> Verdict.RIGHT
        actual == null -> Verdict.SILENT
        else -> Verdict.WRONG
    }
}

/** The same sentence read by the phone alone and with the AI. [ai] is null when the sentence could not be masked and stayed here. */
internal class GradedRecord(val sentence: ExamSentence, val masked: String?, val phone: ExamResult, val ai: ExamResult?, val cost: Double, val millis: Long)

/** The synthetic questions and records in the app, and the scores so far. The scores end with the process. */
internal class Exam(
    private val connection: OwnKeyConnection, private val questions: List<ExamQuestion>, private val sentences: List<ExamSentence>,
) {
    /** By model. Both models get the same questions in the same order, so their scores can be compared. */
    val scores = mutableStateMapOf<VendorModel, List<Graded>>()
    val records = mutableStateMapOf<VendorModel, List<GradedRecord>>()

    /** Ask the next questions one by one. A failure keeps the scores so far, and the next run goes on from there. */
    suspend fun grade(count: Int) {
        val model = connection.model ?: return
        repeat(count) {
            val done = scores[model].orEmpty()
            val question = questions.getOrNull(done.size) ?: return
            val answer = connection.ask(question.text)
            scores[model] = done + Graded(question, answer.value, answer.millis)
        }
    }

    /** Mask each sentence, let the AI pick the records, fill the values in on the phone and compare the cards. */
    suspend fun gradeRecords(count: Int) {
        val model = connection.model ?: return
        repeat(count) {
            val done = records[model].orEmpty()
            val sentence = sentences.getOrNull(done.size) ?: return
            val (masked, phone) = withContext(Dispatchers.Default) {
                val engine = sentence.assistant
                engine.mask(sentence.text, Reach.EXAMPLES) to sentence.judge(engine.respond(sentence.text, null))
            }
            val answer = masked?.let { connection.record(it.text) }
            val ai = answer?.let { withContext(Dispatchers.Default) { sentence.judge(it.value?.let { codes -> sentence.assistant.fill(masked, codes) }) } }
            records[model] = done + GradedRecord(sentence, masked?.text, phone, ai, answer?.cost ?: 0.0, answer?.millis ?: 0)
        }
    }

    fun remaining(model: VendorModel) = questions.size - scores[model].orEmpty().size
    fun remainingRecords(model: VendorModel) = sentences.size - records[model].orEmpty().size
}
