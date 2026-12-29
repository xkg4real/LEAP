package io.github.xkg4real.leap.concept

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.ui.still
import kotlinx.coroutines.flow.first

/** 빠르게 시작해 천천히 멈춘다. 들어오는 화면과 자라는 막대가 함께 쓴다. */
internal val settle = CubicBezierEasing(.2f, .7f, .2f, 1f)

/** 여는 장면이 있으면 띠가 갈라져 화면이 보일 때까지 기다린다. */
internal suspend fun Launch?.awaitParting() {
    if (this != null) snapshotFlow { parted }.first { it }
}

/** 처음 들어온 화면의 카드가 위에서부터 차례로 떠오르는 시계. */
internal class Entrance(running: Boolean) {
    private var millis by mutableFloatStateOf(if (running) 0f else Float.POSITIVE_INFINITY)
    private var claimed = 0

    /** 다섯째부터는 넷째와 함께 나온다. 다 떠오른 뒤에 생긴 카드는 차례가 없다. 시계가 가도 카드를 다시 만들지 않는다. */
    fun claim() = if (Snapshot.withoutReadObservation { millis.isInfinite() }) null else minOf(claimed++, CARDS - 1)

    fun shown(order: Int) = settle.transform(((millis - order * STEP) / RISE).coerceIn(0f, 1f))

    suspend fun run(launch: Launch?) {
        if (millis.isInfinite()) return
        val scene = launch?.takeUnless { it.over }
        scene.awaitParting()
        val whole = RISE + STEP * (CARDS - 1)
        // 여는 장면이 끝날 때 카드도 자리를 잡는다. 장면을 건너뛰면 카드도 바로 놓인다.
        val length = if (scene == null) whole else minOf(whole, scene.opening.millis - scene.opening.parting)
        if (scene?.skipped != true) animate(0f, whole.toFloat(), animationSpec = tween(length, easing = LinearEasing)) { value, _ -> millis = value }
        millis = Float.POSITIVE_INFINITY
    }

    private companion object {
        const val CARDS = 4
        const val STEP = 40
        const val RISE = 240
    }
}

internal val LocalEntrance = staticCompositionLocalOf<Entrance?> { null }

/** 처음 들어올 때만 움직인다. 뒤로 가거나 화면을 돌려 다시 만들면 그대로 있다. */
@Composable
internal fun rememberEntrance(plain: Boolean): Entrance {
    var entered by rememberSaveable { mutableStateOf(false) }
    val still = LocalContext.current.still
    val launch = LocalLaunch.current
    val entrance = remember { Entrance(!entered && !plain && !still) }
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
    return graphicsLayer {
        val shown = entrance.shown(order)
        alpha = shown
        translationY = 24.dp.toPx() * (1 - shown)
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/** 아래 메뉴로 바꾼 화면의 내용은 메뉴의 방향에서 조금 밀려 들어온다. 바탕은 움직이지 않는다. [step]은 오른쪽 메뉴로 가면 1, 왼쪽이면 -1이다. */
@Composable
internal fun Modifier.sidling(step: Int): Modifier {
    val page = LocalMotion.current?.visibility?.transition ?: return this
    val shown = page.animateFloat({ tween(200, 50, settle) }, label = "Tab") { if (step != 0 && it == EnterExitState.PreEnter) 0f else 1f }
    return graphicsLayer {
        alpha = shown.value
        translationX = 24.dp.toPx() * step * (1 - shown.value)
    }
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
        launch.awaitParting()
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
