package io.github.xkg4real.leap.assistant.ui

import android.content.Context
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.flow.collectLatest

/** 휴대폰 설정에서 애니메이션을 껐는지. */
val Context.still get() = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f

/** 점 세 개를 이만큼은 보여 준다. 기기 안의 답은 거의 바로 나온다. */
internal const val TYPING_MILLIS = 500L

/** 화면을 그리는 시계로 잰다. 애니메이션 배율이 달라도 길어지지 않고, 시험에서는 시험의 시계를 따라간다. */
internal suspend fun typingPause() {
    val start = withFrameMillis { it }
    do { val now = withFrameMillis { it } } while (now - start < TYPING_MILLIS)
}

// 길이와 빠르기는 사용자가 보낸 영상의 1/30초 장면에서 말풍선의 폭을 재어 맞췄다.
internal const val SEND = 230
/** 보낸 말이 떠난 다음에 점이 나온다. */
private const val DOTS_AFTER = 80
private const val DOTS = 170
internal const val ANSWER = 240
private const val STEP = 40
private const val POP = 170
/** 이보다 뒤에 나올 것은 함께 나온다. 오래 기다리게 하지 않는다. */
private const val LAST = 7
internal val leap = CubicBezierEasing(.4f, 0f, .1f, 1f)
internal val unfold = CubicBezierEasing(.25f, .8f, .3f, 1f)

/** 한 번 흐르고 멈추는 시계. [wait]만큼 지난 뒤에 시작한다. 다 흐른 뒤에는 끝난 모습이라 나중에 생긴 것은 움직이지 않는다. */
internal class Clock(running: Boolean, wait: Int = 0) {
    private var millis by mutableFloatStateOf(if (running) -wait.toFloat() else Float.POSITIVE_INFINITY)

    val done get() = millis.isInfinite()

    fun part(from: Int, length: Int, easing: Easing = unfold) = easing.transform(((millis - from) / length).coerceIn(0f, 1f))

    /** 점 세 개가 나타난 정도. [behind]면 보낸 말이 떠난 뒤에 나온다. */
    fun dots(behind: Boolean) = part(if (behind) DOTS_AFTER else 0, DOTS)

    /** 답이 자리 잡은 뒤 [order]번째로 튀어나온 정도. */
    fun pop(order: Int) = part(ANSWER + STEP * order.coerceAtMost(LAST), POP)

    suspend fun run(until: Int) {
        if (done) return
        animate(millis, until.toFloat(), animationSpec = tween(until - millis.toInt(), easing = LinearEasing)) { value, _ -> millis = value }
        millis = Float.POSITIVE_INFINITY
    }
}

@Composable
internal fun Run(place: Place) {
    LaunchedEffect(place.sent) { place.sent.run(DOTS_AFTER + DOTS) }
    LaunchedEffect(place.answer) { place.answer.run(ANSWER + STEP * LAST + POP) }
}

/** 놓인 자리가 바뀌면 앞의 자리에서 출발해 새 자리로 간다. 가는 중에 또 바뀌면 지금 보이는 데서 이어 간다. */
internal class Push {
    private var from by mutableFloatStateOf(0f)
    private var run by mutableFloatStateOf(1f)
    private var starts by mutableIntStateOf(0)
    var last = Float.NaN
    val offset get() = from * (1 - run)

    fun placed(at: Float, moving: Boolean) {
        if (moving && !last.isNaN() && at != last) {
            from = offset + last - at
            run = 0f
            starts++
        }
        last = at
    }

    suspend fun follow(moves: Moves) = snapshotFlow { starts }.collectLatest {
        if (it > 0) animate(0f, 1f, animationSpec = if (moves.sending) tween(SEND, easing = leap) else tween(ANSWER, easing = unfold)) { value, _ -> run = value }
    }
}

/** 대화가 달라져서 생긴 움직임만 부드럽게 잇는다. 손으로 밀거나 글자판이 올라올 때는 그대로 따라간다. */
internal class Moves(private val still: Boolean) {
    private var cause: Any? = null
    var fresh = false
        private set
    var sending = false
        private set
    val scrolled = Push()

    fun notice(change: Any, sending: Boolean) {
        if (cause != null && cause != change && !still) {
            fresh = true
            this.sending = sending
        }
        cause = change
    }

    /** 새 말은 바뀐 장면에서 놓이고, 맨 아래로 맞추는 일은 그다음 장면에서 끝난다. */
    suspend fun settle() {
        repeat(4) { withFrameNanos { } }
        fresh = false
    }
}

/** 앞의 말들이 함께 밀려 올라간다. [new]인 동안에는 스스로 나타나므로 함께 밀리지 않는다. */
@Composable
internal fun Modifier.pushed(moves: Moves, push: Push = remember { Push() }, new: () -> Boolean = { false }): Modifier {
    LaunchedEffect(push) { push.follow(moves) }
    return layout { measurable, constraints ->
        val content = measurable.measure(constraints)
        layout(content.width, content.height) {
            coordinates?.let { push.placed(it.positionInParent().y, moves.fresh) }
            content.placeWithLayer(0, 0) { translationY = push.offset - if (new()) moves.scrolled.offset else 0f }
        }
    }
}

/** 새 말을 보이려고 맨 아래로 옮길 때 한 번에 건너뛰지 않는다. */
@Composable
internal fun Modifier.gliding(moves: Moves, scroll: ScrollState): Modifier {
    LaunchedEffect(moves) { moves.scrolled.follow(moves) }
    return layout { measurable, constraints ->
        val content = measurable.measure(constraints)
        layout(content.width, content.height) {
            moves.scrolled.placed(-scroll.value.toFloat(), moves.fresh)
            content.placeWithLayer(0, 0) { translationY = moves.scrolled.offset }
        }
    }
}

/** 보낸 말풍선은 오른쪽 아래 모서리에서 커진다. 고른 선택지에서 왔으면 그 자리와 크기에서 출발한다. */
internal fun Modifier.sending(clock: Clock, from: Rect?) = layout { measurable, constraints ->
    val bubble = measurable.measure(constraints)
    layout(bubble.width, bubble.height) {
        val here = coordinates
        bubble.placeWithLayer(0, 0) {
            val grown = clock.part(0, SEND, leap)
            if (grown == 1f) return@placeWithLayer
            val away = 1 - grown
            scaleX = lerp(if (from == null) 0f else from.height / size.height, 1f, grown)
            scaleY = scaleX
            if (from != null && here != null && here.isAttached) {
                val at = here.positionInRoot()
                transformOrigin = TransformOrigin(0f, 0f)
                translationX = (from.left - at.x) * away
                translationY = (from.top - at.y) * away
            } else {
                transformOrigin = TransformOrigin(1f, 1f)
                // 점 세 개가 들어올 자리만큼 아래에서 올라와, 먼저 있던 말과 겹치지 않는다.
                translationY = (24.sp.toPx() + 30.dp.toPx()) * away
            }
        }
    }
}

/** 글자를 왼쪽부터 또렷하게 한다. 흐리게 하는 효과는 Android 12부터 있고, 그 전에는 옅은 데서 짙어지기만 한다. */
internal fun Modifier.revealing(clock: Clock) = graphicsLayer {
    if (clock.part(0, ANSWER) < 1f) compositingStrategy = CompositingStrategy.Offscreen
}.drawWithContent {
    drawContent()
    val shown = clock.part(0, ANSWER, LinearEasing)
    if (shown < 1f) {
        val edge = lerp(-.55f, 1f, shown) * size.width
        drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Transparent), edge, edge + size.width * .55f), blendMode = BlendMode.DstIn)
    }
}.graphicsLayer {
    val blurred = (1 - clock.part(0, ANSWER)) * 7.dp.toPx()
    renderEffect = if (Build.VERSION.SDK_INT >= 31 && blurred > .3f) BlurEffect(blurred, blurred, TileMode.Decal) else null
}

/** [order]번째로 튀어나온다. */
internal fun Modifier.popping(clock: Clock, order: Int) = graphicsLayer {
    val shown = clock.pop(order)
    alpha = shown
    scaleX = lerp(.88f, 1f, shown)
    scaleY = scaleX
    transformOrigin = TransformOrigin(0f, .5f)
}

/** 안에 있는 것이 저마다 나온다. */
internal const val EACH = "each"

/** 답 아래에 붙는 것들. 답이 자리 잡은 뒤 위에서부터 하나씩 튀어나온다. 자리는 처음부터 잡아 두어 나올 때마다 밀리지 않는다. */
@Composable
internal fun Following(clock: Clock, modifier: Modifier = Modifier, content: @Composable () -> Unit) = Layout(content, modifier) { measurables, constraints ->
    val each = measurables.map { it.measure(constraints.copy(minWidth = 0, minHeight = 0)) }
    val gap = 8.dp.roundToPx()
    // 떠나는 중인 것은 자리를 차지하지 않는다.
    layout(each.maxOfOrNull { it.width } ?: 0, each.sumOf { if (it.height > 0) it.height + gap else 0 }) {
        var y = 0
        each.forEachIndexed { order, one ->
            if (measurables[order].layoutId == EACH) one.place(0, y + gap) else one.placeWithLayer(0, y + gap) {
                val shown = clock.pop(order)
                alpha = shown
                scaleX = lerp(.88f, 1f, shown)
                scaleY = scaleX
                transformOrigin = TransformOrigin(0f, .5f)
            }
            if (one.height > 0) y += one.height + gap
        }
    }
}

/** 고르지 않은 것은 옅어지며 사라진다. 자리는 바로 비워 새 말이 기다리지 않는다. */
@Composable
internal fun Leaving(gone: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    var seen by remember { mutableFloatStateOf(if (gone) 0f else 1f) }
    LaunchedEffect(gone) { if (gone) animate(seen, 0f, animationSpec = tween(90)) { value, _ -> seen = value } else seen = 1f }
    val left by remember { derivedStateOf { seen == 0f } }
    if (gone && left) return
    Layout(content, if (gone) modifier.clearAndSetSemantics { } else modifier) { measurables, constraints ->
        val each = measurables.map { it.measure(constraints) }
        layout(each.maxOfOrNull { it.width } ?: 0, if (gone) 0 else each.maxOfOrNull { it.height } ?: 0) {
            each.forEach { one -> one.placeWithLayer(0, 0) { alpha = if (gone) seen else 1f } }
        }
    }
}
