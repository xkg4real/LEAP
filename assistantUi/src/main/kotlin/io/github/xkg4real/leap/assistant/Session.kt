package io.github.xkg4real.leap.assistant

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 확인 카드가 지금 어디까지 왔는지. */
internal enum class CardState { WAITING, SAVING, SAVED, UNDONE, DECLINED, REPLACED, FAILED }

/** 답을 만들 때의 기록. 지금 기록과 다르면 화면에서 알려 준다. */
internal data class Seen(val ledger: List<Any?>, val detected: List<Any?>)

/** Each turn owns its draft selection, even if the same question is repeated. 단추로 되돌린 뒤의 답에는 [question]이 없다. */
internal class Turn(
    val question: String?, val reply: Reply, val seen: Seen, val previous: Topic?,
    /** 바깥에서 해석한 답이면 그 회사와, 어떤 질문으로 읽었는지. 답하지 않는 주제로 읽었으면 [readAs]가 없다. */
    val provider: String? = null, val readAs: String? = null,
    /** 가린 문장을 바깥에 맡긴 답이다. 금액과 날짜는 이 휴대폰에서 채웠다. */
    val filled: Boolean = false,
    /** 직접 적어 물은 말. 누른 추천 질문이나 카드에 답한 "응"은 외부 AI로 다시 읽을 까닭이 없다. */
    val typed: Boolean = false,
) {
    var state by mutableStateOf(CardState.WAITING)
    var problem by mutableStateOf<String?>(null)
    var undo by mutableStateOf<(((Boolean) -> Unit) -> Unit)?>(null)
    /** 카드의 단추 대신 입력 화면에서 저장했으면 그때 저장한 내용. */
    var entered by mutableStateOf<Card?>(null)
    val cards get() = entered?.let(::listOf) ?: reply.cards
}

/**
 * The one conversation of the app. It lives in memory only: never in a Bundle, a file or a log.
 * Leaving the screen keeps it, so an answer can be read next to the records it came from.
 */
class AssistantSession {
    internal val history = mutableStateListOf<Turn>()
    internal var topic by mutableStateOf<Topic?>(null)
    internal var input by mutableStateOf("")
    /** 답을 받지 못했어도 문장은 나갔을 수 있다. 지울 때까지 기기에서만 처리했다고 표시하지 않는다. */
    internal var sentOut by mutableStateOf(false)
    internal var openedPlan: Any? = null
    /** 캐릭터가 인사했는지. 다른 화면에 다녀오거나 휴대폰을 돌려도 처음처럼 다시 나타나지 않는다. */
    internal var greeted = false
    /** 캐릭터가 함께 기뻐한 기록의 수. 화면을 떠나 있는 동안 입력 화면에서 저장한 것도 돌아와서 센다. */
    internal var cheered = 0
    internal var generation by mutableIntStateOf(0)
        private set
    private var day: Long? = null
    private var demo: Boolean? = null

    /** 날짜가 바뀌면 "그건 언제야?"의 대상이 달라질 수 있어 이어 묻지 않는다. 둘러보기와 내 기록의 대화는 섞지 않는다. */
    internal fun enter(today: Long, example: Boolean) {
        if (demo != null && demo != example) clear()
        else if (day != null && day != today) topic = null
        demo = example
        day = today
    }

    internal fun add(turn: Turn) {
        if (history.size >= 30) history.removeAt(0)
        history.add(turn)
    }

    /** 대화를 시작했는지. 처음 안내는 그 전에만 보여 준다. */
    val started get() = history.isNotEmpty()
    /** 물은 말의 답을 기다리는 중. 답이 나오기 전에 떠나면 물은 적이 없는 것과 같아서 [started]와 따로 둔다. */
    var waiting by mutableStateOf(false)
        internal set

    fun clear() {
        history.clear()
        topic = null
        input = ""
        sentOut = false
        cheered = 0
        waiting = false
        generation++
    }
}
