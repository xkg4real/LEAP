package io.github.xkg4real.leap.assistant.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import io.github.xkg4real.leap.assistant.Turn

/** 보낸 말과 그 답이 놓인 자리. 점 세 개가 답으로 바뀌어도 같은 자리라서 말풍선이 이어서 늘어난다. */
internal class Place(
    turn: Turn?, val sent: Clock, answer: Clock,
    /** 고른 선택지가 있던 곳. 보낸 말풍선이 여기서 출발한다. */
    val from: Rect? = null,
    /** 보낸 말이 함께 있는지. 있으면 점 세 개가 그 뒤에 나온다. */
    val asked: Boolean = true,
) {
    var turn by mutableStateOf(turn)
        private set
    var answer by mutableStateOf(answer)
        private set
    /** 대화 안에서의 높낮이와, 이 자리 안에서 답 말풍선의 높낮이. */
    val push = Push()
    val bubble = Push()
    /** 지금 말풍선의 크기와, 답으로 늘어나기 전의 크기. */
    var size = IntSize.Zero
    var before = IntSize.Zero
    var height by mutableIntStateOf(0)

    fun answered(turn: Turn, waiting: Place, moving: Boolean) {
        before = waiting.size
        if (waiting !== this) bubble.last = waiting.push.last + waiting.bubble.last - push.last
        this.turn = turn
        answer = Clock(moving)
    }
}

/** 대화의 말마다 자리를 정한다. 화면을 열 때 이미 있던 말은 멈춘 채로 둔다. */
internal class Places(private val still: Boolean) {
    private var places: List<Place>? = null
    private var arrived = false
    /** 방금 누른 선택지가 있던 곳. 바로 이어서 보낸 말이 가져간다. */
    var picked: Rect? = null

    /** 단추로 되돌리면 물은 말 없이 답이 붙는다. 앞의 카드가 밀려 올라가고 취소선이 보인 뒤에 나온다. */
    private fun after(turn: Turn, moving: Boolean) = Place(turn, Clock(moving, 160), Clock(moving, 160), asked = turn.question != null)

    /** [asking]은 답을 기다리는 말이다. 이미 한 말을 바깥에 맡기고 기다릴 때는 없다. */
    fun follow(history: List<Turn>, waiting: Boolean, asking: String?): List<Place> {
        val known = places.orEmpty()
        val moving = places != null && !still
        val open = known.lastOrNull()?.takeIf { it.turn == null }
        if (!waiting) arrived = false
        val next = history.mapTo(mutableListOf()) { turn ->
            known.find { it.turn === turn } ?: run {
                // 바깥의 답은 앞의 답을 대신한다. 물은 말은 그대로 있다.
                val replaced = known.lastOrNull { it.turn != null }?.takeIf { it.turn !in history && it.turn?.question == turn.question && asking == null }
                val place = replaced ?: open?.takeIf { it.turn == null } ?: return@run after(turn, moving)
                if (open != null) arrived = true
                place.apply { answered(turn, open ?: this, moving) }
            }
        }
        // 답을 놓은 뒤에도 기다림이 한 장면 늦게 끝날 수 있다. 점을 다시 내놓지 않는다.
        if (waiting && !arrived) next += open ?: Place(null, Clock(moving), Clock(false), picked, asking != null)
        picked = null
        places = next
        return next
    }
}
