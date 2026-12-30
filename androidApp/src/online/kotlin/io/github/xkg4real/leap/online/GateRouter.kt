package io.github.xkg4real.leap.online

import io.github.xkg4real.leap.assistant.QuestionRouter
import io.github.xkg4real.leap.assistant.RouteResult
import io.github.xkg4real.leap.gate.AiGate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async

/** 동의한 조건의 글을 그대로 남긴다. 받는 회사나 보관 기간이 바뀌면 글이 달라지므로 다시 묻는다. */
internal class Agreement(private val read: () -> String?, private val write: (String) -> Unit) {
    private fun text(terms: List<Pair<String, String>>) = terms.joinToString("\n") { (title, body) -> "$title: $body" }
    fun covers(terms: List<Pair<String, String>>) = read() == text(terms)
    fun save(terms: List<Pair<String, String>>) = write(text(terms))
}

/** aiGate의 결과를 대화 화면의 규격으로 옮긴다. 여기서도 문장 말고는 넘길 자리가 없다. */
internal class GateRouter(
    override val provider: String,
    // aiGate는 답이 올 때까지 스레드를 막는다. 화면이 기다리기를 그만두면 통신은 자기 제한 시간 안에 따로 끝난다.
    private val scope: CoroutineScope,
    private val warmUp: () -> Unit,
    private val ask: (String) -> AiGate.Outcome,
    private val agreement: Agreement,
) : QuestionRouter {
    override val needsConsent get() = !agreement.covers(terms)
    override fun agree() = agreement.save(terms)

    override val terms get() = listOf(
        "보내는 정보" to "위 문장 하나예요. 정상 앱인지와 하루 횟수를 확인하려고 이 앱에만 쓰는 무작위 번호와 Google Play의 확인 값, 이 휴대폰에 둔 처음 쓴 날도 LEAP 서버에 보내요.",
        "받는 곳" to "LEAP 서버를 거쳐 $provider(미국)에 가요. 보내기를 누를 때 인터넷으로 전달해요. 규정을 어긴 사람을 AI 회사가 가려낼 수 있게, 무작위 번호를 되돌릴 수 없게 바꾼 이용자 번호도 함께 가요.",
        "쓰는 곳과 보관 기간" to "질문의 뜻을 해석하는 데만 써요. LEAP 서버와 ${provider}에는 문장을 저장하지 않아요. LEAP 서버는 하루 횟수와 규정에 어긋나 거절된 횟수를 두었다가 늦어도 다음 날 첫 요청을 처리할 때 지우고, 처리한 시각과 AI 모델, 걸린 시간, 오류의 종류는 30일 동안 둬요. $CHECK_RETENTION 규정에 어긋나는 문장이 되풀이되면 그날은 보낼 수 없어요. 심하면 30일까지 막을 수 있고, 그동안 이용자 번호를 LEAP 서버에 둬요.",
        "보내지 않으려면" to "보내기를 누르지 않으면 돼요. 다른 기능은 그대로 쓸 수 있어요.",
    )

    override suspend fun prepare() {
        scope.async { runCatching { warmUp() } }.await()
    }

    override suspend fun route(question: String): RouteResult = when (val outcome = scope.async { ask(question) }.await()) {
        is AiGate.Outcome.Codes -> RouteResult.Found(outcome.intent, outcome.service, outcome.period)
        AiGate.Outcome.Limit -> RouteResult.Limit
        AiGate.Outcome.Unavailable -> RouteResult.Unavailable
    }
}
