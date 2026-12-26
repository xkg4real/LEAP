package io.github.xkg4real.leap.lab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.assistant.ExamResult
import io.github.xkg4real.leap.assistant.ExamSentence
import io.github.xkg4real.leap.assistant.QuestionRouter
import io.github.xkg4real.leap.assistant.RecordCode
import io.github.xkg4real.leap.assistant.RouteResult
import io.github.xkg4real.leap.assistant.respond
import io.github.xkg4real.leap.assistant.routedQuestion
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The first request after a key is entered. It proves the key, the credit and the model at once. */
internal const val CHECK_QUESTION = "넷플에 저번에 얼마나 뜯긴 거려나"

internal enum class Verdict { RIGHT, SILENT, WRONG }

internal class Graded(val question: LabQuestion, route: RouteResult.Found?, val millis: Long) {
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

/** A tester's key, what it has cost and the scores so far. They live in memory only and end with the process. */
internal class LabAi(
    private val client: () -> VendorClient, private val questions: List<LabQuestion>, private val sentences: List<ExamSentence>,
    private val clock: () -> Long,
    private val log: (QuestionRouter) -> QuestionRouter = { it },
) {
    private inner class Access(val model: VendorModel, val key: String) {
        val router = log(Router(model))
    }

    private var access by mutableStateOf<Access?>(null)
    private val names = mutableMapOf<String, String>()
    private var left: Long? = null
    var requests by mutableIntStateOf(0)
        private set
    var cost by mutableDoubleStateOf(0.0)
        private set
    val model get() = access?.model
    val router get() = access?.router
    /** The text field before it is connected. It is forgotten together with the key. */
    var draft by mutableStateOf("")
    var check by mutableStateOf<VendorAnswer<RouteResult.Found>?>(null)
        private set
    /** By model ID. Both models get the same questions in the same order, so their scores can be compared. */
    val scores = mutableStateMapOf<String, List<Graded>>()
    val records = mutableStateMapOf<String, List<GradedRecord>>()

    /** Keep the key only after the vendor has accepted it. */
    suspend fun connect(model: VendorModel, key: String): VendorAnswer<RouteResult.Found> {
        access = null
        return counted { client().ask(model, key, CHECK_QUESTION) }.also {
            access = Access(model, key)
            names[model.id] = model.name
            check = it
            draft = ""
        }
    }

    /** Ask the next questions one by one. A failure keeps the scores so far, and the next run goes on from there. */
    suspend fun grade(count: Int) {
        val model = model ?: return
        repeat(count) {
            val done = scores[model.id].orEmpty()
            val question = questions.getOrNull(done.size) ?: return
            val answer = ask(question.text)
            scores[model.id] = done + Graded(question, answer.value, answer.millis)
        }
    }

    /** Mask each sentence, let the AI pick the records, fill the values in on the phone and compare the cards. */
    suspend fun gradeRecords(count: Int) {
        val model = model ?: return
        repeat(count) {
            val done = records[model.id].orEmpty()
            val sentence = sentences.getOrNull(done.size) ?: return
            val (masked, phone) = withContext(Dispatchers.Default) {
                val engine = sentence.assistant
                engine.mask(sentence.text, trial = true) to sentence.judge(engine.respond(sentence.text, null))
            }
            val answer = masked?.let { record(it.text) }
            val ai = answer?.let { withContext(Dispatchers.Default) { sentence.judge(it.value?.let { codes -> sentence.assistant.fill(masked, codes) }) } }
            records[model.id] = done + GradedRecord(sentence, masked?.text, phone, ai, answer?.cost ?: 0.0, answer?.millis ?: 0)
        }
    }

    fun nameOf(id: String) = names[id].orEmpty()
    fun remaining(model: VendorModel) = questions.size - scores[model.id].orEmpty().size
    fun remainingRecords(model: VendorModel) = sentences.size - records[model.id].orEmpty().size

    suspend fun ask(question: String) = connected().let { counted { client().ask(it.model, it.key, question) } }
    suspend fun record(masked: String): VendorAnswer<List<RecordCode>> = connected().let { counted { client().record(it.model, it.key, masked) } }

    private fun connected() = access ?: throw VendorException("연결이 끊겼어요. AI 모델 체험에서 키를 다시 연결해 주세요.", fatal = true)

    private suspend fun <T> counted(send: suspend () -> VendorAnswer<T>): VendorAnswer<T> = try {
        send().also { cost += it.cost }
    } finally {
        requests++
    }

    fun forget() {
        access = null
        check = null
        draft = ""
    }

    // Copying a key from another app must not end the trial, but a phone left alone should not keep it.
    fun onLeave() { left = clock() }
    fun onReturn() {
        left?.let { if (clock() - it >= KEEP_MILLIS) forget() }
        left = null
    }

    private inner class Router(private val model: VendorModel) : QuestionRouter {
        override val provider get() = model.company
        override val trial get() = true
        override val terms get() = listOf(
            "보내는 정보" to "위 문장과 LEAP이 미리 정한 분류 안내문, 본인 API 키를 보내요. 인터넷 주소처럼 연결에 필요한 정보도 ${model.company}가 알 수 있어요.",
            "받는 곳" to "${model.company}(미국), ${model.name}. LEAP 서버를 거치지 않아요.",
            "보관" to "본인 계정에 적용되는 ${model.company}의 API 정책을 따라요. 개인정보를 넣지 말고 시험용 문장만 보내 주세요.",
        )

        override val takesRecords get() = true

        override suspend fun route(question: String) = answer { ask(question).value }
        override suspend fun record(masked: String) = answer { this@LabAi.record(masked).value?.let(RouteResult::Records) }

        private suspend fun answer(send: suspend () -> RouteResult?): RouteResult = try {
            send() ?: RouteResult.Failed("AI의 답이 정해진 형식과 달라 쓰지 않았어요.")
        } catch (e: VendorException) {
            RouteResult.Failed(e.message)
        }
    }

    companion object { const val KEEP_MILLIS = 10 * 60_000L }
}
