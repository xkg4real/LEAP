package io.github.xkg4real.leap.lab

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.assistant.QuestionRouter
import io.github.xkg4real.leap.assistant.RouteResult
import io.github.xkg4real.leap.assistant.routedQuestion

/** The first request after a key is entered. It proves the key, the credit and the model at once. */
internal const val CHECK_QUESTION = "넷플에 저번에 얼마나 줬는지 궁금하네"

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

/** A tester's key, what it has cost and the scores so far. They live in memory only and end with the process. */
internal class LabAi(
    private val client: () -> VendorClient, private val questions: List<LabQuestion>, private val clock: () -> Long,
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
    var check by mutableStateOf<VendorAnswer?>(null)
        private set
    /** By model ID. Both models get the same questions in the same order, so their scores can be compared. */
    val scores = mutableStateMapOf<String, List<Graded>>()

    /** Keep the key only after the vendor has accepted it. */
    suspend fun connect(model: VendorModel, key: String): VendorAnswer {
        access = null
        return ask(model, key, CHECK_QUESTION).also {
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
            scores[model.id] = done + Graded(question, answer.route, answer.millis)
        }
    }

    fun nameOf(id: String) = names[id].orEmpty()
    fun remaining(model: VendorModel) = questions.size - scores[model.id].orEmpty().size

    suspend fun ask(question: String): VendorAnswer {
        val access = access ?: throw VendorException("연결이 끊겼어요. AI 모델 체험에서 키를 다시 연결해 주세요.", fatal = true)
        return ask(access.model, access.key, question)
    }

    private suspend fun ask(model: VendorModel, key: String, question: String): VendorAnswer = try {
        client().ask(model, key, question).also { cost += it.cost }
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

        override suspend fun route(question: String): RouteResult = try {
            ask(question).route ?: RouteResult.Failed("AI의 답이 정해진 형식과 달라 쓰지 않았어요.")
        } catch (e: VendorException) {
            RouteResult.Failed(e.message)
        }
    }

    companion object { const val KEEP_MILLIS = 10 * 60_000L }
}
