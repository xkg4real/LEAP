package io.github.xkg4real.leap.concept

import android.content.Context
import android.view.accessibility.AccessibilityManager
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.center
import androidx.compose.ui.unit.toOffset
import androidx.compose.ui.util.lerp
import androidx.core.content.edit
import io.github.xkg4real.leap.assistant.ui.still

/** 앱을 여는 장면. 하루에 처음 열 때만 전부 보이고, 같은 날 다시 열면 막대가 뛰어올라 갈라지기만 한다. */
internal enum class Opening(internal val end: Int, internal val opens: Int) {
    // 시간표의 끝과, 띠가 갈라지기 시작해 뒤의 화면이 보이는 때. 실제로는 PACE만큼 천천히 흐른다.
    FULL(1_050, 600), SHORT(450, 170);

    val millis = (end * PACE).toInt()
    val parting = (opens * PACE).toInt()
    /** 띠가 비켜나 뒤의 화면이 반쯤 보이는 때. */
    val reveal = parting + (millis - parting) * 2 / 5

    companion object {
        /** [fresh]는 돌리거나 되살린 화면이 아니라 새로 켠 것이다. [urgent]는 알림을 눌러 연 것이다. */
        fun choose(fresh: Boolean, urgent: Boolean, still: Boolean, reading: Boolean, today: Long, last: Long) = when {
            !fresh || urgent || still || reading -> null
            today == last -> SHORT
            else -> FULL
        }

        /** 며칠에 열었는지만 이 기기에 적어 둔다. */
        fun begin(context: Context, fresh: Boolean, urgent: Boolean, today: Long): Opening? {
            val days = context.getSharedPreferences("launch", Context.MODE_PRIVATE)
            val reading = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
            return choose(fresh, urgent, context.still, reading, today, days.getLong("day", -1)).also {
                if (fresh) days.edit { putLong("day", today) }
            }
        }
    }
}

/** 장면의 시계. 장면을 보이지 않으면 만들지 않는다. */
internal class Launch(val opening: Opening) {
    var millis by mutableIntStateOf(0)
        private set
    /** 시스템이 그리던 그림이 걷혔는지. */
    var uncovered by mutableStateOf(false)
    var skipped by mutableStateOf(false)
        private set
    val parted by derivedStateOf { skipped || millis >= opening.parting }
    /** 화면이 반쯤 보인다. 카드와 그래프는 이때부터 움직인다. 갈라지기 시작할 때 움직이면 띠에 가려진 채로 끝난다. */
    val revealed by derivedStateOf { skipped || millis >= opening.reveal }
    val over by derivedStateOf { skipped || millis >= opening.millis }

    fun skip() { skipped = true }

    /** 화면 가운데를 0으로 두고 dp로 잰 곳이 아직 띠에 가려져 있는지. */
    fun hides(x: Float, y: Float, width: Float, height: Float): Boolean {
        var hidden = false
        Bands(width, height) { _, left, right, top, bottom, _ ->
            if (y in top..bottom && x + LEAN * y in left..right) hidden = true
        }.draw(opening, millis)
        return hidden
    }

    /** 첫 그림에서 [ready]를 잠깐 기다렸다가 흐른다. 장면이 밀리면 느려지지 않고 그 시각의 그림으로 건너뛴다. */
    suspend fun run(ready: () -> Boolean) {
        val shown = withFrameMillis { it }
        var start = shown
        while (!(uncovered && ready()) && start - shown < PATIENCE) start = withFrameMillis { it }
        // 오늘 화면을 처음 그리는 장면은 오래 걸린다. 그 뒤부터 재야 움츠리는 모습을 건너뛰지 않는다.
        repeat(2) { start = withFrameMillis { it } }
        while (!over) millis = withFrameMillis { (it - start).toInt() }
    }

    private companion object {
        /** 기록을 읽고 오늘 화면을 그리는 일이 늦어도 이만큼만 기다린다. */
        const val PATIENCE = 400
    }
}

/** 지금 보이는 여는 장면. 뒤에 있는 화면은 반쯤 보일 때 움직이기 시작한다. */
internal val LocalLaunch = staticCompositionLocalOf<Launch?> { null }

/**
 * 누르면 바로 끝난다. 띠에 가려진 곳을 누른 것은 뒤의 화면에 전하지 않고, 이미 보이는 것을 누르면 그대로 눌린다.
 * 장면이 끝나도 떼지 않는다. 손가락이 닿은 채로 떼면 뒤의 화면이 누른 것까지 잃는다.
 */
internal fun Modifier.skipping(launch: Launch?) = if (launch == null) this else pointerInput(launch) {
    awaitPointerEventScope {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (launch.over) return@awaitPointerEventScope
        val at = (down.position - size.center.toOffset()) / density
        if (launch.hides(at.x, at.y, size.width / density, size.height / density)) down.consume()
        launch.skip()
    }
}

/** 시스템이 그리던 그림에서 이어진다. 도형 여덟 개를 한 시계로 그린다. */
@Composable
internal fun LaunchScene(launch: Launch) {
    if (launch.over) return
    val path = remember { Path() }
    Canvas(Modifier.fillMaxSize()) {
        val dp = density
        withTransform({
            translate(center.x, center.y)
            scale(dp, dp, Offset.Zero)
        }) {
            Bands(size.width / dp, size.height / dp) { color, left, right, top, bottom, tuck ->
                if (bottom <= top || right <= left) return@Bands
                path.rewind()
                path.moveTo(left - LEAN * top - tuck, top)
                path.lineTo(right - LEAN * top - tuck, top)
                path.lineTo(right - LEAN * bottom, bottom)
                path.lineTo(left - LEAN * bottom, bottom)
                path.close()
                drawPath(path, color)
            }.draw(launch.opening, launch.millis)
        }
    }
}

/** 장면의 모든 움직임을 같은 비율로 늘린다. 1.0은 0.11.0의 빠르기다. */
private const val PACE = 1.5f
private const val LEAN = 17 / 36f
/** 로고의 한 칸이 288dp로 그려졌을 때의 dp. */
private const val UNIT = 288 / 108f

// 바탕은 res의 brand와 같고, 나머지는 픽토그램의 색이다.
private val brandGreen = Color(0xFF176B59)
private val mintBand = Color(0xFFC7EADB)
private val blueBand = Color(0xFF267EE0)
private val yellowBand = Color(0xFFF6B41C)
private val orangeBand = Color(0xFFF16B2D)
private val pinkBand = Color(0xFFF08FB5)

private val turn = CubicBezierEasing(.45f, 0f, .55f, 1f)
private val jump = CubicBezierEasing(.5f, 0f, .1f, 1f)
private val fling = CubicBezierEasing(.5f, 0f, .3f, 1f)
private val dash = CubicBezierEasing(.4f, 0f, .3f, 1f)
private val fill = CubicBezierEasing(.55f, 0f, .15f, 1f)
private val open = CubicBezierEasing(.45f, 0f, .45f, 1f)

private class Bar(val left: Float, val right: Float, val top: Float, val bottom: Float)

/**
 * 화면 가운데를 0으로 두고 dp로 잰다. 가로는 로고의 기울기를 따라 비스듬히 재므로 띠가 모두 네모다.
 * [put]은 색, 왼쪽, 오른쪽, 위, 아래와 위쪽을 더 눕힐 만큼을 받아 뒤에 있는 것부터 그린다.
 */
internal class Bands(width: Float, height: Float, private val put: (Color, Float, Float, Float, Float, Float) -> Unit) {
    /** 비스듬히 쟀을 때 가운데에서 가장 먼 모서리와, 띠의 끝이 보이지 않는 곳. */
    private val reach = width / 2 + LEAN * height / 2
    private val far = height / 2 + 40
    private var now = 0f

    private fun part(from: Int, to: Int, easing: Easing) = easing.transform(((now - from) / (to - from)).coerceIn(0f, 1f))

    fun draw(opening: Opening, millis: Int) {
        now = millis / PACE
        if (opening == Opening.FULL) full() else short()
    }

    /** 움츠렸다가 위로 먼저 뛰고 아래로 길어지는 흰 막대. */
    private fun leap(middle: Float, wide: Float, from: Int, crouch: Float, up: IntRange, down: IntRange): Bar {
        val low = part(from, up.first, turn)
        return Bar(middle - wide / 2, middle + wide / 2,
            lerp(-48 + crouch * low, -far, part(up.first, up.last, jump)), lerp(48 + 3 * low, far, part(down.first, down.last, jump)))
    }

    /** 짧은 셋째 막대는 길어지지 않고 그대로 날아오른다. 로고에서 이것만 조금 덜 누웠다. */
    private fun small(low: Float, gone: Float) {
        val left = 19.5f * UNIT
        put(Color.White, left, left + 10 * UNIT, lerp(7 * UNIT + 8 * low, -far - 160, gone), lerp(48 + 3 * low, -far - 90, gone),
            (LEAN - 5 / 11f) * 11 * UNIT * (1 - low))
    }

    /** 아래에서 달려 올라오는 가는 색 띠. 다 오르면 [left]에서 [right]까지 넓어져 화면을 덮는다. */
    private fun streak(middle: Float, wide: Float, run: IntRange, left: Float, right: Float, order: Int): Bar {
        val cover = cover(order)
        val half = wide / 2 * (1 + 1.2f * part(run.last - 60, 470, turn))
        return Bar(lerp(middle - half, left, cover), lerp(middle + half, right, cover), lerp(far, -far, part(run.first, run.last, dash)), far)
    }

    private fun cover(order: Int) = part(370 + order * 22, 560 + order * 14, fill)

    private fun full() {
        val edge = floatArrayOf(-.62f, -.31f, -.235f, 0f, .235f, .31f, .62f).also { for (i in it.indices) it[i] *= reach }
        fun white(at: Float, from: Int, middle: Float, left: Float, right: Float): Bar {
            val widen = part(230, 470, turn)
            val cover = cover(2)
            return leap(lerp(lerp(at, middle, widen), (left + right) / 2, cover), lerp(lerp(10 * UNIT + 2 * part(from, 110 + from, turn), .17f * reach, widen), right - left, cover),
                from, 22f, 105 + from..330 + from, 150 + from * 7 / 5..360 + from)
        }
        val a = white(-9.5f * UNIT, 0, -.27f * reach, edge[1], edge[2])
        val b = white(7.5f * UNIT, 26, .13f * reach, edge[4], edge[5])
        // 맞닿는 곳에 바탕이 비치지 않게 조금씩 겹친다.
        val blue = streak(-.47f * reach, 10f, 190..390, edge[0], edge[1] + 1, 0)
        val orange = streak(.3f * reach, 12f, 215..410, edge[3] - 1, edge[4] + 1, 1)
        val pink = streak(.52f * reach, 9f, 270..450, edge[5] - 1, edge[6], 2)
        val yellow = streak(-.07f * reach, 9f, 250..440, edge[2] - 1, edge[3] + 1, 3)
        // 흰 띠는 갈라지기 전에 연두로 바뀐다. 어두운 화면에서 번쩍이지 않는다.
        val pale = lerp(Color.White, mintBand, part(400, 540, turn))
        if (now < Opening.FULL.opens) {
            put(brandGreen, -9_999f, 9_999f, -far, far, 0f)
            stay(blueBand, blue); stay(pinkBand, pink)
            stay(pale, a); stay(pale, b)
            stay(orangeBand, orange); stay(yellowBand, yellow)
            small(part(40, 140, turn), part(130, 400, fling))
            return
        }
        // 가운데부터 갈라지고, 바깥 띠가 조금 늦게 따라간다.
        leave(brandGreen, Bar(-9_999f, edge[0] + 1, -far, far), 3, -1)
        leave(brandGreen, Bar(edge[6] - 1, 9_999f, -far, far), 3, 1)
        leave(blueBand, blue, 2, -1); leave(pinkBand, pink, 2, 1)
        leave(pale, a, 1, -1); leave(pale, b, 1, 1)
        leave(yellowBand, yellow, 0, -1); leave(orangeBand, orange, 0, 1)
    }

    private fun stay(color: Color, bar: Bar) = put(color, bar.left, bar.right, bar.top, bar.bottom, 0f)

    /** 왼쪽은 기울기를 따라 아래로, 오른쪽은 위로 물러난다. */
    private fun leave(color: Color, bar: Bar, order: Int, side: Int) {
        val gone = part(Opening.FULL.opens + order * 9, Opening.FULL.end - (3 - order) * 9, open)
        val aside = side * reach * .62f * gone
        val along = reach * (1.06f - .11f * order) * gone
        put(color, bar.left + aside, bar.right + aside, if (side < 0) -far + along else -far, if (side < 0) far else far - along, 0f)
    }

    /** 색 띠 없이 뛰어오른 막대 사이로 바로 갈라진다. */
    private fun short() {
        val a = leap(-9.5f * UNIT, 10 * UNIT, 0, 16f, 50..190, 75..205)
        val b = leap(7.5f * UNIT, 10 * UNIT, 0, 16f, 64..204, 89..219)
        val gone = part(Opening.SHORT.opens, Opening.SHORT.end, open)
        val aside = reach * .62f * gone
        val along = reach * gone
        val middle = -1f * UNIT
        val pale = lerp(Color.White, mintBand, part(Opening.SHORT.opens, 260, turn))
        put(brandGreen, -9_999f, middle + 1 - aside, -far + along, far, 0f)
        put(brandGreen, middle - 1 + aside, 9_999f, -far, far - along, 0f)
        put(pale, a.left - aside, a.right - aside, a.top + along * 1.06f, a.bottom, 0f)
        put(pale, b.left + aside, b.right + aside, b.top, b.bottom - along * 1.06f, 0f)
        small(part(0, 60, turn), part(60, 230, fling))
    }
}
