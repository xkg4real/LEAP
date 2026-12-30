package io.github.xkg4real.leap.concept

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import io.github.xkg4real.leap.assistant.ui.PressPlate
import io.github.xkg4real.leap.assistant.ui.pressScale
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.entry.koreanAmount

internal class Choice<T>(val value: T, val label: String, val icon: String? = null, val note: String? = null)

/** 고르면 바로 넘어가는 타일. 그림이 없는 선택지는 낮은 타일로 놓는다. [guess]는 답하기 전에 미리 골라 둘 것이다. */
@Composable
internal fun <T> ChoiceTiles(options: List<Choice<T>>, selected: T?, asking: Asking, columns: Int = 2, guess: T? = null, onPick: (T) -> Unit) {
    val chosen = if (asking.answered) selected else guess
    val across = if (compact) 1 else columns
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        options.chunked(across).forEachIndexed { row, group ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                group.forEachIndexed { column, option ->
                    Tile(option, chosen != null && option.value == chosen, small = columns > 2,
                        Modifier.weight(1f).fillMaxHeight().popIn(asking.lively, row * across + column), asking.enabled) {
                        onPick(option.value)
                        asking.done()
                    }
                }
                repeat(across - group.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun Tile(option: Choice<*>, chosen: Boolean, small: Boolean, modifier: Modifier, enabled: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(if (small) 22.dp else 26.dp)
    val source = remember { MutableInteractionSource() }
    val edge = if (chosen) Modifier.border(2.dp, blue, shape) else Modifier
    val surface = modifier.pressScale(source).stepSurface(shape).then(edge)
        .selectable(chosen, source, ripple(), enabled, Role.RadioButton, onClick)
    val label = if (small) MaterialTheme.typography.labelMedium else MaterialTheme.typography.titleMedium
    if (compact) Row(surface.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (option.icon != null) {
            Mark(option.icon, 44)
            Gap(14)
        }
        Column(Modifier.weight(1f)) {
            Text(option.label, color = ink, style = MaterialTheme.typography.titleMedium)
            if (option.note != null) Note(option.note)
        }
    } else Column(surface.heightIn(min = 64.dp).padding(horizontal = if (small) 6.dp else 12.dp, vertical = if (small) 14.dp else 18.dp),
        // 옆 타일의 이름이 두 줄이어도 그림은 나란히 선다.
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = if (option.icon != null) Arrangement.Top else Arrangement.Center) {
        if (option.icon != null) {
            Mark(option.icon, if (small) 46 else 60)
            Gap(if (small) 8 else 10)
        }
        Text(option.label, color = ink, textAlign = TextAlign.Center, style = label.phrased())
        if (option.note != null) Text(option.note, color = muted, textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall)
    }
}

/** 큰 숫자가 곧 입력란이다. 적은 글자는 그대로 두고 쉼표와 단위는 보여 줄 때만 붙인다. */
@Composable
internal fun AmountField(
    value: String, onChange: (String) -> Unit, label: String, unit: String, tag: String, asking: Asking,
    problem: String?, hint: String?, reading: String? = null, decimal: Boolean = false,
) {
    // 있던 금액을 고칠 때는 모두 골라 둔다. 새 숫자를 치면 바로 바뀐다.
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(if (asking.editing) 0 else value.length, value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    val measure = rememberTextMeasurer()
    val base = MaterialTheme.typography.headlineLarge
    val shown = remember(unit) { AmountText(unit) }
    val text = if (value.isEmpty()) "0$unit" else shown.filter(AnnotatedString(value)).text.text
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val room = constraints.maxWidth
        val density = LocalDensity.current
        val style = remember(text, room, density, base) {
            AMOUNT_SIZES.map { base.copy(fontSize = it.sp, lineHeight = (it * 1.14f).sp) }
                .let { sizes -> sizes.firstOrNull { measure.measure(text, it, maxLines = 1, softWrap = false).size.width + with(density) { 6.dp.toPx() } <= room } ?: sizes.last() }
        }
        Editor(
            field, { field = it.copy(text = it.text.typedAmount()); onChange(field.text) }, style, label, "0$unit", tag, asking, problem, shown,
            KeyboardOptions(keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number, imeAction = ImeAction.Done),
            Modifier.heightIn(min = 56.dp),
        )
    }
    Gap(6)
    Under(problem, reading, hint)
}

private val AMOUNT_SIZES = listOf(42, 36, 31, 26, 22, 18)

/** 붙여 넣은 쉼표와 띄어쓰기, 단위는 뺀다. 다른 글자는 그대로 두어 잘못 적었다고 알린다. */
private fun String.typedAmount() = filterNot { it == ',' || it.isWhitespace() }.removePrefix("₩").removeSuffix("원")

/** 이름을 적는 한 줄. 테두리 없이 밑줄과 커서만 둔다. */
@Composable
internal fun NameField(
    value: String, onChange: (String) -> Unit, label: String, tag: String, asking: Asking,
    placeholder: String, problem: String?, hint: String?,
) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    Editor(field, {
        onChange(it.text)
        field = it
    }, MaterialTheme.typography.headlineSmall, label, placeholder, tag, asking, problem, VisualTransformation.None,
        KeyboardOptions(imeAction = ImeAction.Done), Modifier.heightIn(min = 52.dp), underline = true)
    Gap(10)
    Under(problem, null, hint)
}

/** 질문 없이 다른 것과 함께 놓이는 밑줄 칸. 이름은 칸 위에 작게 적는다. */
@Composable
internal fun LineField(
    value: String, onChange: (String) -> Unit, label: String, placeholder: String, tag: String, modifier: Modifier = Modifier,
    problem: String? = null, shown: VisualTransformation = VisualTransformation.None, keyboard: KeyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
) {
    val focus = LocalFocusManager.current
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    Column(modifier) {
        Note(label, Modifier.clearAndSetSemantics {})
        Gap(8)
        Editor(field, {
            onChange(it.text)
            field = it
        }, MaterialTheme.typography.titleMedium, label, placeholder, tag, remember { Asking(true, true, true, false, FocusRequester()) { focus.clearFocus() } },
            problem, shown, keyboard, Modifier.heightIn(min = 40.dp), underline = true)
        if (problem != null) {
            Gap(8)
            Under(problem, null, null)
        }
    }
}

/** 적은 숫자에 쉼표와 "원"을 붙여 보여 준다. */
internal val WON: VisualTransformation = AmountText("원")

/** 비밀번호를 적는 한 줄. 가린 글자는 적은 사람만 단추를 눌러 볼 수 있다. */
@Composable
internal fun SecretField(value: String, onChange: (String) -> Unit, label: String, placeholder: String, tag: String, asking: Asking, problem: String?, hint: String?) {
    var open by remember { mutableStateOf(false) }
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    Editor(field, {
        if (it.text.length <= 100 && it.text.none(Char::isISOControl)) {
            onChange(it.text)
            field = it
        }
    }, MaterialTheme.typography.headlineSmall, label, placeholder, tag, asking, problem,
        if (open) VisualTransformation.None else PasswordVisualTransformation(),
        KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done), Modifier.heightIn(min = 52.dp), underline = true)
    Gap(10)
    Under(problem, null, hint)
    if (value.isNotEmpty()) TextAction(if (open) "비밀번호 가리기" else "비밀번호 보기", flush = true) { open = !open }
}

@Composable
private fun Editor(
    value: TextFieldValue, onChange: (TextFieldValue) -> Unit, style: TextStyle, label: String, placeholder: String, tag: String, asking: Asking,
    problem: String?, shown: VisualTransformation, keyboard: KeyboardOptions, modifier: Modifier, underline: Boolean = false,
) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    // 편집기가 스스로 저장하는 글자도 Activity의 저장 상태에 남기지 않는다.
    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
        BasicTextField(
            value, onChange, modifier.fillMaxWidth().focusRequester(asking.field).testTag(tag).semantics {
                contentDescription = label
                if (problem != null) error(problem)
            },
            enabled = asking.enabled, singleLine = true, textStyle = style.copy(color = ink), cursorBrush = SolidColor(blue),
            keyboardOptions = keyboard, keyboardActions = KeyboardActions(onDone = { asking.done() }),
            interactionSource = source, visualTransformation = shown,
        ) { editor ->
            Column(verticalArrangement = Arrangement.Center) {
                Box {
                    if (value.text.isEmpty()) Text(placeholder, Modifier.clearAndSetSemantics {}, color = MaterialTheme.colorScheme.outline, style = style, maxLines = 1)
                    editor()
                }
                if (underline) {
                    Gap(8)
                    Box(Modifier.fillMaxWidth().height(2.dp).background(
                        if (problem != null) danger else if (focused) blue else MaterialTheme.colorScheme.outline))
                }
            }
        }
    }
}

/** 답할 곳 아래의 한 줄. 넘어갈 수 없으면 그 이유를, 아니면 읽은 금액이나 도움말을 적는다. */
@Composable
internal fun Under(problem: String?, reading: String?, hint: String?) {
    val text = problem ?: reading ?: hint ?: return
    Hint(text, Modifier.semantics { if (problem != null) liveRegion = LiveRegionMode.Polite },
        color = if (problem != null) danger else if (reading != null) blue else muted)
}

/** 큰 글자에서도 낱말이 두 줄로 갈라지지 않는 도움말. */
@Composable
internal fun Hint(text: String, modifier: Modifier = Modifier, color: Color = muted) =
    Text(text, modifier, color = color, style = MaterialTheme.typography.labelMedium.phrased())

internal fun TextStyle.phrased(base: LineBreak = LineBreak.Paragraph) = copy(lineBreak = base.copy(wordBreak = LineBreak.WordBreak.Phrase))

/** 켜고 끄는 한 줄. 설명은 낱말 단위로 줄을 바꾼다. */
@Composable
internal fun SwitchLine(title: String, note: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, null, PressPlate(), role = Role.Switch, onValueChange = onChange).heightIn(min = 64.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, style = MaterialTheme.typography.titleMedium.phrased())
            Gap(2)
            Hint(note)
        }
        Gap(12)
        Switch(checked, onCheckedChange = null)
    }
}

/** 여럿을 고르는 목록의 한 줄. 고른 줄은 오른쪽에 파란 체크가 찬다. */
@Composable
internal fun PickLine(title: String, note: String, icon: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(checked, null, PressPlate(), enabled, Role.Checkbox, onChange).heightIn(min = 68.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Mark(icon, 42)
        Gap(12)
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, style = MaterialTheme.typography.titleMedium.phrased())
            Gap(2)
            Hint(note)
        }
        Gap(12)
        CheckMark(checked)
    }
}

/** 만 원이 넘는 금액은 0을 세지 않아도 되게 "300만 원"으로 한 번 더 적는다. */
internal fun reading(amount: Long?) = amount?.takeIf { it >= 10_000 }?.let(::koreanAmount)

internal class Chip(val label: String, val spoken: String, val press: () -> Unit)

/** 금액에 바로 더하는 단추. 지금 적힌 글자를 숫자로 읽지 못하면 0부터 더한다. */
internal fun plus(amounts: List<Long>, current: () -> String, change: (String) -> Unit) = amounts.map { amount ->
    Chip("+${short(amount)}", "${short(amount)} 원 더하기") { change(((current().toLongOrNull() ?: 0) + amount).toString()) }
}

private fun short(amount: Long): String {
    val (size, name) = when {
        amount % 100_000_000 == 0L -> 100_000_000L to "억"
        amount % 10_000 == 0L -> 10_000L to "만"
        else -> 1_000L to "천"
    }
    return Currency.KRW.format(amount / size).removeSuffix("원") + name
}

@Composable
internal fun Chips(chips: List<Chip>, asking: Asking) {
    FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        chips.forEachIndexed { index, chip ->
            val source = remember { MutableInteractionSource() }
            Box(Modifier.popIn(asking.lively, index + 1).pressScale(source).stepSurface(CIRCLE)
                .clickable(source, ripple(), asking.enabled, chip.spoken, Role.Button, chip.press)
                .semantics { contentDescription = chip.spoken }
                .heightIn(min = 48.dp).padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
                Text(chip.label, color = ink, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

private val CIRCLE = RoundedCornerShape(50)

private class AmountText(private val unit: String) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        if (raw.isEmpty()) return TransformedText(text, OffsetMapping.Identity)
        val digits = raw.takeWhile { it in '0'..'9' }.length
        fun commas(offset: Int) = (1..minOf(offset, digits - 1)).count { (digits - it) % 3 == 0 }
        val shown = buildString {
            raw.forEachIndexed { index, char ->
                if (index in 1..<digits && (digits - index) % 3 == 0) append(',')
                append(char)
            }
        }
        // 커서가 단위에 붙지 않게 조금 띄운다.
        val spaced = buildAnnotatedString {
            append(shown)
            // 자간은 글자 양쪽에 반씩 붙는다. 다음 글자에서 도로 좁혀 "개월"이 벌어지지 않게 한다.
            unit.forEachIndexed { index, char -> withStyle(SpanStyle(letterSpacing = if (index == 0) .14.em else (-.14).em)) { append(char) } }
        }
        val places = (0..raw.length).map { it + commas(it) }
        return TransformedText(spaced, object : OffsetMapping {
            override fun originalToTransformed(offset: Int) = places[offset]
            override fun transformedToOriginal(offset: Int) = places.indexOfLast { it <= offset }
        })
    }
}

/** 매월 며칠인지 고르는 1–31 칸. */
@Composable
internal fun DayGrid(selected: Int?, tag: String, asking: Asking, onPick: (Int) -> Unit) {
    Column(Modifier.toScreenEdge().selectableGroup().testTag(tag)) {
        for (week in (1..31).chunked(7)) Row(Modifier.fillMaxWidth()) {
            for (day in week) DayCell("$day", "${day}일", day == selected, false, Modifier.weight(1f), asking.enabled) {
                onPick(day)
                asking.done()
            }
            repeat(7 - week.size) { Spacer(Modifier.weight(1f)) }
        }
    }
    Gap(10)
    Hint("29~31일이 없는 달에는 그달 마지막 날로 봐요.")
}

/** 날짜가 되면 알려 줄지 묻는다. 받겠다고 할 때만 휴대폰의 알림 권한을 청한다. */
internal fun alarmQuestion(ask: String, note: String, c: Concept, remind: MutableState<Boolean>, requestPermission: () -> Unit) =
    Question("askAlarm", ask, "알림", null, skip = { remind.value = false }, action = "알림 받기", onAction = {
        remind.value = true
        if (c.state.reminders) requestPermission()
    }, listed = false) {
        Hint(if (c.state.reminders) note else "전체 알림이 꺼져 있어요. 받으려면 내 정보에서 결제 알림도 켜세요.")
    }
