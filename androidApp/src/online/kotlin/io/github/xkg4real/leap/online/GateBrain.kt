package io.github.xkg4real.leap.online

import io.github.xkg4real.leap.agent.AGENT_EDITION
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentBrain
import io.github.xkg4real.leap.agent.AgentChat
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentRunner
import io.github.xkg4real.leap.agent.AgentStep
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.agent.ToolCall
import io.github.xkg4real.leap.agent.ToolResult
import io.github.xkg4real.leap.agent.ToolSpec
import io.github.xkg4real.leap.gate.AiGate
import io.github.xkg4real.leap.gate.StepCall
import io.github.xkg4real.leap.gate.StepFailure
import io.github.xkg4real.leap.gate.StepReply
import io.github.xkg4real.leap.gate.StepRequest
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.secretary.CUT
import io.github.xkg4real.leap.secretary.Passes
import io.github.xkg4real.leap.secretary.REFUSED
import io.github.xkg4real.leap.secretary.SentTalk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull

/** LEAP 서버로 가는 길 하나와 거기에 필요한 것. 동의가 바뀌면 [pass]가 닫혀 더 보내지 않는다. */
internal class GateLine(
    val gate: AiGate,
    /** aiGate는 답이 올 때까지 스레드를 막는다. 기다리기를 그만두면 통신은 끊긴 뒤에 여기서 따로 끝난다. */
    val scope: CoroutineScope,
    /** "OpenAI, Anthropic". 어느 회사가 답했는지는 서버가 알려 주지 않으므로 모두 적는다. */
    val companies: String,
    val sent: SentLog, val quota: Quota, val passes: Passes, val pass: Int, val now: () -> Long = System::currentTimeMillis,
)

/** 회사 키로 답하는 비서. 날짜와 예시 여부가 질문마다 다르므로 질문마다 [AgentRunner]를 새로 만든다. */
internal class GateSecretary(private val line: GateLine, override val share: Share, private val clock: () -> Long) : Secretary {
    override val provider = "LEAP 서버와 ${line.companies}"
    override val relayed get() = true
    override val left get() = line.quota.left

    override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch): AgentOutcome =
        // 서버가 거절할 것을 아는 날에는 질문도 내보내지 않는다.
        if (left == 0) AgentOutcome.Failed(StepFailure.DAILY_LIMIT.words) else runner(book).ask(question, before, book, watch)

    override suspend fun review(book: AgentBook, watch: AgentWatch): AgentOutcome = runner(book).review(book, watch)

    private fun runner(book: AgentBook) = AgentRunner(GateBrain(line, "${book.today}", book.demo, book.share.shops && share.shops), provider, share, clock)
}

/**
 * 회사 키 서버의 뒤에 있는 모델. 지침과 도구 목록은 서버가 같은 판([AGENT_EDITION])으로 붙이므로 보내지 않는다.
 * 보내는 자료형에는 도구 이름, 기록의 종류, 카드의 [io.github.xkg4real.leap.assistant.Entry]를 담을 자리가 없다.
 */
internal class GateBrain(private val line: GateLine, private val today: String, private val demo: Boolean, private val shops: Boolean) : AgentBrain {
    override fun open(instructions: String, tools: List<ToolSpec>, before: List<Said>, daily: Boolean): AgentChat = Talk(before, daily)

    private inner class Talk(private val before: List<Said>, private val daily: Boolean) : AgentChat {
        private val note = SentTalk(line.sent, "LEAP 서버를 거쳐 ${line.companies}", line.now)
        private var begun = false
        /** 서버가 맡긴 대화. 한 번 보내면 비우므로 같은 것을 두 번 쓰지 않는다. */
        private var state: String? = null
        private fun takeState() = state.also { state = null }

        override suspend fun say(text: String, millis: Long): AgentStep {
            val said = text.take(MAX_SAY)
            if (begun) return go(StepRequest.Again(takeState() ?: return AgentStep.Stopped(ENDED), said), emptyMap(), millis)
            begun = true
            return go(StepRequest.Open(daily, AGENT_EDITION, today, demo, shops, before.mapNotNull(::past), said), emptyMap(), millis, title = if (daily) SentTalk.DAILY else text)
        }

        override suspend fun answer(results: List<ToolResult>, note: String?, millis: Long): AgentStep {
            val kinds = mutableMapOf<String, Int>()
            for (result in results) for ((kind, count) in result.kinds) kinds[kind] = (kinds[kind] ?: 0) + count
            return go(StepRequest.Results(takeState() ?: return AgentStep.Stopped(ENDED), results.map { StepRequest.Found(it.id, it.content.take(MAX_RESULT), it.failed) }, note), kinds, millis)
        }

        private suspend fun go(request: StepRequest, kinds: Map<String, Int>, millis: Long, title: String = ""): AgentStep {
            var times = 0
            var noted = true
            val call = StepCall {
                // 세션을 새로 받거나 쉬었다가 다시 보내는 것도 요청 하나로 적는다. 함께 보낸 기록은 한 번만 센다.
                line.passes.now == line.pass && note.write(title, if (times++ == 0) kinds else emptyMap()).also { noted = it }
            }
            val reply = line.passes.send(line.pass) {
                try {
                    withTimeoutOrNull(millis) { line.scope.async { line.gate.step(request, millis, call) }.await() } ?: StepReply.Failed(StepFailure.LATE)
                } finally {
                    call.cancel()
                }
            }
            line.passes.check(line.pass)
            if (!noted) return AgentStep.Stopped(SentTalk.NOT_NOTED)
            return when (reply) {
                is StepReply.Calls -> {
                    state = reply.state
                    answered(reply.left)
                    AgentStep.Calls(reply.calls.map { ToolCall(it.id, it.name, it.arguments) })
                }
                is StepReply.Says -> {
                    state = reply.state
                    answered(reply.left)
                    AgentStep.Says(reply.text)
                }
                is StepReply.Stopped -> {
                    line.quota.tell(reply.left)
                    AgentStep.Stopped(if (reply.refused) REFUSED else CUT)
                }
                is StepReply.Failed -> {
                    when (reply.why) {
                        StepFailure.DAILY_LIMIT -> line.quota.tell(0)
                        StepFailure.DAILY_DONE -> line.quota.tellLooked()
                        StepFailure.DAILY_COST -> {
                            line.quota.tell(0)
                            line.quota.tellLooked()
                        }
                        else -> Unit
                    }
                    AgentStep.Stopped(reply.why.words)
                }
            }
        }

        /** 매일 살펴보기는 글이 아니라 도구를 부르며 끝나므로 걸음마다 답을 받았다고 적는다. */
        private suspend fun answered(left: Int) {
            line.quota.tell(left)
            line.scope.async { note.answered() }.await()
        }
    }

    private companion object {
        // 서버가 받는 크기. 넘으면 요청 전체를 422로 돌려보내므로 잘라 보낸다.
        const val MAX_SAY = 4_000
        const val MAX_RESULT = 16_000
        const val MAX_LABEL = 300
        const val MAX_CARDS = 12
        const val MAX_ROWS = 30
        const val ENDED = "답이 길어 이어서 고치지 못했어요."

        fun past(said: Said): StepRequest.Past? {
            // 사용자가 한 말은 비울 수 없다.
            if (said.mine && said.text.isBlank()) return null
            return StepRequest.Past(said.mine, said.text.take(MAX_SAY), said.cards.take(MAX_CARDS).map { card ->
                StepRequest.PastCard(card.title.take(MAX_LABEL), card.rows.take(MAX_ROWS).map { (name, value) -> name.take(MAX_LABEL) to value.take(MAX_LABEL) })
            }, said.state?.take(MAX_LABEL))
        }
    }
}

/** 화면에 보일 까닭. 대화에서는 ‘비서가 답하지 못해 앱이 답했어요’ 뒤에, 매일 살펴보기에서는 카드에 적는다. */
internal val StepFailure.words get() = when (this) {
    StepFailure.EDITION -> "앱을 업데이트해야 비서를 쓸 수 있어요. Google Play에서 LEAP을 업데이트해 주세요."
    StepFailure.STATE -> "대화가 끊겨 이어 가지 못했어요. 처음부터 다시 해 주세요."
    StepFailure.TOO_LONG -> "대화가 길어져 이어 가지 못했어요. 짧게 나눠서 다시 해 주세요."
    StepFailure.DATE -> "휴대폰의 날짜가 맞지 않아요. 휴대폰 설정에서 날짜와 시간을 확인해 주세요."
    StepFailure.PRIVATE -> "카드번호나 이메일, 비밀번호로 보이는 말이 있어 AI 회사에 보내지 않았어요. 빼고 다시 해 주세요."
    StepFailure.INVALID -> "앱에 문제가 있어 비서에게 전하지 못했어요. 앱을 업데이트한 뒤 다시 해 주세요."
    StepFailure.DAILY_LIMIT, StepFailure.DAILY_COST -> "오늘은 비서에게 더 물을 수 없어요. 한국 시각으로 자정이 지나면 다시 물을 수 있어요."
    StepFailure.DAILY_DONE -> "오늘은 이미 한 번 살펴봤어요. 내일 앱을 열면 다시 살펴볼게요."
    StepFailure.STEPS -> "여러 번 확인했지만 답을 정리하지 못했어요. 나눠서 다시 해 주세요."
    StepFailure.MONTHLY_LIMIT -> "이번 달에 비서가 답할 수 있는 양을 모두 썼어요. 다음 달에 다시 쓸 수 있어요."
    StepFailure.BUSY -> "지금은 비서를 찾는 사람이 많아요. 잠시 뒤에 다시 해 주세요."
    StepFailure.UNAVAILABLE -> "지금은 비서가 답할 수 없어요. 잠시 뒤에 다시 해 주세요."
    StepFailure.UNVERIFIED -> "정상 앱인지 확인하지 못했어요. Google Play에서 받은 앱인지 확인해 주세요."
    StepFailure.SESSION, StepFailure.NO_SESSION -> "비서에 연결하지 못했어요. 인터넷 연결을 확인하고 잠시 뒤에 다시 해 주세요."
    StepFailure.OFFLINE -> "인터넷에 연결하지 못했어요. 연결을 확인하고 다시 해 주세요."
    StepFailure.LATE -> "답이 늦어 기다리기를 멈췄어요. 잠시 뒤에 다시 해 주세요."
    StepFailure.LOST -> "답을 받다가 연결이 끊겼어요. 연결을 확인하고 다시 해 주세요."
    StepFailure.STRANGE -> "받은 답이 정해진 형식과 달라 쓰지 않았어요. 잠시 뒤에 다시 해 주세요."
    // 부른 쪽이 그만둔 것이라 화면에는 나오지 않는다.
    StepFailure.UNSENT, StepFailure.CANCELLED -> "보내지 않았어요."
}
