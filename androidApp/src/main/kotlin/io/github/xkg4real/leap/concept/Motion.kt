package io.github.xkg4real.leap.concept

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.ui.still
import kotlinx.coroutines.flow.first

/** 빠르게 시작해 천천히 멈춘다. 들어오는 화면과 자라는 막대가 함께 쓴다. */
internal val settle = CubicBezierEasing(.2f, .7f, .2f, 1f)

/** 여는 장면이 있으면 띠가 비켜나 화면이 반쯤 보일 때까지 기다린다. */
internal suspend fun Launch?.awaitReveal() {
    if (this != null) snapshotFlow { revealed }.first { it }
}

/**
 * 새로 연 화면의 카드가 위에서부터 차례로 떠오르는 시계.
 * [again]은 아래 메뉴로 다시 연 화면이다. 매일 여러 번 보므로 이미 또렷한 카드가 짧게만 떠오른다.
 */
internal class Entrance(running: Boolean, private val again: Boolean = false) {
    private var millis by mutableFloatStateOf(if (running) 0f else Float.POSITIVE_INFINITY)
    private var claimed = 0
    private var bare: Boolean? = null
    private val lift = if (again) 12.dp else 24.dp
    private val rise = if (again) 220 else 420
    private val step = if (again) 25 else 45

    /** 움직일 것이 남아 있지 않다. 물어본 카드나 화면을 시계가 갈 때마다 다시 만들지 않는다. */
    val done get() = Snapshot.withoutReadObservation { millis.isInfinite() }

    /** 다섯째부터는 넷째와 함께 나온다. 다 떠오른 뒤에 생긴 카드는 차례가 없다. */
    fun claim() = if (done || bare == true) null else minOf(claimed++, CARDS - 1)

    /** 첫 장면을 놓을 때까지 카드가 하나도 없었는지. 그런 화면은 내용 전체가 카드 한 장처럼 떠오르고, 뒤에 생긴 카드는 따로 움직이지 않는다. */
    fun bare() = bare ?: (claimed == 0).also { bare = it }

    /** 또렷해진 정도. 자리보다 훨씬 먼저 다 차서, 또렷한 카드가 10dp쯤 더 올라오는 것이 보인다. */
    fun shown(order: Int) = if (again) 1f else ((millis - order * step) / FADE).coerceIn(0f, 1f)

    /** 제자리까지 남은 높이. */
    fun below(order: Int) = lift * (1 - LinearOutSlowInEasing.transform(((millis - order * step) / rise).coerceIn(0f, 1f)))

    suspend fun run(launch: Launch?) {
        if (millis.isInfinite()) return
        val scene = launch?.takeUnless { it.over }
        scene.awaitReveal()
        val whole = rise + step * (CARDS - 1)
        // 카드는 여는 장면이 끝난 뒤까지 이어서 떠오른다. 그 전에 장면을 건너뛰면 카드도 바로 놓인다.
        if (scene?.skipped != true) animate(0f, whole.toFloat(), animationSpec = tween(whole, easing = LinearEasing)) { value, _ -> millis = value }
        millis = Float.POSITIVE_INFINITY
    }

    private companion object {
        const val CARDS = 4
        const val FADE = 100
    }
}

internal val LocalEntrance = staticCompositionLocalOf<Entrance?> { null }

/** 처음 들어올 때만 움직인다. 뒤로 가거나 화면을 돌려 다시 만들면 그대로 있다. [again]이면 전에 본 화면도 짧게 떠오른다. */
@Composable
internal fun rememberEntrance(plain: Boolean, again: Boolean = false): Entrance {
    var entered by rememberSaveable { mutableStateOf(false) }
    val still = LocalContext.current.still
    val launch = LocalLaunch.current
    val entrance = remember { Entrance((!entered || again) && !plain && !still, again = entered) }
    LaunchedEffect(entrance) {
        entered = true
        entrance.run(launch)
    }
    return entrance
}

/** 카드가 아래에서 조금 올라오며 나타난다. 그림자가 잘리지 않게 겹쳐 그리는 대신 그림마다 옅게 한다. */
@Composable
internal fun Modifier.rising(): Modifier {
    val entrance = LocalEntrance.current ?: return this
    val order = remember(entrance) { entrance.claim() } ?: return this
    val launch = LocalLaunch.current
    val covered = remember(entrance) { Snapshot.withoutReadObservation { launch?.over == false } }
    val card = graphicsLayer { rise(entrance, order) }
    // 띠가 먼저 비켜난 자리에 아직 나타나지 않은 카드가 있다. 보이지 않는 것이 눌리지 않게 한다.
    return if (!covered) card else card.pointerInput(entrance) {
        awaitPointerEventScope {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (entrance.shown(order) == 0f) down.consume()
        }
    }
}

/** 카드가 없는 화면은 내용 전체가 첫 카드처럼 한 번 떠오른다. */
@Composable
internal fun Modifier.risingWhole(): Modifier {
    val entrance = LocalEntrance.current ?: return this
    if (remember(entrance) { entrance.done }) return this
    return graphicsLayer { if (entrance.bare()) rise(entrance, 0) }
}

private fun GraphicsLayerScope.rise(entrance: Entrance, order: Int) {
    alpha = entrance.shown(order)
    translationY = entrance.below(order).toPx()
    compositingStrategy = CompositingStrategy.ModulateAlpha
}

/**
 * 아래 메뉴로 바꾼 화면의 내용은 메뉴의 방향에서 밀려 들어온다. 머리글과 바탕은 움직이지 않는다. 옅어지고 짙어지는 것은 화면 전환이 맡는다.
 * [step]은 오른쪽 메뉴로 가면 1, 왼쪽이면 -1, 메뉴를 고른 것이 아니면 0이다.
 */
@Composable
internal fun Modifier.sidling(step: Int): Modifier {
    if (step == 0) return this
    val page = LocalMotion.current?.visibility?.transition ?: return this
    val shown = page.animateFloat({ tween(280, easing = LinearOutSlowInEasing) }, label = "Tab") { if (it == EnterExitState.PreEnter) 0f else 1f }
    return graphicsLayer { translationX = 28.dp.toPx() * step * (1 - shown.value) }
}

/** 처음 보일 때 바닥에서 자라는 그래프. */
internal class Growth(private val done: Boolean) {
    private val grown = Animatable(if (done) 1f else 0f)
    private var seen by mutableStateOf(false)

    /** [order]번째 막대가 자란 정도. 뒤의 막대가 조금 늦게 따라온다. [count]는 모두 몇 개인지다. */
    fun of(order: Int = 0, count: Int = 1): Float {
        val lag = if (count > 1) .35f * order / (count - 1) else 0f
        return settle.transform(((grown.value - lag) / (1 - if (count > 1) .35f else 0f)).coerceIn(0f, 1f))
    }

    /** 그래프의 40%가 보이면 자라기 시작한다. */
    val watched = if (done) Modifier else Modifier.onVisibilityChanged(minFractionVisible = .4f) { if (it) seen = true }

    suspend fun run(launch: Launch?) {
        if (done) return
        snapshotFlow { seen }.first { it }
        launch.awaitReveal()
        grown.animateTo(1f, tween(520, easing = LinearEasing))
    }
}

/** 바닥에서 밀려 나오는 막대. [dx]와 [dy]는 바닥이 있는 쪽이다. 늘이지 않으므로 둥근 모서리가 눌리지 않는다. */
internal fun Modifier.growing(growth: Growth, dx: Int = 0, dy: Int = 0, order: Int = 0, count: Int = 1) = drawWithContent {
    val hidden = 1 - growth.of(order, count)
    if (hidden == 0f) drawContent()
    else clipRect { translate(dx * size.width * hidden, dy * size.height * hidden) { this@drawWithContent.drawContent() } }
}

/** 한 번 자란 그래프는 뒤로 갔다 오거나 밀어서 지나가도 다시 자라지 않는다. */
@Composable
internal fun rememberGrowth(): Growth {
    var done by rememberSaveable { mutableStateOf(false) }
    val still = LocalContext.current.still
    val launch = LocalLaunch.current
    val growth = remember { Growth(done || still) }
    LaunchedEffect(growth) {
        growth.run(launch)
        done = true
    }
    return growth
}
