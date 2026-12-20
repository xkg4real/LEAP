package io.github.xkg4real.leap.concept

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val light = lightColorScheme(
    primary = Color(0xFF176B59), onPrimary = Color.White,
    primaryContainer = Color(0xFFE1F2EC), onPrimaryContainer = Color(0xFF135543),
    secondary = Color(0xFF176B59), secondaryContainer = Color(0xFFDAEEE6),
    surface = Color.White, onSurface = Color(0xFF192320),
    onSurfaceVariant = Color(0xFF56645F), surfaceVariant = Color(0xFFF3F6F4),
    outline = Color(0xFF778580), outlineVariant = Color(0xFFE4EAE7),
    surfaceContainerLow = Color.White, surfaceContainerHigh = Color.White,
    background = Color.White, onBackground = Color(0xFF192320),
    error = Color(0xFFB33728), tertiary = Color(0xFF92500C),
)
private val dark = darkColorScheme(
    primary = Color(0xFF91DBC4), onPrimary = Color(0xFF12251F),
    primaryContainer = Color(0xFF173E34), onPrimaryContainer = Color(0xFFA4E3CB),
    secondary = Color(0xFF91DBC4), secondaryContainer = Color(0xFF1C4136),
    surface = Color(0xFF121815), onSurface = Color(0xFFF1F6F3),
    onSurfaceVariant = Color(0xFFBCC8C3), surfaceVariant = Color(0xFF202B26),
    outline = Color(0xFF8D9C94), outlineVariant = Color(0xFF34413B),
    surfaceContainerLow = Color(0xFF1B2421), surfaceContainerHigh = Color(0xFF202B26),
    background = Color(0xFF121815), onBackground = Color(0xFFF1F6F3),
    error = Color(0xFFFFB4A7), tertiary = Color(0xFFF6C582),
)

internal val ink: Color @Composable get() = MaterialTheme.colorScheme.onSurface
internal val paper: Color @Composable get() = MaterialTheme.colorScheme.surface
internal val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant
internal val teal: Color @Composable get() = MaterialTheme.colorScheme.primary
internal val wash: Color @Composable get() = MaterialTheme.colorScheme.surfaceVariant
internal val line: Color @Composable get() = MaterialTheme.colorScheme.outlineVariant
internal val danger: Color @Composable get() = MaterialTheme.colorScheme.error
internal val amber: Color @Composable get() = MaterialTheme.colorScheme.tertiary
internal val compact: Boolean @Composable get() =
    LocalWindowInfo.current.containerSize.width / LocalDensity.current.density / LocalDensity.current.fontScale < 295f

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
internal fun ConceptTheme(night: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (night) dark else light, typography = type, content = content)
}

internal fun won(amount: Int) = NumberFormat.getIntegerInstance(Locale.KOREA).format(amount) + "원"
private val koreanDate = DateTimeFormatter.ofPattern("M월 d일", Locale.KOREA)
internal fun date(day: Long): String = LocalDate.ofEpochDay(day).let {
    if (it.year == 2026) it.format(koreanDate) else "${it.year}년 ${it.format(koreanDate)}"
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

@Composable
internal fun Mark(name: String, size: Int = 40) {
    Box(Modifier.joinMark().size(size.dp).background(wash, RoundedCornerShape((size * .34f).dp)),
        contentAlignment = Alignment.Center) { Symbol(name, (size * .56f).toInt()) }
}

@Composable
private fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .98f else 1f, tween(60), label = "Press")
    return graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
internal fun LineItem(
    title: String, subtitle: String? = null, value: String? = null, icon: String? = null,
    accent: Boolean = false, onClick: (() -> Unit)? = null,
) {
    val source = remember { MutableInteractionSource() }
    val target = if (onClick != null) Modifier.pressScale(source)
        .clip(RoundedCornerShape(10.dp))
        .clickable(interactionSource = source, indication = ripple(), role = Role.Button, onClick = onClick)
    else Modifier
    val stacked = compact || (value != null && title.length + value.length > 25)
    val color = if (accent) teal else ink
    Row(Modifier.fillMaxWidth().then(target).heightIn(min = 68.dp).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Mark(icon)
            Gap(13)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, modifier = Modifier.joinName(), style = type.titleMedium, color = ink)
            if (!subtitle.isNullOrEmpty()) Note(subtitle)
            if (value != null && stacked) Text(value, style = type.titleSmall, color = color)
        }
        if (value != null && !stacked) {
            Gap(8)
            Text(value, style = if (accent) type.titleSmall else type.titleMedium, color = color)
        }
        if (onClick != null) {
            Gap(4)
            Symbol("next", 17, if (accent) teal else muted)
        }
    }
}

@Composable
internal fun Primary(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    Button(onClick = onClick, enabled = enabled, interactionSource = source, shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).pressScale(source)) {
        Text(text, style = type.titleMedium)
    }
}

@Composable
internal fun Secondary(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    OutlinedButton(onClick = onClick, enabled = enabled, interactionSource = source,
        shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .pressScale(source)) { Text(text, style = type.titleMedium, color = if (enabled) ink else muted) }
}

@Composable
internal fun TextAction(text: String, danger: Boolean = false, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.heightIn(min = 48.dp)) {
        Text(text, color = if (danger) MaterialTheme.colorScheme.error else teal, style = type.titleSmall)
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

/** 자릿수는 오른쪽에서부터 고정한다. 값이 달라진 숫자만 짧게 굴린다. */
@Composable
internal fun HeroAmount(amount: Int, initial: Int = amount) {
    var displayed by remember { mutableIntStateOf(initial) }
    LaunchedEffect(amount) { displayed = amount }
    val label = won(displayed)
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
