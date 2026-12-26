package io.github.xkg4real.leap.concept

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp

internal val LocalGlass = staticCompositionLocalOf { false }
private val fieldBase = Color(0xFFE3EEF8)
private val whiteWash = Color.White.copy(alpha = .60f)
internal val glassBase = whiteWash.compositeOver(fieldBase)

/**
 * Keep the light field fixed behind the scrolling surfaces. The colour transitions
 * are soft at source, so text and logos never pass through a blur layer.
 * [above] and [below] are pixels of system bar the page also paints, so no edge shows where the content starts.
 */
internal fun Modifier.glassBackground(grouped: Boolean, wide: Boolean = false, above: Int = 0, below: Int = 0) = drawWithCache {
    val start = Offset(0f, -above.toFloat())
    val area = Size(size.width, size.height + above + below)
    fun DrawScope.fill(brush: Brush, alpha: Float = 1f) = drawRect(brush, start, area, alpha)
    fun DrawScope.fill(color: Color) = drawRect(color, start, area)
    val w = size.width
    val h = size.height
    val field = Brush.verticalGradient(
        0f to Color(0xFFF6FAFF), .42f to Color(0xFFDDEBFB),
        .75f to Color(0xFFF1F6FC), 1f to fieldBase,
    )
    val ice = Brush.radialGradient(
        0f to Color(0xB579B7FF), .63f to Color(0x539AD2FF), 1f to Color(0x009AD2FF),
        center = Offset(w * 1.03f, h * .19f), radius = w * .83f,
    )
    val sea = Brush.radialGradient(
        0f to Color(0x8F72DCCB), 1f to Color(0x0072DCCB),
        center = Offset(-w * .08f, h * .63f), radius = minOf(w * .75f, h * .37f),
    )
    // A broad curved highlight stays visible through the edges of adjacent cards.
    val reflection = Brush.radialGradient(
        0f to Color.Transparent, .69f to Color.Transparent,
        .84f to Color(0x1FFFFFFF), .9f to Color(0x85FFFFFF),
        .91f to Color(0x60FFFFFF), 1f to Color.Transparent,
        center = Offset(w * 1.23f, -h * .24f), radius = h * .87f,
    )
    // On a screen wider than the page the field melts into the plain backdrop beside it.
    val edges = if (!wide) null else Brush.horizontalGradient(
        0f to glassBase, .14f to glassBase.copy(alpha = 0f), .86f to glassBase.copy(alpha = 0f), 1f to glassBase,
    )
    onDrawBehind {
        fill(field)
        if (grouped) {
            fill(ice)
            fill(sea)
            fill(reflection)
        } else {
            fill(ice, alpha = .4f)
            fill(Color.White.copy(alpha = .56f))
        }
        // Lighten the original blue and mint together, below all content.
        fill(whiteWash)
        if (edges != null) fill(edges)
    }
}

/** A plain page colour that also covers the system bars. */
internal fun Modifier.plainBackground(color: Color, above: Int, below: Int) = drawBehind {
    drawRect(color, Offset(0f, -above.toFloat()), Size(size.width, size.height + above + below))
}

private val frost = Brush.linearGradient(
    0f to Color(0xEEFFFFFF), .46f to Color(0xAEFFFFFF),
    .81f to Color(0x94FFFFFF), 1f to Color(0xBDFFFFFF),
)
private val rim = Brush.linearGradient(
    0f to Color.White, .34f to Color(0xDBFFFFFF), .68f to Color(0x55FFFFFF), 1f to Color.White,
)
private val cardShadow = Shadow(
    radius = 10.dp, spread = (-2).dp, color = Color(0x20426A91), offset = DpOffset(0.dp, 4.dp),
)
private val dockShadow = Shadow(
    radius = 12.dp, color = Color(0x29406391), offset = DpOffset(0.dp, 3.dp),
)

internal fun Modifier.glassSurface(shape: Shape, dock: Boolean = false): Modifier =
    dropShadow(shape, if (dock) dockShadow else cardShadow)
        .clip(shape)
        .background(frost)
        .border(if (dock) 1.5.dp else 1.dp, rim, shape)

private val tint = Brush.verticalGradient(listOf(Color(0xE1E3F3FF), Color(0xDBC1DEFF)))
private val tintEdge = Brush.verticalGradient(listOf(Color.White, Color(0x5274AFF3)))

internal fun Modifier.glassSelection(shape: Shape): Modifier =
    background(tint, shape).border(1.dp, tintEdge, shape)
