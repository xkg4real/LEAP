package io.github.xkg4real.leap.assistant.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.CacheDrawScope
import androidx.compose.ui.draw.DrawResult
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.util.lerp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.atan

/** 캐릭터가 지금 하는 일. [LISTEN]은 사용자가 적는 동안 입력란을 내려다보는 것이다. */
internal enum class Mood { REST, LISTEN, THINK, GLAD }

/** 캐릭터를 그리는 칸. 막대 셋이 뛰어오를 자리와 바닥의 그림자까지 들어간다. */
private const val WIDE = 120f
private const val TALL = 116f
internal const val CHARACTER_RATIO = WIDE / TALL
private const val FLOOR = 110f
/** 윗부분의 빛이 막대 길이에서 차지하는 만큼. 눈에 닿지 않는다. */
private const val SHINE = .2f
/** 로고의 막대가 누운 만큼. */
private val lean = atan(17 / 36f) * 180 / PI.toFloat()

/** 가운데의 자리와 길이, 굵기. 로고처럼 셋째만 짧다. */
private class Bar(val x: Float, val y: Float, val long: Float, val thick: Float, val colors: List<Color>)

private val bars = listOf(
    Bar(36.5f, 65f, 78f, 27f, listOf(Color(0xFF2FA683), Color(0xFF1B7A64), Color(0xFF125446))),
    // 흰 눈이 또렷하도록 눈이 있는 곳의 대비를 3:1보다 크게 둔다.
    Bar(65.5f, 65f, 78f, 27f, listOf(Color(0xFF55BC9B), Color(0xFF2B9477), Color(0xFF1A7A62))),
    Bar(94f, 87f, 34f, 24f, listOf(Color(0xFFD6F5EA), Color(0xFFA6E4D0), Color(0xFF7CD3B8))),
)

/** 막대가 떠오른 높이와 눈의 모양. 그리는 곳에서만 읽어 화면을 다시 짜지 않는다. */
@Stable
internal class Pose(arriving: Boolean) {
    private val start = if (arriving) 0f else 1f
    /** 막대가 자리에 온 정도. 처음 나타날 때 아래에서 하나씩 뛰어오른다. */
    val arrived = List(bars.size) { Animatable(start) }
    val lifts = List(bars.size) { Animatable(0f) }
    /** 눈을 뜬 정도. */
    val lids = Animatable(start)
    val across = Animatable(0f)
    val down = Animatable(0f)
    var smiling by mutableStateOf(false)

    suspend fun arrive(still: Boolean) = coroutineScope {
        // 이미 와 있으면 다시 뛰어오르지 않는다.
        if (still || lids.value == 1f) {
            arrived.forEach { it.snapTo(1f) }
            lids.snapTo(1f)
            return@coroutineScope
        }
        arrived.forEachIndexed { order, bar ->
            launch { bar.animateTo(1f, keyframes { durationMillis = 420 + order * 70; 0f at order * 70; 1.12f at 230 + order * 70 using FastOutSlowInEasing }) }
        }
        lids.animateTo(1f, tween(160, delayMillis = 340))
    }

    suspend fun look(x: Float, y: Float, still: Boolean) = coroutineScope {
        if (still) {
            across.snapTo(x)
            down.snapTo(y)
        } else {
            launch { across.animateTo(x, tween(220)) }
            down.animateTo(y, tween(220))
        }
    }

    suspend fun blink() {
        lids.animateTo(.06f, tween(70))
        lids.animateTo(1f, tween(130))
    }

    /** 막대가 왼쪽부터 한 번씩 뛰었다가 내려앉는다. 뛰던 중이면 그 자리에서 이어진다. */
    suspend fun hop(height: Float) = coroutineScope {
        lifts.forEachIndexed { order, lift ->
            launch {
                delay(order * 90L)
                lift.animateTo(height, tween(190, easing = FastOutSlowInEasing))
                land(lift)
            }
        }
    }

    suspend fun land() = coroutineScope { for (lift in lifts) if (lift.value != 0f) launch { land(lift) } }

    private suspend fun land(lift: Animatable<Float, AnimationVector1D>) {
        lift.animateTo(0f, spring(dampingRatio = .6f, stiffness = Spring.StiffnessMediumLow))
    }
}

/**
 * LEAP AI의 캐릭터. 로고의 기울어진 막대 셋이 그대로 몸이고, 앞의 두 막대에 눈이 하나씩 있다.
 * 쉴 때는 가끔 눈만 깜빡인다. 휴대폰에서 애니메이션을 껐으면([still]) 눈길과 표정만 바뀐다.
 */
@Composable
internal fun Character(pose: Pose, mood: Mood, still: Boolean, modifier: Modifier = Modifier) {
    LaunchedEffect(pose, still) { pose.arrive(still) }
    LaunchedEffect(pose, mood, still) {
        pose.smiling = mood == Mood.GLAD
        launch {
            when (mood) {
                Mood.REST, Mood.GLAD -> pose.look(0f, 0f, still)
                Mood.LISTEN -> pose.look(-1f, 6f, still)
                Mood.THINK -> pose.look(3f, -6f, still)
            }
        }
        if (still) return@LaunchedEffect
        when (mood) {
            Mood.GLAD -> pose.hop(17f)
            Mood.THINK -> while (true) {
                resting()
                pose.hop(12f)
                delay(180)
            }
            else -> {
                launch { pose.land() }
                while (true) for (wait in BLINKS) {
                    delay(wait)
                    resting()
                    pose.blink()
                }
            }
        }
    }
    Spacer(modifier.drawWithCache { body(pose) })
}

/** 끝나지 않는 움직임임을 알린다. 시험에서는 여기서 멈추고, 화면이 보이지 않는 동안에는 다시 보일 때까지 기다린다. */
private suspend fun resting() = withInfiniteAnimationFrameMillis { }

/** 눈을 깜빡이는 사이. 똑같은 간격이면 기계처럼 보이므로 가끔 두 번 이어서 깜빡인다. */
private val BLINKS = longArrayOf(2_600, 4_300, 3_100, 240, 5_200)

private fun CacheDrawScope.body(pose: Pose): DrawResult {
    val unit = size.width / WIDE
    val fills = bars.map { Brush.verticalGradient(it.colors, (it.y - it.long / 2) * unit, (it.y + it.long / 2) * unit) }
    val rims = bars.map {
        Brush.linearGradient(0f to Color.White.copy(alpha = .7f), .5f to Color.White.copy(alpha = .06f), 1f to Color.White.copy(alpha = .4f),
            start = Offset((it.x - it.thick / 2) * unit, (it.y - it.long / 2) * unit), end = Offset((it.x + it.thick / 2) * unit, (it.y + it.long / 2) * unit))
    }
    val shines = bars.map {
        val top = it.y - it.long / 2 + 4
        Brush.verticalGradient(listOf(Color.White.copy(alpha = .5f), Color.Transparent), top * unit, (top + it.long * SHINE) * unit)
    }
    val shade = Brush.radialGradient(listOf(Color(0x471C5F6B), Color(0x001C5F6B)), Offset.Zero, 17 * unit)
    val smile = Path()
    return onDrawBehind {
        bars.forEachIndexed { order, bar ->
            val near = pose.arrived[order].value.coerceIn(0f, 1f)
            val high = pose.lifts[order].value.coerceAtLeast(0f)
            // 높이 뜰수록 그림자가 작고 옅다.
            withFloor((bar.x - bar.long * .19f) * unit, FLOOR * unit, near * (1 - high / 50)) {
                drawCircle(shade, 17 * unit * bar.thick / 27, Offset.Zero, alpha = near * (1 - high / 34).coerceIn(0f, 1f))
            }
        }
        bars.forEachIndexed { order, bar ->
            val near = pose.arrived[order].value
            if (near <= 0f) return@forEachIndexed
            val at = Offset(bar.x * unit, bar.y * unit)
            val corner = CornerRadius(bar.thick / 2 * unit)
            val left = (bar.x - bar.thick / 2) * unit
            val top = (bar.y - bar.long / 2) * unit
            drawContext.canvas.save()
            drawContext.canvas.translate(0f, -pose.lifts[order].value * unit)
            // 바닥에서 자라며 올라온다. 바닥 아래의 글자를 덮지 않는다.
            scale(lerp(.6f, 1f, near.coerceAtMost(1f)), lerp(.12f, 1f, near), Offset(at.x, FLOOR * unit)) {
                rotate(lean, at) {
                    val alpha = (near * 2).coerceAtMost(1f)
                    drawRoundRect(fills[order], Offset(left, top), Size(bar.thick * unit, bar.long * unit), corner, alpha = alpha)
                    drawRoundRect(shines[order], Offset(left + 4 * unit, top + 4 * unit), Size(bar.thick * .28f * unit, bar.long * SHINE * unit), corner, alpha = alpha)
                    val pen = 1.2f * unit
                    drawRoundRect(rims[order], Offset(left + pen / 2, top + pen / 2), Size(bar.thick * unit - pen, bar.long * unit - pen), corner, alpha = alpha, style = Stroke(pen))
                }
            }
            drawContext.canvas.restore()
        }
        for (order in 0..1) eye(pose, order, unit, smile)
    }
}

private inline fun DrawScope.withFloor(x: Float, y: Float, wide: Float, draw: DrawScope.() -> Unit) {
    if (wide <= 0f) return
    drawContext.canvas.save()
    drawContext.canvas.translate(x, y)
    drawContext.canvas.scale(wide, .22f * wide)
    draw()
    drawContext.canvas.restore()
}

/** 두 눈은 몸보다 덜 누워 앞을 보는 얼굴이 된다. 웃을 때는 위로 굽은 선이다. */
private fun DrawScope.eye(pose: Pose, order: Int, unit: Float, smile: Path) {
    val open = pose.lids.value
    if (pose.arrived[order].value < .9f || open <= 0f) return
    val x = (if (order == 0) 45f else 67f) + pose.across.value
    val y = 52f + pose.down.value - pose.lifts[order].value
    if (pose.smiling) {
        smile.rewind()
        smile.moveTo((x - 5) * unit, (y + 2.5f) * unit)
        smile.quadraticTo(x * unit, (y - 6) * unit, (x + 5) * unit, (y + 2.5f) * unit)
        drawPath(smile, Color.White, style = Stroke(3.8f * unit, cap = StrokeCap.Round))
        return
    }
    val long = lerp(2.8f, 15f, open)
    rotate(lean * .5f, Offset(x * unit, y * unit)) {
        drawRoundRect(Color.White, Offset((x - 4) * unit, (y - long / 2) * unit), Size(8 * unit, long * unit), CornerRadius(4 * unit, minOf(4f, long / 2) * unit))
    }
}
