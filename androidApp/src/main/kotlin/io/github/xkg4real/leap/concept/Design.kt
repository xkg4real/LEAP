package io.github.xkg4real.leap.concept

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.assistant.ui.Feel
import io.github.xkg4real.leap.assistant.ui.PressPlate
import io.github.xkg4real.leap.assistant.ui.PressRipple
import io.github.xkg4real.leap.assistant.ui.Pressed
import io.github.xkg4real.leap.assistant.ui.pressScale
import io.github.xkg4real.leap.assistant.ui.still
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.shortDate
import io.github.xkg4real.leap.assistant.ui.jelly
import io.github.xkg4real.leap.assistant.ui.jellyColors
import io.github.xkg4real.leap.followup.Stage
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.flow.first

// 밝은 화면의 색은 흰 카드와 옅은 바탕에서 글자의 명암비 4.5:1을 지키는 가장 산뜻한 값이다.
private val light = lightColorScheme(
    primary = Color(0xFF1E63EA), onPrimary = Color.White,
    primaryContainer = Color(0xFFEAF2FF), onPrimaryContainer = Color(0xFF1449B4),
    secondary = Color(0xFF007A60), secondaryContainer = Color(0xFFD5F7EB),
    surface = Color.White, onSurface = Color(0xFF191F28),
    onSurfaceVariant = Color(0xFF5F6978), surfaceVariant = Color(0xFFEDF1F6),
    outline = Color(0xFF818C99), outlineVariant = Color(0xFFE8ECF2),
    surfaceContainerLow = Color(0xFFF5F7FB), surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFE6EBF2), // 꺼진 스위치의 바탕. 정하지 않으면 기본 보라색이 섞인다.
    background = Color(0xFFF5F7FB), onBackground = Color(0xFF191F28),
    error = Color(0xFFCB2C42), errorContainer = Color(0xFFFDEDEF), onErrorContainer = Color(0xFFC2283E), tertiary = Color(0xFFAB5B00),
)
private val glass = light.copy(
    primary = Color(0xFF1C5FE2), primaryContainer = Color(0xFFE2EEFF),
    secondary = Color(0xFF00755C), error = Color(0xFFC62B41),
    errorContainer = Color(0xFFFBE9EC), onErrorContainer = Color(0xFFBC263B),
    onSurface = Color(0xFF17212F), onSurfaceVariant = Color(0xFF515D6F),
    background = glassBase, surfaceContainerLow = glassBase,
    surfaceVariant = Color(0xFFEAF0F7), outlineVariant = Color(0xFFDFE7F0),
    surfaceContainerHighest = Color(0xFFE2EAF3),
)
private val gray = lightColorScheme(
    primary = Color(0xFF103A85), onPrimary = Color(0xFFF2F6FF),
    primaryContainer = Color(0xFFCEDFF8), onPrimaryContainer = Color(0xFF103A85),
    secondary = Color(0xFF00463B), secondaryContainer = Color(0xFFB0D7CD),
    surface = Color(0xFFC3CAD3), onSurface = Color(0xFF151E2A),
    onSurfaceVariant = Color(0xFF323E4D), surfaceVariant = Color(0xFFB0BAC7),
    outline = Color(0xFF536173), outlineVariant = Color(0xFFA0ABBA),
    surfaceContainerLow = Color(0xFFA1ABB7), surfaceContainerHigh = Color(0xFFCFD6DF),
    surfaceContainerHighest = Color(0xFFB0BAC7),
    background = Color(0xFFA1ABB7), onBackground = Color(0xFF151E2A),
    error = Color(0xFF75162A), errorContainer = Color(0xFFD9B9BF), onErrorContainer = Color(0xFF6A1024), tertiary = Color(0xFF5F3200),
)
private val dark = darkColorScheme(
    primary = Color(0xFF75AEFF), onPrimary = Color(0xFF071933),
    primaryContainer = Color(0xFF212F49), onPrimaryContainer = Color(0xFFABCFFF),
    secondary = Color(0xFF54D9B4), secondaryContainer = Color(0xFF183D36),
    surface = Color(0xFF1C1D21), onSurface = Color(0xFFF4F5F7),
    onSurfaceVariant = Color(0xFFA7ACB8), surfaceVariant = Color(0xFF2B2D34),
    outline = Color(0xFF8C929D), outlineVariant = Color(0xFF33363C),
    surfaceContainerLow = Color(0xFF101114), surfaceContainerHigh = Color(0xFF26282F),
    surfaceContainerHighest = Color(0xFF2B2D34),
    background = Color(0xFF101114), onBackground = Color(0xFFF4F5F7),
    error = Color(0xFFFF7886), errorContainer = Color(0xFF4A2328), onErrorContainer = Color(0xFFFFB3BB), tertiary = Color(0xFFFFBC62),
)

internal val backdrop: Color @Composable get() = MaterialTheme.colorScheme.surfaceContainerLow
internal val mint: Color @Composable get() = MaterialTheme.colorScheme.secondary
internal val sky: Color @Composable get() = MaterialTheme.colorScheme.primaryContainer
internal val ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
internal val paper: Color @Composable get() = MaterialTheme.colorScheme.surface
internal val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val blue: Color @Composable get() = MaterialTheme.colorScheme.primary
internal val wash: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
internal val line: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
internal val danger: Color @Composable get() = MaterialTheme.colorScheme.error
/** [tone]의 말을 올릴 옅은 면과 그 위의 글자색. 색을 투명하게 깔면 놓인 바탕에 따라 읽기 어려워져 면마다 색을 정해 둔다. */
@Composable
internal fun softly(tone: Color): Pair<Color, Color> = MaterialTheme.colorScheme.run {
    when (tone) {
        primary -> primaryContainer to tone
        secondary -> secondaryContainer to tone
        error -> errorContainer to onErrorContainer
        else -> surfaceVariant to tone
    }
}
internal val amber: Color @Composable get() = MaterialTheme.colorScheme.tertiary
internal val compact: Boolean @Composable get() =
    LocalWindowInfo.current.containerSize.width / LocalDensity.current.density / LocalDensity.current.fontScale < 295f

internal val roomy: Boolean @Composable get() =
    LocalWindowInfo.current.containerSize.width / LocalDensity.current.density / LocalDensity.current.fontScale >= 360f

@Composable
internal fun Stage.tone() = when (this) {
    Stage.CHARGED -> danger
    Stage.NO_CHARGE, Stage.RESOLVED -> mint
    Stage.UPCOMING -> muted
    Stage.DUE -> blue
}

private val pretendard = FontFamily(
    listOf(400, 500, 600, 700, 800).map { weight ->
        Font(R.font.pretendard, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))
    }
)

private fun style(size: Int, height: Int, weight: Int) = TextStyle(
    fontFamily = pretendard, fontWeight = FontWeight(weight),
    fontSize = size.sp, lineHeight = height.sp, letterSpacing = (-size * .023f).sp,
    fontFeatureSettings = "tnum",
    // 줄 끝에서 "확 / 인"처럼 낱말이 갈라지거나 마지막 줄에 한 낱말만 남지 않게 줄 길이를 고르게 나눈다.
    lineBreak = LineBreak(LineBreak.Strategy.Balanced, LineBreak.Strictness.Strict, LineBreak.WordBreak.Phrase),
)

private val type = Typography(
    headlineLarge = style(32, 40, 700), headlineMedium = style(26, 34, 700),
    headlineSmall = style(22, 30, 700), titleLarge = style(20, 28, 700),
    titleMedium = style(17, 24, 600), titleSmall = style(15, 22, 600),
    bodyLarge = style(16, 24, 400), bodyMedium = style(15, 22, 400),
    bodySmall = style(13, 19, 500), labelLarge = style(16, 22, 600),
    labelMedium = style(14, 20, 500), labelSmall = style(12, 17, 500),
)

@Composable
internal fun ConceptTheme(mode: DisplayMode, content: @Composable () -> Unit) {
    val colors = when (mode) {
        DisplayMode.SYSTEM -> if (isSystemInDarkTheme()) dark else light
        DisplayMode.GLASS -> glass
        DisplayMode.LIGHT -> light
        DisplayMode.GRAY -> gray
        DisplayMode.DARK -> dark
    }
    CompositionLocalProvider(LocalGlass provides (mode == DisplayMode.GLASS)) {
        MaterialTheme(colorScheme = colors, typography = type) {
            // 누르는 모습을 따로 정하지 않은 것도 모두 눌린 만큼 줄어든다.
            CompositionLocalProvider(LocalIndication provides PressRipple(), content = content)
        }
    }
}

// 그래프도 픽토그램과 같은 파랑, 초록, 주황을 쓴다. 표면마다 명암비 3:1을 넘기려고 밝기만 조절했다.
@Composable
private fun chart(onLight: Long, onGray: Long, onDark: Long) =
    Color(if (paper == gray.surface) onGray else if (paper == dark.surface) onDark else onLight)
internal val chartBlue: Color @Composable get() = chart(0xFF2F7DF6, 0xFF0F55C0, 0xFF4B95F0)
internal val chartMint: Color @Composable get() = chart(0xFF00997F, 0xFF00664F, 0xFF00A888)
internal val chartOrange: Color @Composable get() = chart(0xFFEC5B18, 0xFFA03C06, 0xFFF16B2D)
/** 비교하려고 옆에 두는 지난달과 고르지 않은 달. 카드 위에서 겨우 3:1을 넘겨 지금 달보다 앞에 나서지 않게 한다. */
internal val lastMonth: Color @Composable get() = chart(0xFF838B96, 0xFF656D79, 0xFF6A707B)

internal fun won(amount: Long) = NumberFormat.getIntegerInstance(Locale.KOREA).format(amount) + "원"
internal fun date(day: Long, today: Long) = shortDate(day, today)

@Composable
internal fun Title(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, color = ink, style = type.headlineMedium)
}

/** 카드가 놓이는 화면의 제목 줄. 카드가 없는 화면의 제목과 왼쪽 끝이 같다. */
@Composable
internal fun PageTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).padding(top = 8.dp, bottom = 12.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Title(text, Modifier.weight(1f).padding(end = 16.dp))
        if (action != null) TextAction(action, flush = true, onClick = onAction)
    }
}

@Composable
internal fun Section(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, color = ink, style = type.titleLarge.copy(fontSize = 19.sp))
}

/** 제목과 같은 줄의 끝에 누를 말을 둔다. 단추는 48dp를 지키되 줄 높이를 늘리지 않아서 제목의 자리가 다른 카드와 같다. */
@Composable
internal fun Section(text: String, action: String, accessibilityLabel: String? = null, modifier: Modifier = Modifier, onAction: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Section(text, modifier.weight(1f).padding(end = 16.dp))
        val height = with(LocalDensity.current) { type.titleLarge.lineHeight.roundToPx() }
        Box(Modifier.layout { measurable, constraints ->
            val button = measurable.measure(constraints.copy(minHeight = 0))
            layout(button.width, height) { button.place(0, (height - button.height) / 2) }
        }) { TextAction(action, accessibilityLabel = accessibilityLabel, flush = true, onClick = onAction) }
    }
}

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier, color: Color = muted) {
    Text(text, modifier, color = color, style = type.labelMedium)
}

@Composable
internal fun Gap(size: Int = 16) = Spacer(Modifier.size(size.dp))

/** 누를 수 없는 이름과 값 한 줄. 여러 줄이 이어지므로 이름은 흐리게, 값은 또렷하게 둔다. */
@Composable
internal fun InfoRow(label: String, value: String) {
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp).semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Note(label, Modifier.padding(end = 10.dp))
        Text(value, color = ink, fontWeight = FontWeight.Medium, style = type.bodyMedium)
    }
}

@Composable
internal fun Rule() = HorizontalDivider(color = line, thickness = 1.dp)

@Composable
internal fun Symbol(name: String, size: Int = 22, tint: Color = ink) {
    Icon(painterResource(glyph(name)), null, Modifier.size(size.dp), tint = tint)
}

/**
 * 여럿 가운데 고른 것을 나타내는 동그란 체크. 고르는 순간에만 선이 그려지고, 처음부터 골라져 있던 것은 다 그려진 채로 있다.
 * [ring]이 아니면 고르지 않은 자리를 비워 둔다.
 */
@Composable
internal fun CheckMark(checked: Boolean, ring: Boolean = true) {
    val fill = blue
    val edge = MaterialTheme.colorScheme.outline
    val pen = MaterialTheme.colorScheme.onPrimary
    val still = LocalContext.current.still
    val drawn = remember { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked) {
        if (!checked) drawn.snapTo(0f) else if (still) drawn.snapTo(1f) else drawn.animateTo(1f, tween(150, easing = settle))
    }
    Canvas(Modifier.size(26.dp)) {
        if (checked) {
            drawCircle(fill)
            checkStroke(pen, drawn.value)
        } else if (ring) drawCircle(edge, size.width / 2 - 1.dp.toPx(), style = Stroke(1.5.dp.toPx()))
    }
}

/** 체크의 선을 왼쪽 끝부터 [drawn]만큼 그린다. */
internal fun DrawScope.checkStroke(color: Color, drawn: Float) {
    if (drawn <= 0f) return
    val unit = size.width / 26f
    // 짧은 앞 획이 전체 길이의 3분의 1이다.
    val first = (drawn * 3).coerceAtMost(1f)
    val second = (drawn * 3 - 1).coerceAtLeast(0f) / 2
    drawPath(Path().apply {
        moveTo(7.6f * unit, 13.4f * unit)
        lineTo((7.6f + 3.8f * first) * unit, (13.4f + 3.8f * first) * unit)
        if (second > 0f) lineTo((11.4f + 7.2f * second) * unit, (17.2f - 7.8f * second) * unit)
    }, color, style = Stroke(2.4f * unit, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Group related rows on one surface, keeping the whole row as the touch target. [pressed]는 눌렀을 때의 크기다. */
@Composable
internal fun Panel(
    top: Int = 20, bottom: Int = 12, onClick: (() -> Unit)? = null, pressed: Float = Pressed.CARD,
    /** 카드와 함께 떠오르고 함께 줄어드는 테두리. */
    around: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val press = if (onClick != null) Modifier.pressScale(source, pressed) else Modifier
    val tap = if (onClick != null) Modifier.clickable(
        interactionSource = source, indication = ripple(), role = Role.Button, onClick = onClick,
    ) else Modifier
    Column(Modifier.fillMaxWidth().rising().then(press).then(around).cardSurface().then(tap)
        .padding(horizontal = if (compact) 16.dp else 20.dp).padding(top = top.dp, bottom = bottom.dp),
        content = content)
}

@Composable
private fun Modifier.cardSurface(): Modifier =
    if (LocalGlass.current) glassSurface(cardShape) else clip(cardShape).background(if (paper == LocalGround.current) wash else paper)

/** 지금 화면의 바탕색. 카드와 같은 흰 바탕에서는 카드를 옅은 회색으로 칠해 보이게 한다. */
internal val LocalGround = compositionLocalOf { Color.Unspecified }

/** 카드의 둥근 모서리. 긴 목록을 한 장으로 잇는 [PanelRow]도 같은 값을 쓴다. */
private val CARD_CORNER = 28.dp
internal val cardShape = RoundedCornerShape(CARD_CORNER)

/**
 * 긴 목록을 카드 한 장으로 보이게 하는 한 줄. 500줄까지 있어 한꺼번에 그리지 않으므로, 줄마다 위아래로 더 큰 카드를 깔고 그 줄만큼만 남긴다.
 * [first]와 [last]인 줄에만 둥근 모서리와 그림자가 보인다.
 */
@Composable
internal fun PanelRow(first: Boolean, last: Boolean, content: @Composable ColumnScope.() -> Unit) {
    Box(Modifier.fillMaxWidth().drawWithContent {
        val edge = CARD_CORNER.toPx()
        clipRect(-edge, if (first) -edge else 0f, size.width + edge, size.height + if (last) edge else 0f) { this@drawWithContent.drawContent() }
    }) {
        Box(Modifier.matchParentSize().layout { measurable, constraints ->
            val hidden = (CARD_CORNER * 2).roundToPx()
            val above = if (first) 0 else hidden
            val height = constraints.maxHeight + above + if (last) 0 else hidden
            val card = measurable.measure(constraints.copy(minHeight = height, maxHeight = height))
            layout(constraints.maxWidth, constraints.maxHeight) { card.place(0, -above) }
        }.cardSurface())
        Column(Modifier.fillMaxWidth().padding(horizontal = if (compact) 16.dp else 20.dp).padding(top = if (first) 8.dp else 0.dp, bottom = if (last) 8.dp else 0.dp),
            content = content)
    }
}

/** 한 화면의 목록을 나누는 탭. 고른 탭 뒤의 알약 하나가 새로 고른 탭으로 미끄러진다. */
@Composable
internal fun <T> PillTabs(options: List<Pair<T, String>>, selected: T, select: (T) -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    val track = if (LocalGlass.current) Modifier.glassSurface(shape) else Modifier.background(line, shape)
    val selection = if (LocalGlass.current) Modifier.glassSelection(CircleShape) else Modifier.background(paper, CircleShape)
    val index = options.indexOfFirst { it.first == selected }
    // 다 와서 한 번 더 튀지 않게 끝까지 부드럽게 멈춘다. 기본값은 한 칸의 1%가 남았을 때 바로 끝낸다.
    val at = animateFloatAsState(index.toFloat(), Feel.quick(), visibilityThreshold = .001f, label = "Pill")
    // 큰 글자에서 탭이 두 줄로 나뉘거나 한 탭의 글자만 접히면 칸의 크기가 서로 달라 지나갈 길이 없다. 그때는 새 자리에 바로 놓는다.
    val ends = remember { mutableStateMapOf<Int, Int>() }
    FlowRow(Modifier.fillMaxWidth().selectableGroup().then(track).padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        options.forEachIndexed { order, (value, label) ->
            val chosen = order == index
            val color = animateColorAsState(if (chosen) blue else muted, tween(160), label = "Filter")
            val source = remember { MutableInteractionSource() }
            // 지나가는 알약이 다른 탭의 글자를 가리지 않게 고른 칸을 뒤에 그린다. 고르는 일은 맨 바깥 칸이 맡는다. 안쪽에 두면 화면 읽기가 몇 번째 탭인지 잘못 센다.
            Box(Modifier.weight(1f).zIndex(if (chosen) -1f else 0f)
                .onPlaced { ends[order] = it.positionInParent().y.toInt() + it.size.height }
                .selectable(chosen, source, null, role = Role.Tab) { select(value) }) {
                if (chosen) Box(Modifier.matchParentSize().graphicsLayer {
                    translationX = if (ends.values.toSet().size > 1) 0f else (at.value - order) * (size.width + 4.dp.toPx())
                }.then(selection))
                Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(CircleShape).indication(source, PressRipple())
                    .padding(horizontal = 6.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                    // 색은 그릴 때 읽어 장면마다 글자를 다시 재지 않는다.
                    BasicText(label, style = MaterialTheme.typography.titleSmall, color = { color.value })
                }
            }
        }
    }
}

@Composable
internal fun Mark(name: String, size: Int = 42) {
    val shape = RoundedCornerShape((size * .36f).dp)
    // 이름은 바로 옆에 있으므로 화면 읽기에서는 건너뛴다. 흰 바탕의 로고는 밝은 카드에서도 타일이 보이게 테두리를 두른다.
    val edge = if (name.startsWith("brand-")) Modifier.border(1.dp, line, shape) else Modifier
    Image(painterResource(picture(name)), null, Modifier.joinMark().size(size.dp).clip(shape).then(edge))
}

@Composable
internal fun LineItem(
    title: String, subtitle: String? = null, value: String? = null, icon: String? = null,
    accent: Boolean = false, valueColor: Color = if (accent) blue else ink,
    leading: (@Composable () -> Unit)? = null, arrow: Boolean? = null, onClick: (() -> Unit)? = null,
) {
    val target = if (onClick != null) Modifier.clickable(null, PressPlate(), role = Role.Button, onClick = onClick) else Modifier
    val stacked = compact || (value != null && title.length + value.length > 24)
    val action = accent && onClick != null && value != null
    // 설명이 길면 누를 말을 이름 옆에 두고 설명은 아래를 넓게 쓴다. 나란히 두면 좁은 칸에서 네댓 줄로 접힌다.
    val wordy = action && !stacked && (subtitle?.length ?: 0) > 26
    val next = arrow ?: (onClick != null && !action)
    val beside = value != null && !stacked && !action
    // The date rail spans the full row, even when a service name wraps.
    val railHeight = if (leading != null) Modifier.height(IntrinsicSize.Min) else Modifier
    val ring = if (onClick != null) Modifier.guided(title, 10.dp, across = 8.dp, along = (-2).dp) else Modifier
    Row(ring.fillMaxWidth().then(target).heightIn(min = 68.dp).then(railHeight),
        verticalAlignment = if (wordy) Alignment.Top else Alignment.CenterVertically) {
        leading?.invoke()
        if (icon != null) {
            Box(if (wordy) Modifier.padding(top = 9.dp) else Modifier) { Mark(icon, size = if (leading == null) 42 else 38) }
            Gap(if (leading == null) 12 else 9)
        }
        Column(Modifier.weight(1f).padding(vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            // 금액을 이름과 같은 줄에 두면 아래의 설명이 금액 밑까지 넓게 쓰여 두세 줄로 접히지 않는다.
            Row(verticalAlignment = Alignment.CenterVertically) {
                val name = if (wordy) Modifier.weight(1f) else Modifier.weight(1f).alignByBaseline()
                Text(title, modifier = name.joinName(), style = type.titleMedium, color = ink)
                if (value != null && beside) {
                    Gap(8)
                    Text(value, modifier = Modifier.alignByBaseline(), style = type.titleMedium, color = valueColor)
                    if (next) NextMark()
                }
                if (value != null && wordy) {
                    Gap(12)
                    ActionPill(value, valueColor)
                }
            }
            if (!subtitle.isNullOrEmpty()) Note(subtitle)
            if (value != null && stacked) Text(value, style = type.titleSmall, color = valueColor)
        }
        if (value != null && action && !stacked && !wordy) {
            Gap(12)
            ActionPill(value, valueColor)
        }
        if (next && !beside) NextMark()
    }
}

/** 이 줄을 누르면 하게 될 일. 줄 전체가 눌리므로 단추로 따로 읽히지 않게 글자로만 둔다. */
@Composable
private fun ActionPill(text: String, tone: Color) {
    val (tile, word) = softly(tone)
    Text(text, (if (LocalGlass.current && tone == blue) Modifier.glassSelection(softShape) else Modifier.background(tile, softShape))
        .padding(horizontal = 15.dp, vertical = 8.dp), color = word, style = type.titleSmall)
}

@Composable
private fun NextMark() {
    Gap(6)
    Symbol("next", 17, muted)
}

/** 화면에서 가장 큰 단추. 알약 모양이고 위에서 빛을 받은 젤리처럼 보인다. */
@Composable
internal fun Primary(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(onClick = onClick, enabled = enabled, interactionSource = source, shape = buttonShape, colors = jellyColors(),
        modifier = Modifier.guided(text, BUTTON / 2).fillMaxWidth().heightIn(min = BUTTON).pressScale(source, Pressed.BUTTON).jelly(buttonShape, blue, enabled, lift = true)) {
        Text(text, style = type.titleMedium, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun Secondary(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    // 유리 화면에서는 카드보다 조금 더 맑은 유리다. 다른 화면에서는 바탕에서도 카드에서도 보이는 회색이다.
    val glass = LocalGlass.current
    FilledTonalButton(onClick = onClick, enabled = enabled, interactionSource = source,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = if (glass) Color.Transparent else MaterialTheme.colorScheme.surfaceContainerHighest, contentColor = ink,
            disabledContainerColor = Color.Unspecified),
        shape = buttonShape, modifier = Modifier.guided(text, BUTTON / 2).fillMaxWidth().heightIn(min = BUTTON)
            .pressScale(source, Pressed.BUTTON).then(if (glass && enabled) Modifier.glassButton(buttonShape) else Modifier)) { Text(text, style = type.titleMedium, textAlign = TextAlign.Center) }
}

private val BUTTON = 56.dp

/** 한 줄이면 알약이고, 큰 글자로 여러 줄이 되면 모서리만 둥글다. 끝까지 둥글면 첫 줄과 끝 줄의 글자가 잘린다. */
private val buttonShape = RoundedCornerShape(BUTTON / 2)
internal val softShape = RoundedCornerShape(24.dp)

/** 작은 단추. [flush]이면 카드의 글자와 왼쪽 끝이 나란한 옅은 색 알약이고, 아니면 대화 상자와 안내에 놓는 글자뿐인 단추다. 누를 수 있는 높이는 늘 48dp다. */
@Composable
internal fun TextAction(
    text: String, danger: Boolean = false, accessibilityLabel: String? = null, flush: Boolean = false, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val tone = if (danger) MaterialTheme.colorScheme.error else blue
    val named = Modifier.widthIn(min = 48.dp).heightIn(min = 48.dp).semantics { if (accessibilityLabel != null) contentDescription = accessibilityLabel }
    if (!flush) {
        TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 12.dp), interactionSource = source,
            modifier = Modifier.guided(text, 24.dp, across = 0.dp, along = (-4).dp).then(named).pressScale(source, Pressed.TEXT)) {
            Text(text, color = tone, style = type.titleSmall)
        }
        return
    }
    val (tile, word) = softly(tone)
    SoftAction(onClick, Modifier.guided(text, 20.dp, across = 3.dp, along = (-3).dp).then(named),
        if (LocalGlass.current && !danger) Modifier.glassSelection(softShape) else Modifier.background(tile, softShape), source) {
        Text(text, color = word, style = type.titleSmall, textAlign = TextAlign.Center)
    }
}

/** 낮은 알약 모양 단추. 보이는 [tile]보다 넓게 눌린다. */
@Composable
internal fun SoftAction(
    onClick: () -> Unit, modifier: Modifier, tile: Modifier, source: MutableInteractionSource = remember { MutableInteractionSource() }, content: @Composable RowScope.() -> Unit,
) = Box(modifier.heightIn(min = 48.dp).clickable(source, null, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
    // 글자를 키워 알약이 48dp보다 커져도 위아래 글과 붙지 않는다.
    Row(Modifier.padding(vertical = 5.dp).pressScale(source, Pressed.TEXT).then(tile).clip(softShape).indication(source, ripple()).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable
internal fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, null, PressPlate(), role = Role.Switch, onValueChange = onChange)
        .heightIn(min = 64.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, style = type.titleMedium)
            if (subtitle != null) Note(subtitle)
        }
        Gap(12)
        Switch(checked, onCheckedChange = null)
    }
}


/** 원화 합계 바로 아래에 둔다. 환율을 조회하지 않으므로 더하지 않았다는 사실을 함께 알린다. */
@Composable
internal fun ForeignTotal(foreign: Map<Currency, Long>, of: Any, explain: Boolean = true) {
    if (foreign.isEmpty()) return
    Gap(4)
    Rolling("+ ${foreign.text()}", of, type.titleLarge)
    if (explain) Note("외화는 환산하지 않고 따로 합산해요.")
}

/**
 * 크게 보여 주는 금액. 마지막으로 본 금액에서 새 금액으로 구른다.
 * [of]는 무엇의 금액인지다. 합계는 [book]을 넘겨, 예시로 바꾸거나 날이 바뀌었을 때 상관없는 금액에서 구르지 않게 한다.
 */
@Composable
internal fun HeroAmount(amount: Long, of: Any, initial: Long = amount, currency: Currency = Currency.KRW) {
    val small = compact
    // 구르는 숫자는 서로 닿지 않게 제목처럼 자간을 좁히지 않는다.
    val style = if (small) type.headlineMedium else type.headlineLarge.copy(letterSpacing = 0.sp)
    Rolling(currency.format(amount), of, style, currency.format(initial), named = !small)
}
