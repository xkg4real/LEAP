package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.Reply
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.concept.BankRow
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.LedgerView

/** 이 대화에서 앞서 주고받은 말. [mine]은 사용자가 한 말이다. 검사를 지나 화면에 나온 말만 넣는다. */
data class Said(val mine: Boolean, val text: String)

/** 비서가 볼 수 있는 기록. 물은 순간의 사본이고 비서는 이것을 바꿀 수 없다. */
class AgentBook(
    val ledger: LedgerView,
    val today: LocalDate,
    /** 알림에서 읽은 결제. 원문은 여기에도 없다. */
    val payments: List<Payment> = emptyList(),
    val signals: List<Signal> = emptyList(),
    val rows: List<BankRow> = emptyList(),
    /** 예시 내역으로 둘러보는 중인지. */
    val demo: Boolean = false,
)

/** 모델에 알려 주는 도구 하나. [schema]는 두 회사가 모두 받는 JSON 형식이다. */
class ToolSpec(val name: String, val description: String, val schema: String)

/** 모델이 부른 도구. [arguments]는 모델이 쓴 JSON이라 믿지 않고 읽는다. */
class ToolCall(val id: String, val name: String, val arguments: String)

class ToolResult(val id: String, val name: String, val content: String, val failed: Boolean = false)

sealed interface AgentStep {
    /** 도구를 불렀다. 부른 도구의 답을 모두 돌려주어야 이어진다. */
    class Calls(val calls: List<ToolCall>) : AgentStep
    class Says(val text: String) : AgentStep
    /** 이어 갈 수 없다. [reason]은 화면에 보여도 되는 말이다. */
    class Stopped(val reason: String) : AgentStep
}

/** 모델과 이어 가는 대화 하나. 주고받은 것을 회사의 형식 그대로 쌓아 두고 앞부분을 고치지 않는다. */
interface AgentChat {
    suspend fun say(text: String): AgentStep

    /** [note]는 도구의 답과 함께 전할 말이다. 한도에 닿아 이제 답하라고 할 때 쓴다. */
    suspend fun answer(results: List<ToolResult>, note: String? = null): AgentStep
}

/** 모델과 대화를 여는 통로. 회사의 이름과 주소는 이 뒤에만 있다. */
fun interface AgentBrain {
    fun open(instructions: String, tools: List<ToolSpec>, before: List<Said>): AgentChat
}

/** 비서가 하고 있는 일을 화면에 알린다. */
fun interface AgentWatch {
    /** "정기지출을 확인하고 있어요"처럼 앱이 쓴 한 줄. 모델이 쓴 글을 넣지 않는다. */
    fun doing(what: String)
}

/** 답을 쓰면서 확인한 기록. 앱의 값으로 쓰며 모델이 쓴 글이 아니다. */
data class Checked(val title: String, val lines: List<String>)

sealed interface AgentOutcome {
    /** 검사를 지난 답. 확인을 기다리는 제안은 [Reply.cards]에 있다. */
    data class Answered(val reply: Reply, val checked: List<Checked>) : AgentOutcome
    /** 답을 쓰지 못했다. 화면은 기기의 답으로 바꾸고 [reason]을 한 줄로 보여 준다. */
    data class Failed(val reason: String) : AgentOutcome
}

/**
 * 기록을 보고 답하는 비서. 본인 키를 연결하고 동의한 동안에만 있다.
 * 부르기 전에 화면이 비밀번호나 계좌번호로 보이는 말을 막는다.
 */
interface Secretary {
    /** 답을 만드는 회사와 모델. "Claude Haiku (Anthropic)"처럼 답 아래에 적는다. */
    val provider: String

    suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch): AgentOutcome

    /** 오늘 할 일을 먼저 살펴본다. */
    suspend fun review(book: AgentBook, watch: AgentWatch): AgentOutcome
}
