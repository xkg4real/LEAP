package io.github.xkg4real.leap.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.xkg4real.leap.assistant.ui.CancelFlow
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.localQuestions
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.Checked
import io.github.xkg4real.leap.agent.Noticed
import io.github.xkg4real.leap.agent.OriginalWords
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** 확인 카드가 어디까지 왔는지 비서에게 알려 주는 말. */
internal val CardState.told get() = when (this) {
    CardState.WAITING, CardState.SAVING -> "저장 전"
    CardState.SAVED -> "저장함"
    CardState.UNDONE -> "저장했다가 되돌림"
    CardState.DECLINED -> "그만둠"
    CardState.REPLACED -> "다른 제안으로 바뀜"
    CardState.FAILED -> "저장하지 못함"
}

/**
 * 답을 만들 때의 기록. 지금 기록과 다르면 화면에서 알려 준다. [stops]는 해지 카드가 남기는 해지 기록과 할 일이다.
 * [noticed]는 그 말을 비서에게 다시 보내도 되는지 볼 때만 쓴다. 화면의 답과는 관계가 없다.
 */
internal data class Seen(val ledger: List<Any?>, val detected: List<Any?>, val stops: List<Any?> = emptyList(), val noticed: Noticed = Noticed())

/** "Anthropic · Claude Haiku"에서 회사만. */
internal val String.company get() = substringBefore(" · ")

/** 비서가 쓴 답에 딸린 것. [links]는 먼저 살펴본 할 일마다 여는 화면이다. */
internal class Written(found: List<Checked>, val links: List<AssistantLink> = emptyList()) {
    val checked = found.filter { it.title != ASSUMED }
    /** 비서가 고른 금액. 기록에서 확인한 것이 아니라서 접어 두지 않는다. */
    val assumed = found.filter { it.title == ASSUMED }.flatMap { it.lines }
}

/** `AgentRunner`가 비서가 고른 금액을 모아 적는 제목. */
internal const val ASSUMED = "비서가 정한 가정"

/** Each turn owns its draft selection, even if the same question is repeated. 단추로 되돌린 뒤의 답에는 [question]이 없다. */
internal class Turn(
    val question: String?, val reply: Reply, val seen: Seen, val previous: Topic?,
    /** 바깥에서 해석한 답이면 그 회사와, 어떤 질문으로 읽었는지. 답하지 않는 주제로 읽었으면 [readAs]가 없다. */
    val provider: String? = null, val readAs: String? = null,
    /** 가린 문장을 바깥에 맡긴 답이다. 금액과 날짜는 이 휴대폰에서 채웠다. */
    val filled: Boolean = false,
    /** 직접 적어 물은 말. 누른 추천 질문이나 카드에 답한 "응"은 외부 AI로 다시 읽을 까닭이 없다. */
    val typed: Boolean = false,
    /** 비서가 쓴 답이다. 문장 하나의 뜻만 맡기는 [provider]와는 다르다. */
    val written: Written? = null,
    /** 비서가 답하지 못한 까닭. [reply]는 기기가 대신 한 답이다. */
    val failed: AgentOutcome.Failed? = null,
    /** 기기가 답했지만 비서에게 맡겨 볼 만한 말이다. */
    val mayEntrust: Boolean = false,
    var original: OriginalWords? = failed?.original,
    /** 구매 계산만 검토한 답. 일반 대화의 이력, 편집, 다시 묻기에 쓰지 않는다. */
    val purchaseOnly: Boolean = false,
    val budget: io.github.xkg4real.leap.agent.BudgetDraft? = null,
    val draftOnly: Boolean = false,
    val localDraft: Boolean = false,
) {
    /** 몇 번째 비서와 나눈 말인지. 비서를 들고 있으면 연결을 끊은 뒤에도 키가 대화와 함께 남는다. */
    var term = 0
    /** 비밀로 보여 돌아온 말이거나 그때 함께 보낸 앞말이다. 어느 것이 까닭인지 알 수 없어 모두 다시 보내지 않는다. 그때의 감지 내역을 모르는 글도 같다. */
    val isolated get() = purchaseOnly || draftOnly
    var withheld = isolated
    /** 확인한 기록을 펼쳤는지. */
    var open by mutableStateOf(false)
    var state by mutableStateOf(CardState.WAITING)
    var problem by mutableStateOf<String?>(null)
    var undo by mutableStateOf<(((Boolean) -> Unit) -> Unit)?>(null)
    /** 카드의 단추 대신 입력 화면에서 저장했으면 그때 저장한 내용. */
    var entered by mutableStateOf<Card?>(null)
    var sentEntry: Card? = null
    /** 해지할지 묻는 카드의 상태. 다른 화면이나 다른 앱에 다녀와도 남는다. */
    val cancel = reply.cancel?.let(::CancelFlow)
    val cards get() = entered?.let(::listOf) ?: reply.cards
}

/** 비서에게 맡긴 말 하나. [over]가 있으면 기기가 이미 답한 말이라 그 답의 자리에 비서의 답을 놓는다. */
internal class Errand(val question: String, val over: Turn?, val purchaseOnly: Boolean = false) {
    /** 비서가 하고 있는 일 한 줄. 기기가 먼저 읽는 동안에는 없다. */
    var doing by mutableStateOf<String?>(null)
    var job: Job? = null
    /** 대화에 아직 없는 말. */
    val asking get() = question.takeIf { over == null }
}

/**
 * The one conversation of the app. It lives in memory only: never in a Bundle, a file or a log.
 * Leaving the screen keeps it, so an answer can be read next to the records it came from.
 * 비서의 요청은 화면이 아니라 [scope]에서 돈다. 화면을 돌리거나 다른 화면을 보아도 이어진다.
 */
class AssistantSession(private val scope: CoroutineScope = MainScope()) {
    internal val history = mutableStateListOf<Turn>()
    internal var topic by mutableStateOf<Topic?>(null)
    internal var input by mutableStateOf("")
    /** 쓰던 글과 섞지 않는다. 비서나 날짜가 바뀌면 새로 계산해야 한다. */
    internal var purchaseQuestion by mutableStateOf<String?>(null)
        private set
    /** 답을 받지 못했어도 문장은 나갔을 수 있다. 지울 때까지 기기에서만 처리했다고 표시하지 않는다. */
    internal var sentOut by mutableStateOf(false)
    /** 비서에게 물은 적이 있다. 비서를 끈 뒤에도 기록은 이미 나갔으므로 지울 때까지 그렇게 적는다. */
    internal var consulted by mutableStateOf(false)
    /** 비서가 답하고 있는 말. 늦게 온 답은 이것이 아직 그 말인지 보고 버린다. */
    internal var errand by mutableStateOf<Errand?>(null)
        private set
    private var secretary: Secretary? = null
    /** 연결이나 동의가 바뀔 때마다 는다. 앞에서 나눈 말을 새 비서에게 알려 주지 않는다. */
    private var term = 0
    internal fun currentTerm(turn: Turn) = turn.term == term
    internal var openedPlan: Any? = null
    internal var openedReview: Any? = null
    /** 캐릭터가 인사했는지. 다른 화면에 다녀오거나 휴대폰을 돌려도 처음처럼 다시 나타나지 않는다. */
    internal var greeted = false
    /** 캐릭터가 함께 기뻐한 기록의 수. 화면을 떠나 있는 동안 입력 화면에서 저장한 것도 돌아와서 센다. */
    internal var cheered = 0
    internal var generation by mutableIntStateOf(0)
        private set
    private var day: Long? = null
    private var demo: Boolean? = null

    fun preparePurchaseReview(question: String, today: Long, approved: Secretary): Boolean {
        if (waiting || approved !== secretary || question.isBlank() || holdsSecret(question, null)) return false
        enter(today, false)
        purchaseQuestion = question
        return true
    }

    internal fun dismissPurchaseReview() { purchaseQuestion = null }

    internal fun canReviewPurchase(question: String, approved: Secretary) =
        !waiting && secretary === approved && question == purchaseQuestion && !holdsSecret(question, null)

    /** 날짜가 바뀌면 "그건 언제야?"의 대상이 달라질 수 있어 이어 묻지 않는다. 둘러보기와 내 기록의 대화는 섞지 않는다. */
    internal fun enter(today: Long, example: Boolean) {
        if (demo != null && demo != example) clear()
        else if (day != null && day != today) {
            topic = null
            dismissPurchaseReview()
        }
        demo = example
        day = today
    }

    /** [over]가 대화에 있으면 그 자리에 놓는다. */
    internal fun add(turn: Turn, over: Turn? = null) {
        turn.term = term
        if (turn.failed?.secret == true) {
            turn.withheld = true
            history.takeWhile { it !== over }.forEach { it.withheld = true }
        }
        val at = history.indexOfFirst { it === over }
        if (at >= 0) {
            history[at] = turn
            return
        }
        if (history.size >= 30) history.removeAt(0)
        history.add(turn)
    }

    /** 지금 답하는 비서. 연결, 동의나 범위가 바뀌면 다른 비서이므로 하던 일을 멈춘다. */
    fun serve(next: Secretary?) {
        if (next === secretary) return
        dismissPurchaseReview()
        secretary = next
        term++
        stop()
    }

    /** 기기의 답은 본문을 빼고, 합계를 보내는 체험판은 앞뒤를 빼서 한 건이 드러날 수 있는 차례도 뺀다. */
    internal fun told(before: Turn?, now: Seen, share: Share, book: AgentBook? = null): List<Said> {
        val local by lazy { book?.localQuestions() }
        return history.takeWhile { it !== before }
            // 회사 비서에게는 비서와 실제로 주고받은 내용만 이어 보낸다. 기기에서 끝낸 질문은 뒤에도 제외한다.
            .filter { secretary != null && it.term == term && !it.withheld && (secretary?.relayed != true || it.written != null) }
            .flatMap { turn ->
                val reply = "${turn.reply.title}\n${turn.reply.detail}".trim()
                val old = turn.seen.noticed
                val original = turn.original
                val mentioned = when {
                    share.notices -> old
                    original != null -> original.noticed(old)
                    // 번호표가 없던 살펴보기라도 가게 이름과 카드가 없는 글은 그대로 이을 수 있다.
                    turn.question == null -> {
                        if (turn.cards.isNotEmpty() || old.about(reply).veiled.isNotEmpty()) return@flatMap emptyList()
                        Noticed(old.payments)
                    }
                    turn.written == null -> old.about(turn.question.orEmpty())
                    old.about("${turn.question}\n$reply").veiled.isNotEmpty() -> old
                    else -> Noticed(old.payments)
                }
                if (!now.noticed.mayRepeat(mentioned, share)) return@flatMap emptyList()
                if (!share.notices && book != null) {
                    val edited = turn.entered
                    if (original == null && turn.question != null && turn.written == null) {
                        turn.original = local?.invoke(turn.question)
                    } else if (original != null && edited != null && edited !== turn.sentEntry) {
                        turn.original = original.edited(edited, book)
                        turn.sentEntry = edited
                    }
                }
                val asked = turn.question?.let { Said(mine = true, it, original = turn.original) }
                val answer = if (turn.written != null) Said(mine = false, reply, turn.cards, turn.state.told.takeIf { turn.cards.isNotEmpty() }, turn.original)
                    else asked?.let { Said(mine = false, "앱이 답함") }
                listOfNotNull(asked, answer)
            }
    }

    internal fun start(question: String, over: Turn?, purchaseOnly: Boolean = false, answer: suspend (Errand) -> Unit) {
        val mine = Errand(question, over, purchaseOnly)
        errand = mine
        waiting = true
        mine.job = scope.launch {
            // 연결이나 동의가 바뀌면 요청이 스스로 끊긴다. 답하지 못한 것이 아니라 멈춘 것이다.
            val answered = try { answer(mine); true } catch (_: CancellationException) { false }
            if (errand === mine) if (answered) release() else stop()
        }
    }

    /** 화면을 먼저 비우고 요청을 끊는다. 물은 말은 쓰던 글이 없으면 입력란에 되돌린다. */
    internal fun stop() {
        val mine = errand ?: return
        release()
        if (!mine.purchaseOnly && input.isEmpty()) input = mine.asking.orEmpty()
        mine.job?.cancel()
    }

    private fun release() {
        errand = null
        waiting = false
    }

    /** 대화를 시작했는지. 처음 안내는 그 전에만 보여 준다. */
    val started get() = history.isNotEmpty()
    /** 물은 말의 답을 기다리는 중. 답이 나오기 전에 떠나면 물은 적이 없는 것과 같아서 [started]와 따로 둔다. */
    var waiting by mutableStateOf(false)
        internal set

    fun clear() {
        stop()
        dismissPurchaseReview()
        history.clear()
        topic = null
        input = ""
        sentOut = false
        consulted = false
        cheered = 0
        waiting = false
        generation++
    }
}
