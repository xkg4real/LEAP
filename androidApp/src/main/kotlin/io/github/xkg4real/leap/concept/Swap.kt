package io.github.xkg4real.leap.concept

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.ui.Feel
import io.github.xkg4real.leap.assistant.ui.still
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * 떠나는 내용은 보이기만 한다. 옛 내용과 새 내용이 함께 읽히거나, 사라지는 것이 눌리지 않게 한다.
 * 닿는 순간만 가로채므로 그 위에서 시작한 밀기는 화면이 그대로 받는다.
 */
private val leaving = Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { if (it.changedToDown()) it.consume() }
    }
}

/** 이 내용이 떠나는 중이면 만질 수 없게 한다. */
internal val AnimatedVisibilityScope.touch: Modifier
    get() = if (transition.targetState == EnterExitState.PostExit) leaving else Modifier

/** 내용의 높이. 아래의 카드들이 함께 움직이므로 튕기지 않는다. */
private val height = spring(1f, 400f, IntSize.VisibilityThreshold)

/** 새 내용은 조금 아래에서 떠오르고 옛 내용은 먼저 옅어진다. 카드의 그림자가 잘리지 않게 그림마다 옅게 한다. */
@Composable
private fun AnimatedVisibilityScope.fading(): Modifier {
    val shown = transition.animateFloat({ tween(if (targetState == EnterExitState.PostExit) 80 else 160) }, label = "Fade") {
        if (it == EnterExitState.Visible) 1f else 0f
    }
    val below = transition.animateFloat({ tween(240, easing = settle) }, label = "Rise") { if (it == EnterExitState.PreEnter) 1f else 0f }
    return touch.graphicsLayer {
        alpha = shown.value
        translationY = 8.dp.toPx() * below.value
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/** [state]가 바뀌면 내용을 갈아 끼우고 높이가 따라간다. 카드 안이면 [clip]으로 줄어든 높이 밖의 줄을 자른다. */
@Composable
internal fun <T> Swap(state: T, id: (T) -> Any? = { it }, clip: Boolean = false, content: @Composable ColumnScope.(T) -> Unit) {
    if (LocalContext.current.still) return Column(Modifier.fillMaxWidth()) { key(id(state)) { content(state) } }
    AnimatedContent(state, contentKey = id, transitionSpec = {
        (EnterTransition.None togetherWith ExitTransition.None).using(SizeTransform(clip) { _, _ -> height })
    }, label = "Swap") { shown ->
        Column(Modifier.fillMaxWidth().then(fading())) { content(shown) }
    }
}

/** 펼치고 접는 내용. 접을 때는 옅어진 뒤 자리가 닫힌다. */
@Composable
internal fun Unfold(open: Boolean, content: @Composable ColumnScope.() -> Unit) {
    if (LocalContext.current.still) {
        if (open) Column(Modifier.fillMaxWidth(), content = content)
        return
    }
    AnimatedVisibility(open, enter = expandVertically(height, Alignment.Top), exit = shrinkVertically(height, Alignment.Top), label = "Unfold") {
        Column(Modifier.fillMaxWidth().then(fading()), content = content)
    }
}

/** 달을 넘기는 움직임. 새 달이 [side]쪽(다음 달이면 1)에서 들어오고 있던 달은 반대쪽으로 비킨다. */
internal fun turning(side: Int, still: Boolean) =
    if (still) ContentTransform(EnterTransition.None, ExitTransition.None, sizeTransform = null)
    else ContentTransform(
        slideInHorizontally(tween(280, easing = settle)) { side * it / 3 } + fadeIn(tween(180)),
        slideOutHorizontally(tween(280, easing = settle)) { -side * it / 3 } + fadeOut(tween(90)),
        sizeTransform = SizeTransform { _, _ -> height },
    )

/**
 * 말만 바뀌는 자리. 새 말이 아래에서, [sideways]면 [key]가 커진 쪽에서 들어온다.
 * 글자를 겹쳐 놓지 않고 같은 자리의 말을 바꾸므로 화면 읽기는 새 말을 한 번만 알린다. 먼저 있던 말은 그림으로만 남아 옅어진다.
 */
@Composable
internal fun <T : Comparable<T>> Modifier.arriving(key: T, sideways: Boolean = false): Modifier {
    val still = LocalContext.current.still
    val last = remember { mutableListOf(key) }
    val side = remember(key) { key.compareTo(last[0]).coerceIn(-1, 1).also { last[0] = key } }
    val millis = remember(key) { Animatable(if (side == 0 || still) ARRIVAL else 0f) }
    LaunchedEffect(millis) { millis.animateTo(ARRIVAL, tween(ARRIVAL.toInt(), easing = LinearEasing)) }
    val pictures = listOf(rememberGraphicsLayer(), rememberGraphicsLayer())
    val turns = remember { intArrayOf(0) }
    val turn = remember(key) { turns[0]++ % 2 }
    // 두 말이 고르게 바뀌어야 잠깐 비어 보이지 않는다.
    return drawWithContent {
        val left = 1 - millis.value / 80
        if (left > 0) drawLayer(pictures[1 - turn].apply { alpha = left })
        drawContent()
    }.graphicsLayer {
        val away = 1 - settle.transform(millis.value / ARRIVAL)
        alpha = (millis.value / 160).coerceAtMost(1f)
        if (sideways) translationX = 24.dp.toPx() * side * away else translationY = 8.dp.toPx() * away
    }.drawWithContent {
        val picture = pictures[turn].apply { alpha = 1f }
        picture.record { this@drawWithContent.drawContent() }
        drawLayer(picture)
    }
}

/** 새 말이 자리를 잡기까지의 시간. */
private const val ARRIVAL = 240f

/** 고른 표시. 손으로 고른 자리에서 작게 나타나 제 크기가 되고, 놓인 자리에서는 바로 옅어진다. */
internal class Pick(chosen: Boolean) {
    private val scale = Animatable(if (chosen) 1f else SMALL)
    private val strength = Animatable(if (chosen) 1f else 0f)
    /** 표시가 짙어진 정도. */
    val shown get() = strength.value

    suspend fun turn(chosen: Boolean, still: Boolean) {
        val goal = if (chosen) 1f else 0f
        if (strength.targetValue == goal) return
        if (still) {
            scale.snapTo(1f)
            strength.snapTo(goal)
        } else coroutineScope {
            launch { strength.animateTo(goal, tween(if (chosen) 60 else 100)) }
            if (chosen) scale.animateTo(1f, Feel.medium()) else scale.animateTo(SMALL, snap(100))
        }
    }

    fun DrawScope.mark(draw: DrawScope.(alpha: Float) -> Unit) {
        if (shown > 0f) scale(scale.value) { draw(shown) }
    }

    private companion object { const val SMALL = .8f }
}

@Composable
internal fun rememberPick(chosen: Boolean): Pick {
    val still = LocalContext.current.still
    val pick = remember { Pick(chosen) }
    LaunchedEffect(chosen) { pick.turn(chosen, still) }
    return pick
}
