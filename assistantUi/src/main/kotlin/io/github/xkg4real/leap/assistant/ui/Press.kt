package io.github.xkg4real.leap.assistant.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material.ripple.createRippleModifierNode
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleDefaults
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 눌렀을 때의 크기. 작은 것일수록 더 줄여야 손끝에서 보인다. 토스가 공개한 화면 부품의 값을 따랐다. */
object Pressed {
    /** 화면 폭을 채우는 카드. */
    const val CARD = .98f
    /** 큰 단추. */
    const val BUTTON = .97f
    /** 줄, 타일, 칩, 탭. */
    const val ROW = .96f
    /** 글자 단추. */
    const val TEXT = .94f
    /** 그림 단추처럼 48dp 안팎인 것. */
    const val ICON = .9f
}

/** 빠르게 눌러도 이만큼은 눌린 모습을 보인 뒤에 돌아온다. */
private const val LANDED = .7f
/** 애니메이션을 끈 휴대폰에서 회색 판을 보여 주는 최소 시간. */
private const val HOLD = 80L

/**
 * 누름을 받아 그림만 줄인다. 스크롤되는 곳에서 빠르게 누르면 누름과 뗌이 한 장면에 함께 온다.
 * 상태로 바꿔 읽으면 그 사이를 놓치므로 신호를 받은 자리에서 바로 움직인다.
 * 자리와 누를 수 있는 넓이는 그대로다. 함께 줄이면 가장자리를 누른 손가락이 밖으로 나간 것이 되어 눌리지 않는다.
 */
private abstract class PressNode(protected var source: InteractionSource) :
    DelegatingNode(), DrawModifierNode, CompositionLocalConsumerModifierNode {
    private var depth = Animatable(0f)
    private val held = mutableListOf<PressInteraction.Press>()
    private var back: Job? = null
    private var following: Job? = null
    private var still = false
    protected abstract val to: Float
    /** 눌린 정도. 0이면 가만히 있고 1이면 다 눌렸다. */
    protected val down get() = depth.value.coerceIn(0f, 1f)

    override fun onAttach() = follow()

    protected fun follow() {
        following?.cancel()
        back?.cancel()
        held.clear()
        depth = Animatable(0f)
        following = coroutineScope.launch { source.interactions.collect(::take) }
    }

    protected open fun take(interaction: Interaction) {
        when (interaction) {
            is PressInteraction.Press -> press(interaction)
            is PressInteraction.Release -> release(interaction.press)
            is PressInteraction.Cancel -> release(interaction.press)
        }
    }

    private fun press(press: PressInteraction.Press) {
        held += press
        back?.cancel()
        still = currentValueOf(LocalContext).still
        coroutineScope.launch { if (still) depth.snapTo(1f) else depth.animateTo(1f, Feel.rapid()) }
    }

    private fun release(press: PressInteraction.Press) {
        if (!held.remove(press) || held.isNotEmpty()) return
        back = coroutineScope.launch {
            land()
            if (still) depth.snapTo(0f) else depth.animateTo(0f, Feel.quick())
        }
    }

    private suspend fun land() {
        if (!still) {
            while (depth.value < LANDED) withFrameNanos { }
            return
        }
        val start = withFrameMillis { it }
        while (withFrameMillis { it } - start < HOLD) { }
    }

    protected inline fun DrawScope.shrunk(draw: DrawScope.() -> Unit) {
        val size = if (still) 1f else 1 - (1 - to) * depth.value
        if (size == 1f) draw() else scale(size, block = draw)
    }
}

/** 바탕까지 함께 줄어야 하는 카드와 단추에 쓴다. 바탕을 칠하기 전에 붙인다. */
fun Modifier.pressScale(source: InteractionSource, to: Float = Pressed.ROW): Modifier = this then PressElement(source, to)

private data class PressElement(val source: InteractionSource, val to: Float) : ModifierNodeElement<ScaleNode>() {
    override fun create() = ScaleNode(source, to)
    override fun update(node: ScaleNode) = node.update(source, to)
    override fun InspectorInfo.inspectableProperties() {
        name = "pressScale"
        properties["to"] = to
    }
}

private class ScaleNode(source: InteractionSource, override var to: Float) : PressNode(source) {
    fun update(source: InteractionSource, to: Float) {
        this.to = to
        if (this.source === source) return
        this.source = source
        if (isAttached) follow()
    }

    override fun ContentDrawScope.draw() = shrunk { this@draw.drawContent() }
}

/** 바탕이 없는 것에 쓴다. 물결과 초점 표시는 Material 그대로 두고 안의 것만 줄인다. */
data class PressRipple(private val to: Float = Pressed.ROW) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatingNode = RippleNode(interactionSource, to)
}

private class RippleNode(source: InteractionSource, override val to: Float) : PressNode(source) {
    // 그리는 노드 둘을 나란히 맡기면 안의 것이 두 번 그려진다. 물결을 직접 불러, 안의 것을 그릴 차례에만 줄인다.
    private val ripple = delegate(createRippleModifierNode(source, bounded = true, radius = Dp.Unspecified,
        color = { currentValueOf(LocalContentColor) }, rippleAlpha = { RippleDefaults.RippleAlpha })) as DrawModifierNode

    override fun ContentDrawScope.draw() {
        val whole = this
        val inside = object : ContentDrawScope, DrawScope by whole {
            override fun drawContent() = whole.shrunk { whole.drawContent() }
        }
        with(ripple) { inside.draw() }
    }
}

/**
 * 바탕이 없는 줄에 쓴다. 눌린 동안 둥근 회색 판이 물결을 대신해 나타나고, 판과 안의 것이 함께 줄어든다.
 * 판은 옆으로 [out]만큼 넓어 글자의 자리를 옮기지 않는다. 키보드로 고른 줄에는 판이 머문다. 앞에서 clip으로 자르면 넓힌 곳이 보이지 않는다.
 */
data class PressPlate(private val out: Dp = 8.dp, private val to: Float = Pressed.ROW) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatingNode = PlateNode(interactionSource, out, to)
}

private class PlateNode(source: InteractionSource, private val out: Dp, override val to: Float) : PressNode(source) {
    private val focus = mutableStateListOf<Interaction>()
    private val hover = mutableStateListOf<Interaction>()

    override fun take(interaction: Interaction) {
        super.take(interaction)
        when (interaction) {
            is FocusInteraction.Focus -> focus += interaction
            is FocusInteraction.Unfocus -> focus -= interaction.focus
            is HoverInteraction.Enter -> hover += interaction
            is HoverInteraction.Exit -> hover -= interaction.enter
        }
    }

    override fun ContentDrawScope.draw() = shrunk {
        val shade = PLATE * down + if (focus.isNotEmpty()) FOCUSED else if (hover.isNotEmpty()) HOVERED else 0f
        if (shade > 0f) {
            val side = out.toPx()
            drawRoundRect(currentValueOf(LocalContentColor), Offset(-side, 0f), Size(size.width + side * 2, size.height),
                CornerRadius(12.dp.toPx()), alpha = shade)
        }
        this@draw.drawContent()
    }
}

private const val PLATE = .07f
private const val FOCUSED = .12f
private const val HOVERED = .05f

/** 누르면 물결의 동그라미까지 함께 줄어드는 그림 단추. */
@Composable
fun PressIcon(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    IconButton(onClick, modifier.pressScale(source, Pressed.ICON), enabled, interactionSource = source, content = content)
}

/** 누르면 줄어드는 글자 단추. */
@Composable
fun PressText(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    TextButton(onClick, modifier.pressScale(source, Pressed.TEXT), enabled, interactionSource = source, content = content)
}

/** [PressButton]의 바탕. */
enum class Look { FILL, SOFT, LINE }

/** 누르면 바탕까지 줄어드는 단추. */
@Composable
fun PressButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, look: Look = Look.FILL,
    padding: PaddingValues = ButtonDefaults.ContentPadding, shape: Shape = ButtonDefaults.shape, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val primary = MaterialTheme.colorScheme.primary
    Button(onClick, modifier.pressScale(source, Pressed.BUTTON).then(if (look == Look.FILL) Modifier.jelly(shape, primary, enabled) else Modifier), enabled, shape, colors = when (look) {
        Look.FILL -> jellyColors()
        Look.SOFT -> ButtonDefaults.filledTonalButtonColors()
        Look.LINE -> ButtonDefaults.outlinedButtonColors(contentColor = primary)
    }, border = if (look == Look.LINE) BorderStroke(1.dp, primary.copy(alpha = if (enabled) .5f else .2f)) else null,
        elevation = null, contentPadding = padding, interactionSource = source, content = content)
}

/** 색이 있는 단추의 면. 위쪽이 조금 밝고 테두리가 빛을 받아 젤리처럼 보인다. 글자는 [color]와 견주어 읽혀야 한다. [lift]는 단추의 색이 바탕에 번진다. */
fun Modifier.jelly(shape: Shape, color: Color, enabled: Boolean = true, lift: Boolean = false): Modifier = if (!enabled) this else
    (if (lift) dropShadow(shape, Shadow(radius = 16.dp, spread = (-4).dp, color = color.copy(alpha = .32f), offset = DpOffset(0.dp, 6.dp))) else this)
        .background(Brush.verticalGradient(listOf(lerp(color, Color.White, .06f), color)), shape)
        .border(1.dp, Brush.verticalGradient(0f to Color.White.copy(alpha = .5f), .45f to Color.White.copy(alpha = .08f), 1f to Color.White.copy(alpha = .14f)), shape)

/** [jelly]를 깐 단추의 색. 면은 [jelly]가 칠한다. */
@Composable
fun jellyColors() = ButtonDefaults.buttonColors(containerColor = Color.Transparent)
