package io.github.xkg4real.leap.concept

import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.getTextLayoutResult
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.util.lerp
import io.github.xkg4real.leap.assistant.ui.Feel
import io.github.xkg4real.leap.assistant.ui.still
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.Serializable
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** 화면이 자리를 잡고 나서 이만큼 쉬었다가 움직인다. 바로 움직이면 밀려 들어오는 화면에 묻힌다. */
private const val SETTLED = 80L

/** 금액과 막대가 말하는 것이 같은 장부의 같은 날인지. 예시와 내 기록을 바꾸거나 날이 바뀌면 옛 값에서 이어 움직이지 않는다. */
internal val ConceptUiState.book: Any get() = Triple(demo, scenario, today)

/**
 * 이 자리에서 마지막으로 보여 준 값. 뒤로 갔다 오거나 화면을 돌려도 남는다.
 * 시스템이 보관하는 화면 상태에 내 금액이 적히지 않도록, 앱이 꺼졌다 살아나면 비어 있다.
 */
internal class Seen : Serializable {
    @Transient private var of: Any? = null
    @Transient private var value: Any? = null

    fun last(of: Any) = value.takeIf { this.of == of }
    fun keep(of: Any, value: Any) {
        this.of = of
        this.value = value
    }

    private companion object {
        private const val serialVersionUID = 1L
    }
}

/**
 * 지금 보여 줄 값. 저장하고 돌아온 화면은 새로 만들어지므로, 떠날 때 보이던 값에서 시작해 화면이 도착한 뒤 [now]로 바꾼다.
 * [of]는 그 값이 무엇의 값인지다. 달라지면 바로 [now]다. 처음 보일 때는 [first]에서 시작한다.
 */
@Composable
internal fun <T : Any> rememberSeen(now: T, of: Any, first: T = now): T {
    if (LocalContext.current.still) return now
    val seen = rememberSaveable { Seen() }
    @Suppress("UNCHECKED_CAST")
    var shown by remember(of) { mutableStateOf(seen.last(of) as T? ?: first) }
    val page = LocalMotion.current?.visibility?.transition
    LaunchedEffect(of, now) {
        if (shown != now && page != null && page.currentState == EnterExitState.PreEnter) {
            snapshotFlow { page.currentState }.first { it != EnterExitState.PreEnter }
            delay(SETTLED)
        }
        shown = now
        seen.keep(of, now)
    }
    return shown
}

/** 막대와 고리의 길이. 마지막으로 본 길이에서 새 길이로 간다. 그릴 때 읽어야 화면을 다시 만들지 않는다. */
@Composable
internal fun rememberLength(now: Float, of: Any): State<Float> {
    val shown = rememberSeen(now, of)
    val still = LocalContext.current.still
    return key(of) { animateFloatAsState(shown, if (still) snap() else tween(400, easing = settle), label = "Length") }
}

/** 막대가 움직이는 동안에도 화면 읽기에는 다 간 길이를 알린다. */
internal fun Modifier.reached(ratio: Float) = semantics { progressBarRangeInfo = ProgressBarRangeInfo(ratio, 0f..1f) }

/**
 * 바뀐 숫자만 구르는 금액. 늘면 왼쪽 자리부터 아래에서 올라오고, 줄면 오른쪽 자리부터 위에서 내려온다.
 * 화면 읽기는 구르는 동안에도 새 금액만 읽는다. [named]면 글자가 아니라 이름으로 알리고, 바뀌면 다시 말한다.
 */
@Composable
internal fun Rolling(
    text: String, of: Any, style: TextStyle, first: String = text, named: Boolean = false,
    dress: (String) -> AnnotatedString = ::AnnotatedString,
) {
    val shown = rememberSeen(text, of, first)
    val measurer = rememberTextMeasurer()
    val write = { words: String, room: Int -> measurer.measure(dress(words), style, constraints = Constraints(maxWidth = room)) }
    val still = LocalContext.current.still
    val roll = remember(of, if (still) text else null) { Roll(shown) }
    LaunchedEffect(roll, shown) { roll.to(shown, write) }
    val color = ink
    Layout(Modifier.semantics {
        if (named) {
            contentDescription = text
            liveRegion = LiveRegionMode.Polite
        } else {
            this.text = dress(text)
            getTextLayoutResult { results -> roll.layout?.let(results::add) ?: false }
        }
    }.drawBehind { with(roll) { draw(color) } }) { _, limits ->
        val size = roll.measure(limits.maxWidth, write)
        layout(limits.constrainWidth(size.width), limits.constrainHeight(size.height)) {}
    }
}

/** 멈춰 있을 때는 글 한 덩어리로 그리고, 구르는 동안에만 글자를 칸으로 나눈다. 그래서 보통의 글과 모양이 같다. */
private class Roll(first: String) {
    private var text by mutableStateOf(first)
    var layout by mutableStateOf<TextLayoutResult?>(null)
        private set
    private var reels by mutableStateOf(emptyList<Reel>())
    private var before = IntSize.Zero
    private val shift = Animatable(1f)
    private var room = Constraints.Infinity

    /** 자릿수가 달라지면 폭도 함께 움직인다. 폭이 그대로면 구르는 동안 자리를 다시 재지 않는다. */
    fun measure(limit: Int, write: (String, Int) -> TextLayoutResult): IntSize {
        room = limit
        if (reels.isEmpty()) return write(text, limit).also { layout = it }.size
        val after = layout!!.size
        return if (before == after) after else size(after)
    }

    private fun size(after: IntSize) = IntSize(lerp(before.width, after.width, shift.value), lerp(before.height, after.height, shift.value))

    suspend fun to(next: String, write: (String, Int) -> TextLayoutResult) {
        val old = layout
        if (next == text) return
        if (old == null) {
            text = next
            return
        }
        val new = write(next, room)
        val up = rises(text, next)
        val now = reels.ifEmpty { slots(text).mapIndexed { index, slot -> Reel(slot, Glyph(old, index)) } }.associateBy { it.slot }
        val coming = slots(next).withIndex().associate { (index, slot) -> slot to Glyph(new, index) }
        val all = (now.keys + coming.keys).sorted().map { now[it] ?: Reel(it) }
        // 자릿수가 달라지면 한 숫자의 글자가 모두 일의 자리와 함께 옆으로 간다. 새로 생기거나 없어지는 글자가 옆 글자와 겹치지 않는다.
        val along = all.filter { it.slot % PART == ONES }.associate { ones ->
            ones.slot / PART to (coming[ones.slot]?.let { glyph -> ones.place(shift.value)?.let { glyph.box.topLeft - it } } ?: Offset.Zero)
        }
        val (gone, turning) = all.filter { it.aim(coming[it.slot], up, shift.value, if (it.slot % PART < WORDS) Offset.Zero else along.getValue(it.slot / PART)) }
            .partition { it.gone }
        before = if (reels.isEmpty()) old.size else size(old.size)
        shift.snapTo(0f)
        text = next
        layout = new
        reels = all
        val step = minOf(STEP, LAST / maxOf(1, turning.size - 1))
        coroutineScope {
            launch { shift.animateTo(1f, Feel.basic()) }
            gone.forEach { launch { it.roll() } }
            (if (up) turning else turning.asReversed()).forEachIndexed { order, reel ->
                launch {
                    delay(order * step)
                    reel.roll()
                }
            }
        }
        reels = emptyList()
    }

    fun DrawScope.draw(color: Color) {
        if (reels.isEmpty()) layout?.let { drawText(it, color) }
        else clipRect(0f, -size.height, size.width * 2, size.height * 2) { for (reel in reels) with(reel) { draw(color, shift.value) } }
    }

    private companion object {
        /** 옆 자리가 따라 구르기까지의 시간과, 자리가 많아도 마지막 자리가 기다리는 시간. */
        const val STEP = 28L
        const val LAST = 180L
    }
}

private class Glyph(val layout: TextLayoutResult, index: Int) {
    val char = layout.layoutInput.text[index]
    val box = layout.getBoundingBox(index)
}

/** 글자 한 칸. 글자를 세로로 적은 띠를 [turn]이 옮긴다. 구르는 중에 값이 또 바뀌면 보이던 자리에서 이어서 구른다. */
private class Reel(val slot: Int, glyph: Glyph? = null) {
    private val turn = Animatable(0f)
    private val strip = HashMap<Int, Glyph>().apply { if (glyph != null) put(0, glyph) }
    private var end = 0
    private var from = glyph?.box?.topLeft ?: Offset.Zero
    private var to = from

    /** 새 금액에는 없는 글자. */
    val gone get() = strip[end] == null
    private val showing get() = floor(turn.value).toInt()..ceil(turn.value).toInt()

    /** 지금 보이는 자리. 아직 나오지 않은 글자는 자리가 없다. */
    fun place(shift: Float) = lerp(from, to, shift).takeIf { showing.any { it in strip } }

    /** [next]가 없으면 비우러 간다. [along]은 이 숫자가 옆으로 옮겨 가는 거리다. 구를 것이 있으면 true다. */
    fun aim(next: Glyph?, up: Boolean, shift: Float, along: Offset): Boolean {
        val place = place(shift)
        to = next?.box?.topLeft ?: ((place ?: to) + along)
        from = place ?: (to - along)
        if (strip[end]?.char != next?.char) {
            val near = if (up) showing.last else showing.first
            end = if (strip[near]?.char == next?.char) near else if (up) near + 1 else near - 1
        }
        if (next == null) strip.remove(end) else strip[end] = next
        return turn.value != end.toFloat()
    }

    suspend fun roll() { turn.animateTo(end.toFloat(), Feel.basic()) }

    /** 글자마다 제 칸만큼만 남기고 그린다. 위아래의 다른 글을 덮지 않는다. */
    fun DrawScope.draw(color: Color, shift: Float) {
        val place = lerp(from, to, shift)
        for (index in showing) {
            val glyph = strip[index] ?: continue
            val away = index - turn.value
            // 없어지는 글자는 옆으로 밀려나기 전에 먼저 옅어진다.
            val alpha = (if (gone) 1 - 2 * abs(away) else 1.25f - 1.5f * abs(away)).coerceIn(0f, 1f)
            val box = glyph.box
            clipRect(place.x, place.y, place.x + box.width, place.y + box.height) {
                translate(place.x - box.left, place.y - box.top + away * box.height) { drawText(glyph.layout, color, alpha = alpha) }
            }
        }
    }
}

/** 칸 번호는 숫자 하나와 그 앞의 말마다 [PART]개씩이다. [WORDS]보다 작으면 말이고, [ONES]는 숫자의 마지막 자리다. */
private const val PART = 2_000
private const val WORDS = 1_000
private const val ONES = 1_999

private val number = Regex("\\d(?:[\\d,.]*\\d)?")
private val signed = Regex("-?\\d[\\d,.]*")

/** 글자마다의 칸 번호. 숫자는 오른쪽 끝에서, 다른 글자는 왼쪽에서 센다. 자릿수가 늘어도 일의 자리는 같은 칸이다. */
private fun slots(text: String): List<Int> {
    val slots = ArrayList<Int>(text.length)
    var part = 0
    var at = 0
    fun words(end: Int) { for (index in at until end) slots += part * PART + index - at }
    for (found in number.findAll(text)) {
        words(found.range.first)
        for (index in found.range) slots += part * PART + ONES - (found.range.last - index)
        part++
        at = found.range.last + 1
    }
    words(text.length)
    return slots
}

/** 처음으로 달라진 숫자가 늘었는지. */
private fun rises(before: String, after: String): Boolean {
    fun amounts(text: String) = signed.findAll(text).map { found -> found.value.filter { it.isDigit() || it == '-' }.toLongOrNull() ?: 0L }.toList()
    val old = amounts(before)
    val new = amounts(after)
    return old.zip(new).firstOrNull { it.first != it.second }?.let { it.second > it.first } ?: (new.size >= old.size)
}
