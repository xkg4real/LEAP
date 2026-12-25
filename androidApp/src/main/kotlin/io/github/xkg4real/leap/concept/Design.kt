package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.R
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.followup.Stage
import kotlinx.coroutines.flow.first
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val light = lightColorScheme(
    primary = Color(0xFF1761D3), onPrimary = Color.White,
    primaryContainer = Color(0xFFE7F0FF), onPrimaryContainer = Color(0xFF124C9E),
    secondary = Color(0xFF00765F), secondaryContainer = Color(0xFFDAF6EE),
    surface = Color.White, onSurface = Color(0xFF191F28),
    onSurfaceVariant = Color(0xFF5F6978), surfaceVariant = Color(0xFFEFF2F6),
    outline = Color(0xFF818C99), outlineVariant = Color(0xFFE7EAF0),
    surfaceContainerLow = Color.White, surfaceContainerHigh = Color.White,
    surfaceContainerHighest = Color(0xFFEFF2F6), // 꺼진 스위치의 바탕. 정하지 않으면 기본 보라색이 섞인다.
    background = Color.White, onBackground = Color(0xFF191F28),
    error = Color(0xFFC13346), tertiary = Color(0xFFA45C00),
)
private val glass = light.copy(
    primary = Color(0xFF1055BF), primaryContainer = Color(0xFFD6E9FF),
    secondary = Color(0xFF006B59), error = Color(0xFFAE2F44),
    onSurface = Color(0xFF12243B), onSurfaceVariant = Color(0xFF465872),
    background = glassBase, surfaceContainerLow = glassBase,
    surfaceVariant = Color(0xFFE4EDF6), outlineVariant = Color(0xFFD4E1EE),
    surfaceContainerHighest = Color(0xFFE4EDF6),
)
private val gray = lightColorScheme(
    primary = Color(0xFF103A85), onPrimary = Color(0xFFF2F6FF),
    primaryContainer = Color(0xFFCEDFF8), onPrimaryContainer = Color(0xFF103A85),
    secondary = Color(0xFF004D41), secondaryContainer = Color(0xFFB0D7CD),
    surface = Color(0xFFC3CAD3), onSurface = Color(0xFF151E2A),
    onSurfaceVariant = Color(0xFF323E4D), surfaceVariant = Color(0xFFB0BAC7),
    outline = Color(0xFF536173), outlineVariant = Color(0xFFA0ABBA),
    surfaceContainerLow = Color(0xFFA1ABB7), surfaceContainerHigh = Color(0xFFCFD6DF),
    surfaceContainerHighest = Color(0xFFB0BAC7),
    background = Color(0xFFA1ABB7), onBackground = Color(0xFF151E2A),
    error = Color(0xFF861D32), tertiary = Color(0xFF6A3800),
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
    error = Color(0xFFFF7886), tertiary = Color(0xFFFFBC62),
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
        MaterialTheme(colorScheme = colors, typography = type, content = content)
    }
}

// Deeper fills keep the chart segments distinct against the mid-tone surface.
internal val chartBlue: Color @Composable get() =
    if (paper == gray.surface) Color(0xFF245EC0) else Color(0xFF4287F8)
internal val chartMint: Color @Composable get() =
    if (paper == gray.surface) Color(0xFF007C67) else Color(0xFF34C5A2)
internal val chartOrange: Color @Composable get() =
    if (paper == gray.surface) Color(0xFFAC5905) else Color(0xFFF1A039)

internal fun won(amount: Long) = NumberFormat.getIntegerInstance(Locale.KOREA).format(amount) + "원"
private val koreanDate = DateTimeFormatter.ofPattern("M월 d일", Locale.KOREA)
/** The year is left out only when it is the same as [today]'s. */
internal fun date(day: Long, today: Long): String = LocalDate.ofEpochDay(day).let {
    if (it.year == LocalDate.ofEpochDay(today).year) it.format(koreanDate) else "${it.year}년 ${it.format(koreanDate)}"
}

@Composable
internal fun Title(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, color = ink, style = type.headlineMedium)
}

@Composable
internal fun Section(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.semantics { heading() }, color = ink, style = type.titleLarge.copy(fontSize = 19.sp))
}

@Composable
internal fun Note(text: String, modifier: Modifier = Modifier, color: Color = muted) {
    Text(text, modifier, color = color, style = type.labelMedium)
}

@Composable
internal fun Gap(size: Int = 16) = Spacer(Modifier.size(size.dp))

@Composable
internal fun Rule() = HorizontalDivider(color = line, thickness = 1.dp)

@Composable
internal fun Symbol(name: String, size: Int = 22, tint: Color = ink) {
    Icon(painterResource(glyph(name)), null, Modifier.size(size.dp), tint = tint)
}

/** Group related rows on one surface, keeping the whole row as the touch target. */
@Composable
internal fun Panel(
    top: Int = 20, bottom: Int = 12, onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)
    val source = remember { MutableInteractionSource() }
    val press = if (onClick != null) Modifier.pressScale(source) else Modifier
    val tap = if (onClick != null) Modifier.clickable(
        interactionSource = source, indication = ripple(), role = Role.Button, onClick = onClick,
    ) else Modifier
    val surface = when {
        LocalGlass.current -> Modifier.glassSurface(shape)
        paper == backdrop -> Modifier.clip(shape).background(paper).border(1.dp, line, shape)
        else -> Modifier.clip(shape).background(paper)
    }
    Column(Modifier.fillMaxWidth().then(press).then(surface).then(tap)
        .padding(horizontal = if (compact) 16.dp else 20.dp).padding(top = top.dp, bottom = bottom.dp),
        content = content)
}

@Composable
internal fun Mark(name: String, size: Int = 42) {
    val letters = initials(name)
    val tone = when (name) {
        "check", "done", "shield", "insurance", "income" -> mint
        "power", "bell", "folder", "savings" -> amber
        "gift" -> danger
        else -> blue
    }
    Box(Modifier.joinMark().size(size.dp).background(tone.copy(alpha = .13f), RoundedCornerShape((size * .36f).dp)),
        contentAlignment = Alignment.Center) {
        if (letters == null) Symbol(name, (size * .55f).toInt(), tone)
        // 이름은 바로 옆에 있으므로 화면 읽기에서는 건너뛴다. 타일 크기가 고정이라 글자 크기 설정을 따르지 않는다.
        else Text(letters, Modifier.clearAndSetSemantics {}, color = tone, maxLines = 1, softWrap = false,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight(700), lineHeight = TextUnit.Unspecified,
                fontSize = with(LocalDensity.current) { (size * if (letters.length > 1) .4f else .46f).dp.toSp() }))
    }
}

@Composable
internal fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .98f else 1f, tween(60), label = "Press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
internal fun LineItem(
    title: String, subtitle: String? = null, value: String? = null, icon: String? = null,
    accent: Boolean = false, valueColor: Color = if (accent) blue else ink,
    leading: (@Composable () -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val target = if (onClick != null) Modifier.pressScale(source)
        .clip(RoundedCornerShape(10.dp))
        .clickable(interactionSource = source, indication = ripple(), role = Role.Button, onClick = onClick)
    else Modifier
    val stacked = compact || (value != null && title.length + value.length > 24)
    val action = accent && onClick != null && value != null
    // The date rail spans the full row, even when a service name wraps.
    val railHeight = if (leading != null) Modifier.height(IntrinsicSize.Min) else Modifier
    Row(Modifier.fillMaxWidth().then(target).heightIn(min = 68.dp).then(railHeight),
        verticalAlignment = Alignment.CenterVertically) {
        leading?.invoke()
        if (icon != null) {
            Mark(icon, size = if (leading == null) 42 else 38)
            Gap(if (leading == null) 12 else 9)
        }
        Column(Modifier.weight(1f).padding(vertical = 9.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, modifier = Modifier.joinName(), style = type.titleMedium, color = ink)
            if (!subtitle.isNullOrEmpty()) Note(subtitle)
            if (value != null && stacked) Text(value, style = type.titleSmall, color = valueColor)
        }
        if (value != null && !stacked) {
            Gap(8)
            if (action) {
                val fill = if (valueColor == blue) sky else valueColor.copy(alpha = .12f)
                val shape = RoundedCornerShape(12.dp)
                val tile = if (LocalGlass.current && valueColor == blue) Modifier.glassSelection(shape)
                    else Modifier.background(fill, shape)
                Text(value, style = type.titleSmall, color = valueColor,
                    modifier = tile.padding(horizontal = 13.dp, vertical = 8.dp))
            } else Text(value, style = type.titleMedium, color = valueColor)
        }
        if (onClick != null && !action) {
            Gap(4)
            Symbol("next", 17, if (accent) blue else muted)
        }
    }
}

@Composable
internal fun Primary(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(onClick = onClick, enabled = enabled, interactionSource = source, shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).pressScale(source)) {
        Text(text, style = type.titleMedium)
    }
}

@Composable
internal fun Secondary(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    FilledTonalButton(onClick = onClick, enabled = enabled, interactionSource = source,
        colors = ButtonDefaults.filledTonalButtonColors(containerColor = wash, contentColor = ink),
        shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .pressScale(source)) { Text(text, style = type.titleMedium, color = if (enabled) ink else muted) }
}

@Composable
internal fun TextAction(text: String, danger: Boolean = false, accessibilityLabel: String? = null, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp).semantics {
        if (accessibilityLabel != null) contentDescription = accessibilityLabel
    }) {
        Text(text, color = if (danger) MaterialTheme.colorScheme.error else blue, style = type.titleSmall)
    }
}

@Composable
internal fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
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
internal fun ForeignTotal(foreign: Map<Currency, Long>, explain: Boolean = true) {
    if (foreign.isEmpty()) return
    Gap(4)
    Text("+ ${foreign.text()}", color = ink, style = type.titleLarge)
    if (explain) Note("외화는 환산하지 않고 따로 합산해요.")
}

/** 자릿수는 오른쪽에서부터 고정한다. 값이 달라진 숫자만 짧게 굴린다. */
@Composable
internal fun HeroAmount(amount: Long, initial: Long = amount, currency: Currency = Currency.KRW) {
    var displayed by remember { mutableLongStateOf(initial) }
    val page = LocalMotion.current?.visibility?.transition
    LaunchedEffect(amount) {
        if (displayed != amount && page != null) {
            snapshotFlow { page.currentState }.first { it != EnterExitState.PreEnter }
        }
        displayed = amount
    }
    val label = currency.format(displayed)
    if (compact) {
        Text(label, style = type.headlineMedium, color = ink)
        return
    }
    Row(Modifier.clearAndSetSemantics { contentDescription = label; liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically) {
        label.forEachIndexed { position, digit ->
            key(label.length - position) {
                AnimatedContent(digit, transitionSpec = {
                    slideInVertically(tween(240)) { it / 2 } + fadeIn(tween(160)) togetherWith
                        slideOutVertically(tween(200)) { -it / 2 } + fadeOut(tween(140))
                }, label = "Amount") {
                    Text(it.toString(), color = ink, style = type.headlineLarge)
                }
            }
        }
    }
}
