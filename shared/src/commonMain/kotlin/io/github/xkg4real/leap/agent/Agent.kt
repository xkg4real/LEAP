package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Reply
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.shopNames
import io.github.xkg4real.leap.concept.BankRow
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.LedgerView

/** 동의 화면에서 고른 범위. 기본값이 가장 좁다. */
data class Share(
    /** 알림에서 읽은 결제와 입출금을 한 건씩, 결제한 곳의 이름까지 보낸다. 끄면 합계만 보낸다. */
    val shops: Boolean = false,
    /** 알림에서 읽은 것을 보내도 되는 앱인지. false면 합계와 건수도 보내지 않고, 가게마다 쓴 돈은 앱이 계산해 화면에만 보인다. */
    val notices: Boolean = true,
)

/** 비서와 앞서 주고받은 말. [mine]은 사용자가 한 말이다. 기기가 쓴 답은 본문을 넣지 않는다. */
data class Said(
    val mine: Boolean, val text: String,
    /** 그 답에 붙었던 제안. 앱이 쓴 내용만 다시 알려 준다. */
    val cards: List<Card> = emptyList(),
    /** "저장 전", "저장함", "그만둠"처럼 카드가 지금 어디까지 왔는지. */
    val state: String? = null,
    /** 번호를 붙인 당시의 글. 화면과 대화 안에서만 쓰며 전송 직전에 없앤다. */
    val original: OriginalWords? = null,
)

/** 비서가 볼 수 있는 기록. 물은 순간의 사본이고 비서는 이것을 바꿀 수 없다. */
class AgentBook(
    val ledger: LedgerView,
    val today: LocalDate,
    /** 알림에서 읽어 정리한 결제. `Payment.resolved`를 거친 목록이고 원문은 여기에도 없다. */
    val payments: List<Payment> = emptyList(),
    val signals: List<Signal> = emptyList(),
    val rows: List<BankRow> = emptyList(),
    /** 예시 내역으로 둘러보는 중인지. */
    val demo: Boolean = false,
    val share: Share = Share(),
    /** 조회할 결제에는 없지만 밖으로 나가는 글에서 가릴 결제처. 예시를 둘러보는 동안의 실제 결제처다. */
    val hidden: List<String> = emptyList(),
    /** 보내지 않고 화면에서만 계산할 결제. 도구의 답에 넣지 않는다. */
    val kept: List<Payment> = emptyList(),
    /** 이번 문장만 따로 검토하기로 사용자가 확인했다. 이전 대화는 전달하지 않는다. */
    internal val draftOnly: Boolean = false,
)

/**
 * 동의한 범위와 앱이 보내도 되는 범위로 줄인 사본. 알림에서 읽은 것을 보내지 않는 앱에서는 결제와 신호를 아예 빼서, 도구를 고치다 빠뜨려도 나가지 않게 한다.
 * 예시의 결제는 지어낸 것이라 그대로 둔다.
 */
internal fun AgentBook.within(share: Share): AgentBook {
    val notices = this.share.notices && share.notices
    val narrow = Share(this.share.shops && share.shops && notices, notices)
    if (notices || demo) return if (this.share == narrow) this else AgentBook(ledger, today, payments, signals, rows, demo, narrow, hidden, kept, draftOnly)
    // 앱이 아는 구독의 이름은 넣지 않는다. 신호가 있을 때만 가리면 가린 것이 신호가 있다는 뜻이 된다.
    val read = (payments + signals.map { it.payment }).shopNames()
    return AgentBook(ledger, today, demo = false, share = narrow, hidden = (hidden + read).distinct(), kept = kept.ifEmpty { payments }, draftOnly = draftOnly)
}

/** 모델에 알려 주는 도구 하나. [schema]는 두 회사가 모두 받는 JSON 형식이다. */
class ToolSpec(val name: String, val description: String, val schema: String)

/** 모델이 부른 도구. [arguments]는 모델이 쓴 JSON이라 믿지 않고 읽는다. */
class ToolCall(val id: String, val name: String, val arguments: String)

class ToolResult(
    val id: String, val name: String, val content: String, val failed: Boolean = false,
    /** 이 결과에 담긴 기록의 종류와 건수. "정기지출"은 12처럼 보낸 내역에 적는다. */
    val kinds: Map<String, Int> = emptyMap(),
)

sealed interface AgentStep {
    /** 도구를 불렀다. 부른 도구의 답을 모두 돌려주어야 이어진다. */
    class Calls(val calls: List<ToolCall>) : AgentStep
    class Says(val text: String) : AgentStep
    /** 이어 갈 수 없다. [reason]은 화면에 보여도 되는 말이다. */
    class Stopped(val reason: String) : AgentStep
}

/**
 * 모델과 이어 가는 대화 하나. 주고받은 것을 회사의 형식 그대로 쌓아 두고 앞부분을 고치지 않는다.
 * 부를 때마다 보내기 직전에 연결과 동의가 처음 그대로인지 보고, 달라졌으면 보내지 않고 취소한다. [millis]가 지나면 [AgentStep.Stopped]다.
 */
interface AgentChat {
    suspend fun say(text: String, millis: Long): AgentStep

    /** [note]는 도구의 답과 함께 전할 말이다. 한도에 닿아 이제 답하라고 할 때 쓴다. */
    suspend fun answer(results: List<ToolResult>, note: String?, millis: Long): AgentStep
}

/** 모델과 대화를 여는 통로. 회사의 이름과 주소는 이 뒤에만 있다. */
fun interface AgentBrain {
    /** [daily]는 누르지 않았는데 먼저 살펴보는 요청이다. */
    fun open(instructions: String, tools: List<ToolSpec>, before: List<Said>, daily: Boolean): AgentChat
}

/** open에서 받은 도구와 지침을 요청별로 적용할 수 있는 연결. 고정 규격을 쓰는 서버 연결과 구분한다. */
interface ScopedAgentBrain : AgentBrain

/** 비서가 하고 있는 일을 화면에 알린다. */
fun interface AgentWatch {
    /** "정기지출을 확인하고 있어요"처럼 앱이 쓴 한 줄. 모델이 쓴 글을 넣지 않는다. */
    fun doing(what: String)
}

/** 답을 쓰면서 확인한 기록. 앱의 값으로 쓰며 모델이 쓴 글이 아니다. */
data class Checked(val title: String, val lines: List<String>)

/** 먼저 살펴보고 고른 오늘 할 일 하나. [ideaKey]는 이 할 일이 다룬 앱의 제안이다. */
data class TodayItem(val title: String, val reason: String, val link: AssistantLink?, val ideaKey: String?)

sealed interface AgentOutcome {
    /** 검사를 지난 답. 확인을 기다리는 제안은 [Reply.cards]에 있다. */
    data class Answered(
        val reply: Reply, val checked: List<Checked>, val original: OriginalWords? = null,
        val budget: BudgetDraft? = null,
    ) : AgentOutcome
    /** 먼저 살펴본 결과. [items]는 세 개까지이고 할 일이 없으면 비어 있다. */
    data class Reviewed(
        val items: List<TodayItem>, val cards: List<Card>, val checked: List<Checked>,
        /** 매일 살펴본 글에서 번호를 이름으로 바꾼 곳만 남긴다. */
        val restored: List<String>? = null,
        /** 카드가 있는 동안만 쓴다. 화면용 카드와 마찬가지로 파일에 쓰지 않는다. */
        val maskedCards: List<Card> = emptyList(),
    ) : AgentOutcome
    /** 답을 쓰지 못했다. 화면은 기기의 답으로 바꾸고 [reason]을 한 줄로 보여 준다. */
    data class Failed(
        val reason: String,
        /** 질문이나 기록이 이 휴대폰을 떠났을 수 있다. */
        val sent: Boolean = true,
        /** 같은 말을 다시 해 볼 만하다. */
        val again: Boolean = true,
        /** 비밀로 보이는 것이 있어 받는 쪽이 돌려보냈다. 이 말과 그때 함께 보낸 앞말은 다음 질문에 다시 보내지 않는다. */
        val secret: Boolean = false,
        val original: OriginalWords? = null,
    ) : AgentOutcome
}

/** 지금 물어도 비서가 답하지 못하는 까닭. 언제 다시 되는지가 다르다. */
enum class Spent { DAY, MONTH }

/**
 * 기록을 보고 답하는 비서. 동의한 동안에만 있다.
 * 부르기 전에 화면이 `holdsSecret`에 걸리는 말을 막는다.
 */
interface Secretary {
    /** 답을 만드는 회사와 모델. "Anthropic · Claude Haiku"처럼 답 아래에 적는다. */
    val provider: String
    val share: Share
    /** LEAP 서버를 거쳐 보낸다. 거짓이면 본인 키로 회사에 바로 보낸다. */
    val relayed: Boolean get() = false
    /** 오늘 더 물을 수 있는 횟수. 한도가 없거나 아직 모르면 null이다. 화면이 읽으면 바뀔 때 다시 그린다. */
    val left: Int? get() = null
    /** 있으면 비서가 질문을 내보내지 않는다. */
    val spent: Spent? get() = Spent.DAY.takeIf { left == 0 }

    suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch): AgentOutcome

    /** 오늘 할 일을 먼저 살펴본다. */
    suspend fun review(book: AgentBook, watch: AgentWatch): AgentOutcome
}
