package io.github.xkg4real.leap.browser

import android.os.SystemClock
import io.github.xkg4real.leap.browse.Approval
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.browse.CancelDesk
import io.github.xkg4real.leap.browse.HandOver
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** 지금 화면을 움직이는 쪽. */
internal sealed interface Turn {
    /** 비서가 보고 누른다. */
    data object Agent : Turn
    /** 사용자가 한다. 비서는 화면을 보지도 누르지도 않는다. */
    data class User(
        val title: String, val body: String,
        /** 비서가 화면에서 읽은 짧은 글. */
        val note: String? = null,
        /** 비밀번호나 인증번호를 적을 수 있는 때. 이때만 화면을 찍지 못하게 한다. */
        val secret: Boolean = false,
    ) : Turn
    /** 해지 단추를 누르기 전에 묻는다. 같은 내용을 다시 물어도 앞의 물음과 다른 것이다. */
    class Asking(val ask: Approval) : Turn
    /** 비서가 할 일은 끝났다. 화면은 사용자가 닫을 때까지 그대로 둔다. */
    data class Over(val end: BrowseEnd) : Turn
}

/** 사이트가 띄운 확인 창이나 다른 앱을 열지 묻는 말. 답할 때까지 비서도 기다린다. */
internal class Question(val title: String, val text: String, val yes: String, /** 알리기만 하면 null이다. */ val no: String?, val answer: (Boolean) -> Unit)

/** 비서와 사용자가 화면 하나를 번갈아 쓰게 한다. 승인은 이 앱의 단추로만 받고, 비서의 말이나 뒤로 가기는 승인이 아니다. */
internal class BrowserDesk : CancelDesk {
    val turn = MutableStateFlow<Turn>(Turn.Agent)
    val doing = MutableStateFlow("해지 화면을 열고 있어요")
    val question = MutableStateFlow<Question?>(null)
    /** 막은 일을 알리는 한 줄. */
    val notice = MutableStateFlow<String?>(null)
    private var answer: CompletableDeferred<Boolean>? = null
    /** 비서가 부탁하고 답을 기다리는지. 사용자가 스스로 넘겨받은 것이면 아니다. */
    val waiting get() = answer != null

    override fun doing(what: String) { doing.value = what }

    override suspend fun handOver(why: HandOver, note: String?) = ask(when (why) {
        HandOver.LOGIN -> Turn.User("로그인해 주세요", "비밀번호는 이 사이트에 직접 넣어요. 그동안 비서는 화면을 보지 않아요. 마치면 이어서 맡겨 주세요.", note, secret = true)
        HandOver.VERIFY -> Turn.User("본인 확인을 해 주세요", "인증번호나 사람 확인은 비서가 대신하지 않아요. 그동안 비서는 화면을 보지 않아요.", note, secret = true)
        HandOver.CHOICE -> Turn.User("직접 골라 주세요", "필수 해지 사유는 직접 골라 주세요. 할인이나 일시중지를 고르면 해지되지 않을 수 있어요.", note)
        HandOver.LOST -> Turn.User("길을 찾지 못했어요", "해지하는 화면까지 직접 가면 그다음부터 이어서 할 수 있어요.", note)
    })

    override suspend fun approve(ask: Approval) = ask(Turn.Asking(ask))

    private suspend fun ask(next: Turn): Boolean = withContext(Dispatchers.Main.immediate) {
        untilMine()
        val wait = CompletableDeferred<Boolean>()
        answer = wait
        turn.value = next
        try {
            wait.await()
        } finally {
            answer = null
            if (turn.value == next) turn.value = Turn.Agent
        }
    }

    /** 사용자가 화면을 쓰는 동안 비서가 기다린 밀리초. 비서의 시간 한도에서 뺀다. */
    var held = 0L
        private set

    /** 비서가 움직여도 되는 때까지 기다린다. 기다렸으면 true이고, 그사이 화면이 달라졌을 수 있다. */
    suspend fun untilMine(): Boolean {
        fun mine(turn: Turn, question: Question?) = turn == Turn.Agent && question == null
        if (mine(turn.value, question.value)) return false
        val from = SystemClock.elapsedRealtime()
        combine(turn, question, ::mine).first { it }
        held += SystemClock.elapsedRealtime() - from
        return true
    }

    /** 비서가 움직이고 있을 때만 넘겨받는다. */
    fun take(why: Turn.User = TAKEN): Boolean = (turn.value == Turn.Agent).also { if (it) turn.value = why }

    /** 비서가 부탁한 일이거나 묻는 말이면 그 답이 되고, 사용자가 스스로 가져간 것이면 비서가 이어서 한다. */
    fun reply(yes: Boolean) {
        notice.value = null
        val asked = answer
        if (asked == null && !(yes && turn.value is Turn.User)) return
        turn.value = Turn.Agent
        asked?.complete(yes)
    }

    /** 앞의 물음에 아직 답하지 않았으면 묻지 않는다. */
    fun raise(next: Question): Boolean = (question.value == null).also { if (it) question.value = next }

    fun answer(yes: Boolean) {
        val asked = question.value ?: return
        question.value = null
        asked.answer(yes)
    }

    /** 마지막 결과는 하나다. 먼저 정해진 것을 바꾸지 않는다. */
    fun over(end: BrowseEnd) {
        answer(false)
        if (turn.value !is Turn.Over) turn.value = Turn.Over(end)
    }

    companion object {
        // 이때도 사용자가 로그인할 수 있다.
        val TAKEN = Turn.User("직접 하는 중이에요", "비서는 멈췄어요. 이어서 맡기면 지금 화면부터 다시 봐요.", secret = true)
        val AWAY = Turn.User("앱을 내린 사이 멈췄어요", "비서에게 이어서 맡길까요?", secret = true)
        val OFFLINE = Turn.User("화면을 열지 못했어요", "인터넷 연결을 확인해 주세요. 이어서 맡기면 화면을 다시 열어요.")
    }
}
