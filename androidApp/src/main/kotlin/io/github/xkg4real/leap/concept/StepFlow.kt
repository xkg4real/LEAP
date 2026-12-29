package io.github.xkg4real.leap.concept

import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.ripple
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.ui.Pressed
import io.github.xkg4real.leap.assistant.ui.pressScale
import io.github.xkg4real.leap.assistant.ui.still
import io.github.xkg4real.leap.entry.STEP_CHANGE
import io.github.xkg4real.leap.entry.STEP_CLEAR
import io.github.xkg4real.leap.entry.STEP_NEEDED
import io.github.xkg4real.leap.entry.STEP_NOTHING
import io.github.xkg4real.leap.entry.STEP_SAVE_NOW
import io.github.xkg4real.leap.entry.STEP_SKIP
import io.github.xkg4real.leap.entry.reviewTitle
import io.github.xkg4real.leap.entry.stepProgress
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 확인 화면의 저장 단추. */
internal class Saving(val label: String, val ready: () -> Boolean, val save: () -> Unit)

/**
 * 한 번에 하나만 묻는 화면. 답한 것은 아래에 줄로 남기고, 마지막에 한 장으로 보여 준다.
 * [questions]는 부를 때마다 지금 초안으로 만든다. 답에 따라 다음 질문이 달라지기 때문이다.
 */
@Composable
internal fun StepFlow(
    c: Concept, steps: Steps, questions: () -> List<Question>, saving: Saving, review: String,
    icon: String, title: String, subtitle: String? = null,
    /** 질문 위에 남기는 한 줄. 무엇에 대한 질문인지 알려 준다. */
    about: String? = null,
    /** 확인 화면에서 제목 아래에 둘 것. */
    top: @Composable () -> Unit = {},
    /** 확인 화면에서 적은 것 아래에 둘 것. */
    more: @Composable () -> Unit = {},
) {
    val list = questions()
    steps.begin(list)
    val question = steps.current(list)
    val here = question?.key.orEmpty()
    val still = LocalContext.current.still
    val lively = remember(here) { !still && steps.seen != here }
    val tap = remember { LastTap() }
    SideEffect { steps.seen = here }
    BackHandler(enabled = c.showing && steps.canGoBack(list)) { steps.back(questions()) }

    if (steps.counting) {
        Gap(4)
        val asked = list.filter { it.asked }
        Progress(if (question == null) asked.size else asked.indexOf(question), asked.size, still)
    }
    key(here) {
        Column(Modifier.fillMaxWidth().ignoreSecondTap(tap, here)) {
            if (question == null) Review(c, steps, list, questions, saving, review, icon, title, subtitle, lively, tap, top, more)
            else Ask(c, steps, question, list, questions, saving, about, lively, tap)
        }
    }
}

/** 마지막으로 누른 때와 자리, 그때의 질문이나 화면. */
internal class LastTap(var time: Long = 0, var at: Offset = Offset.Zero, var question: String? = null)

/**
 * 급하게 두 번 누른 것을 한 번으로 센다. 첫 번째에 [question]이 바뀌면, 두 번째는 같은 자리에 막 놓인 답이나 저장 단추를 누르게 된다.
 * 다른 자리를 누르면 막지 않는다. 움직임이 끝나기 전에도 다음 답을 고를 수 있어야 한다.
 */
@Composable
internal fun Modifier.ignoreSecondTap(last: LastTap, question: String): Modifier {
    val place = remember { arrayOfNulls<LayoutCoordinates>(1) }
    return onPlaced { place[0] = it }.pointerInput(question) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val at = place[0]?.takeIf { it.isAttached }?.localToRoot(down.position) ?: down.position
            val again = last.question != question && down.uptimeMillis - last.time < viewConfiguration.doubleTapTimeoutMillis &&
                (at - last.at).getDistance() < 48.dp.toPx()
            if (again) down.consume()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                // 멈추지 않고 이어서 누르는 동안은 모두 같은 한 번이다.
                last.time = event.changes.first().uptimeMillis
                if (again) event.changes.forEach { it.consume() }
                else {
                    last.at = at
                    last.question = question
                }
            } while (event.changes.any { it.pressed })
        }
    }
}

@Composable
private fun Ask(
    c: Concept, steps: Steps, question: Question, list: List<Question>, questions: () -> List<Question>, saving: Saving,
    about: String?, lively: Boolean, tap: LastTap,
) {
    val heading = remember { FocusRequester() }
    val asking = Asking(!c.vm.saving, steps.passed(question), false, lively, remember { FocusRequester() }) {
        if (question.ready() && !c.vm.saving) steps.pass(question, questions())
    }
    Gap(24)
    if (about != null) {
        Hint(about)
        Gap(4)
    }
    Heading(question.ask, MaterialTheme.typography.headlineMedium, heading, Modifier.popIn(lively))
    LandOn(heading, asking.field.takeIf { question.typing })
    Gap(22)
    Column(Modifier.fillMaxWidth().popIn(lively)) { question.content(asking) }
    Gap(28)
    // 마지막에 답한 것이 질문 바로 아래에 온다.
    for (past in list.asReversed()) {
        if (past.key == question.key || !steps.passed(past) || past.answer == null) continue
        key(past.key) {
            Column(Modifier.fillMaxWidth().popIn(lively, from = -40)) {
                val shape = RoundedCornerShape(18.dp)
                val source = remember { MutableInteractionSource() }
                AnswerLine(past, Modifier.pressScale(source, Pressed.CARD).stepSurface(shape).clickable(source, ripple(), onClickLabel = "고치기", role = Role.Button) { steps.goTo(past) }
                    .padding(horizontal = 18.dp)) {
                    if (past.icon != null) {
                        Gap(10)
                        Mark(past.icon, 32)
                    }
                }
                Gap(8)
            }
        }
    }
    Gap(16)

    val action = question.action
    val skip = question.skip
    // 남은 질문이 모두 건너뛸 수 있는 것이면 여기서 바로 저장해도 된다.
    val shortcut = steps.shortcut(question, list, saving.ready())
    if (action == null && skip == null) return
    FixedAction {
        val go = { if (!c.vm.saving && question.ready()) { question.onAction(); asking.done() } }
        val pass = { if (!c.vm.saving) { skip?.invoke(); steps.pass(question, questions()) } }
        Box(Modifier.ignoreSecondTap(tap, question.key)) {
            Buttons(
                first = action, firstReady = !c.vm.saving && question.ready(), onFirst = go,
                second = if (skip != null) STEP_SKIP else if (shortcut) STEP_SAVE_NOW else null,
                secondReady = !c.vm.saving, onSecond = if (skip != null) pass else saving.save,
            )
        }
    }
}

@Composable
private fun Review(
    c: Concept, steps: Steps, list: List<Question>, questions: () -> List<Question>, saving: Saving, review: String,
    icon: String, title: String, subtitle: String?, lively: Boolean, tap: LastTap, top: @Composable () -> Unit, more: @Composable () -> Unit,
) {
    val heading = remember { FocusRequester() }
    Gap(24)
    Heading(review, MaterialTheme.typography.headlineMedium, heading, Modifier.popIn(lively))
    LandOn(heading, null)
    top()
    Gap(20)
    Column(Modifier.fillMaxWidth().popIn(lively).stepSurface(RoundedCornerShape(24.dp)).padding(vertical = 6.dp)) {
        val side = Modifier.padding(horizontal = if (compact) 16.dp else 20.dp)
        Row(side.fillMaxWidth().heightIn(min = 68.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Mark(icon, 42)
            Gap(12)
            Column(Modifier.weight(1f)) {
                Section(title)
                if (subtitle != null) Hint(subtitle)
            }
        }
        for (question in list) {
            if (!question.listed) continue
            Box(side) { Rule() }
            if (question.row != null) Box(side) { question.row() }
            else AnswerLine(question, Modifier.clickable(enabled = !c.vm.saving, onClickLabel = "고치기", role = Role.Button) {
                steps.open = OpenAnswer(question.key, question.holds)
            }.then(side)) {
                Gap(4)
                Symbol("next", 17, muted)
            }
        }
    }
    more()
    Gap(24)

    // 하나를 고쳐서 다른 답이 비게 되면 그것만 이어서 묻는다.
    val missing = list.firstOrNull { it.missing }
    var known by remember { mutableStateOf(missing?.key) }
    val open = steps.open
    LaunchedEffect(missing?.key, open == null) {
        if (steps.open != null) return@LaunchedEffect
        if (missing != null && missing.key != known) steps.open = OpenAnswer(missing.key, missing.holds)
        known = missing?.key
    }
    // 다른 화면이 위에 열리면 창은 바로 닫고, 돌아와 화면이 자리를 잡은 뒤에 고치던 것을 다시 연다.
    val arrived = LocalMotion.current?.visibility?.transition?.run { currentState == targetState } ?: true
    if (open != null && c.showing && arrived) {
        val question = list.find { it.key == open.key }
        if (question == null) SideEffect { steps.open = null } else key(open) { OneAnswer(c, steps, open, question, questions) }
    }
    FixedAction {
        Box(Modifier.ignoreSecondTap(tap, "")) {
            Primary(saving.label, enabled = !c.vm.saving && saving.ready()) { if (!c.vm.saving) saving.save() }
        }
    }
}

/** 고칠 것 하나만 아래에서 올라온다. 닫으면 고치기 전으로 돌아간다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun OneAnswer(c: Concept, steps: Steps, open: OpenAnswer, question: Question, questions: () -> List<Question>) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val heading = remember { FocusRequester() }
    // 줄을 급하게 두 번 누르면 두 번째는 올라오는 창에 닿는다. 그것으로 창이 닫히거나 답이 바뀌지 않게 한다.
    val doubleTap = LocalViewConfiguration.current.doubleTapTimeoutMillis
    val settled by produceState(false) {
        delay(doubleTap)
        value = true
    }
    fun close() {
        open.settle()
        scope.launch { sheet.hide() }.invokeOnCompletion { if (steps.open == open) steps.open = null }
    }
    val asking = Asking(!c.vm.saving, answered = question.answer != null, editing = true, lively = false, remember { FocusRequester() }) {
        if (questions().find { it.key == question.key }?.ready?.invoke() != false) {
            steps.answered(question.key)
            close()
        }
    }
    ModalBottomSheet(
        onDismissRequest = { open.cancel(); if (steps.open == open) steps.open = null },
        sheetState = sheet, containerColor = paper, modifier = Modifier.semantics { paneTitle = question.ask },
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = true, shouldDismissOnClickOutside = settled),
    ) {
        val touch = if (settled) Modifier else Modifier.pointerInput(Unit) {
            awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
        }
        Column(Modifier.fillMaxWidth().then(touch).imePadding().padding(start = 24.dp, end = 24.dp, bottom = 20.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                Heading(question.ask, MaterialTheme.typography.headlineSmall, heading)
                LandOn(heading, asking.field.takeIf { question.typing })
                Gap(20)
                question.content(asking)
                Gap(20)
            }
            if (question.action != null) Buttons(
                first = STEP_CHANGE, firstReady = question.ready(), onFirst = { asking.done() },
                second = if (question.skip != null && question.answer != null) STEP_CLEAR else null, secondReady = true,
                onSecond = { question.skip?.invoke(); close() },
            )
        }
    }
}

@Composable
internal fun Heading(text: String, style: TextStyle, focus: FocusRequester, modifier: Modifier = Modifier) {
    val view = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { view.bringIntoView() }
    Text(text, modifier.fillMaxWidth().bringIntoViewRequester(view).focusRequester(focus).focusable().semantics { heading() },
        color = ink, style = style.phrased(LineBreak.Heading))
}

/** 질문이 바뀌면 적을 칸으로 간다. 화면 읽기를 쓰거나 고르는 질문이면 질문으로 가서 읽는다. */
@Composable
internal fun LandOn(heading: FocusRequester, field: FocusRequester?) {
    val context = LocalContext.current
    val window = LocalWindowInfo.current
    LaunchedEffect(Unit) {
        // 창이 앞에 나오기 전에 커서를 두면 자판이 올라오지 않는다.
        snapshotFlow { window.isWindowFocused }.first { it }
        val reader = context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
        (field.takeUnless { reader } ?: heading).requestFocus()
    }
}

/** 이름은 왼쪽, 답은 오른쪽. 묻는 동안의 줄과 확인 화면이 같은 모양을 쓴다. [end]에는 그림이나 화살표를 둔다. */
@Composable
private fun AnswerLine(question: Question, modifier: Modifier, end: @Composable () -> Unit) {
    val answer = question.answer ?: if (question.skip != null) STEP_NOTHING else STEP_NEEDED
    val tone = if (question.answer != null) ink else if (question.skip != null) muted else danger
    val style = MaterialTheme.typography.titleMedium.phrased()
    Row(modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        if (compact) Column(Modifier.weight(1f)) {
            Note(question.name)
            Text(answer, color = tone, style = style)
        } else {
            Note(question.name)
            Gap(16)
            Text(answer, Modifier.weight(1f), color = tone, textAlign = TextAlign.End, style = style)
        }
        end()
    }
}

@Composable
private fun Buttons(first: String?, firstReady: Boolean, onFirst: () -> Unit, second: String?, secondReady: Boolean, onSecond: () -> Unit) {
    if (first == null || second == null) {
        if (first != null) Primary(first, firstReady, onFirst) else if (second != null) Secondary(second, secondReady, onSecond)
    } else if (compact) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Primary(first, firstReady, onFirst)
        Secondary(second, secondReady, onSecond)
    } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f)) { Secondary(second, secondReady, onSecond) }
        Box(Modifier.weight(1.5f)) { Primary(first, firstReady, onFirst) }
    }
}

@Composable
internal fun Progress(at: Int, count: Int, still: Boolean) {
    // 확인 화면까지 한 칸으로 센다.
    val part by animateFloatAsState((at + 1f) / (count + 1), if (still) tween(0) else tween(260, easing = LinearOutSlowInEasing), label = "Step")
    val fill = blue
    Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(line)
        .semantics { contentDescription = stepProgress(at, count) }) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            transformOrigin = TransformOrigin(0f, .5f)
            scaleX = part
        }.background(fill))
    }
}

/** 누를 수 있는 면. 유리 화면에서는 카드와 같은 유리이고, 다른 화면에서는 바탕과 구별되는 옅은 면이다. */
@Composable
internal fun Modifier.stepSurface(shape: RoundedCornerShape): Modifier =
    if (LocalGlass.current) glassSurface(shape) else clip(shape).background(wash)

/** 조금 위에서 작게 나타나 제자리에 앉는다. [lively]가 아니면 처음부터 제자리에 있다. */
@Composable
internal fun Modifier.popIn(lively: Boolean, order: Int = 0, from: Int = -18): Modifier {
    val shown = remember { Animatable(if (lively) 0f else 1f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(260, order * 30, LinearOutSlowInEasing)) }
    return graphicsLayer {
        alpha = shown.value
        translationY = (1 - shown.value) * from.dp.toPx()
        scaleX = .96f + .04f * shown.value
        scaleY = scaleX
        // 따로 그려 흐리게 하면 카드의 그림자가 네모나게 잘린다.
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

internal fun reviewTitle(new: Boolean, steps: Steps) = reviewTitle(new, steps.handed)
