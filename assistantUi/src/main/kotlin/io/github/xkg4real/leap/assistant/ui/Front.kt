package io.github.xkg4real.leap.assistant.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xkg4real.leap.assistant.Greeting
import io.github.xkg4real.leap.assistant.Welcome
import io.github.xkg4real.leap.assistant.greeting
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 첫 화면의 캐릭터와, 대화를 시작한 뒤 머리글에 들어간 캐릭터의 높이. */
private val TALL = 108.dp
private val SMALL = 30.dp
private val TALL_TOP = 6.dp
private val SMALL_TOP = 4.dp
/** 머리글에서 캐릭터가 차지하는 자리. 그 아래에 어디에서 처리하는지 적는다. */
internal val HEAD_ROOM = SMALL_TOP + SMALL + 1.dp
/** 인사, 묻는 말, 처음 할 말이 차례로 나오는 간격. */
internal const val LAG = .2f
/** 첫 화면에서 머리글의 글자가 내려가 있는 만큼. */
private val DROP = TALL_TOP + TALL + 4.dp - HEAD_ROOM
/** 첫 화면에서 머리글 아래로 캐릭터와 그 밑의 글자가 내려오는 만큼. */
internal val HANGING = DROP + 6.dp

/** 첫 화면에서는 위쪽 가운데에 크게 있고, 대화를 시작하면 머리글로 올라가 작아진다. */
@Stable
internal class Host(blank: Boolean, private val still: Boolean) {
    val pose = Pose(arriving = blank && !still)
    /** 머리글로 올라간 정도. */
    private val risen = Animatable(if (blank) 0f else 1f)
    /** 처음에는 캐릭터가 자리 잡은 뒤에 인사한다. */
    val greeted = Animatable(if (blank && !still) 0f else 1f)

    suspend fun move(up: Boolean) {
        val to = if (up) 1f else 0f
        if (still) risen.snapTo(to) else risen.animateTo(to, tween(if (up) 320 else 380, easing = leap))
    }

    fun character() = Modifier.graphicsLayer {
        transformOrigin = TransformOrigin(.5f, 0f)
        scaleX = lerp(1f, SMALL / TALL, risen.value)
        scaleY = scaleX
        translationY = lerp(TALL_TOP.toPx(), SMALL_TOP.toPx(), risen.value)
    }

    /** 인사의 [from]째 부분이 아래에서 떠오르며 나타난다. */
    fun coming(from: Float) = Modifier.graphicsLayer {
        val shown = ((greeted.value - from) / (1 - LAG * 2)).coerceIn(0f, 1f)
        alpha = shown
        translationY = 14.dp.toPx() * (1 - shown)
    }

    fun caption() = Modifier.graphicsLayer { translationY = DROP.toPx() * (1 - risen.value) }
}

/** 누르면 반갑게 뛴다. 하는 일이 없는 그림이라 화면 읽기에는 나오지 않는다. */
@Composable
internal fun HostCharacter(host: Host, mood: Mood, still: Boolean, modifier: Modifier = Modifier, touched: () -> Unit) {
    val latest by rememberUpdatedState(touched)
    Character(host.pose, mood, still, modifier.then(host.character()).size(TALL * CHARACTER_RATIO, TALL)
        .pointerInput(Unit) { detectTapGestures { latest() } }.testTag("character"))
}

/** 지금 시각의 인사. 다른 앱에 다녀오면 다시 맞춘다. */
@Composable
internal fun currentGreeting(today: Long, hour: () -> Int): Greeting {
    var now by remember { mutableIntStateOf(hour()) }
    LifecycleResumeEffect(Unit) {
        now = hour()
        onPauseOrDispose { }
    }
    return remember(today, now) { greeting(today, now) }
}

/**
 * 첫 화면의 인사. 창의 한가운데에 놓는다. 글자판이 올라오거나 글자가 커서 가운데가 가려지면 남은 자리의 가운데로 옮긴다.
 * [hanging]은 위쪽에서 캐릭터가 내려온 만큼이다.
 */
@Composable
internal fun Front(greeting: Greeting, host: Host, hanging: Boolean, note: String, problem: String?, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val window = LocalWindowInfo.current.containerSize.height
    LaunchedEffect(host) {
        if (host.greeted.value == 1f) return@LaunchedEffect
        delay(280)
        host.greeted.animateTo(1f, tween(560, easing = unfold))
    }
    Layout({
        Column(Modifier.testTag("greeting").semantics(mergeDescendants = true) { heading() }.padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(greeting.hello, host.coming(0f), style = MaterialTheme.typography.titleLarge.copy(lineBreak = LineBreak.Heading),
                fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
            Text(greeting.offer, host.coming(LAG), style = MaterialTheme.typography.headlineMedium.copy(lineBreak = LineBreak.Heading),
                textAlign = TextAlign.Center, color = colors.onSurface)
        }
        Column(host.coming(LAG * 2).padding(start = 20.dp, end = 20.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (problem != null) Text(problem, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, color = colors.error)
            Text(note, style = MaterialTheme.typography.labelSmall.copy(lineBreak = LineBreak.Heading), textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
        }
    }, modifier.fillMaxSize()) { (hello, notes), constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val below = notes.measure(loose)
        val words = hello.measure(loose)
        layout(constraints.maxWidth, constraints.maxHeight) {
            val top = if (hanging) HANGING.roundToPx() else 0
            val bottom = constraints.maxHeight - below.height
            val here = coordinates?.positionInWindow()?.y?.toInt() ?: 0
            val middle = window / 2 - here - words.height / 2
            val room = 12.dp.roundToPx()
            val at = if (middle >= top + room && middle + words.height + room <= bottom) middle
                else (top + bottom - words.height) / 2
            words.place((constraints.maxWidth - words.width) / 2, at.coerceAtLeast(0))
            below.place((constraints.maxWidth - below.width) / 2, bottom)
        }
    }
}

/** 첫 화면과 대화의 맨 위에 늘 남기는 안내. 외부 AI를 연결했으면 보낸 문장이 남는다는 것도 함께 말한다. */
internal fun privacy(outside: Boolean) = "대화는 저장하지 않아요. " + (if (outside) "외부 AI에 보낸 문장만 따로 90일까지 적어 둬요. " else "") +
    "계좌·카드번호는 적지 마세요."

/** 처음 할 말. 한 줄에 셋까지만 두고 나머지는 [more]에 모은다. */
@Composable
internal fun Openers(asks: List<String>, example: String?, places: Places, modifier: Modifier = Modifier,
    send: (String) -> Unit, fill: (String) -> Unit, more: () -> Unit) {
    Row(modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 4.dp).testTag("openers"),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (example != null) Pill(example, plain = true, label = "$example 입력란에 넣기") { fill(example) }
        asks.forEach { ask -> Pill(ask, plain = true, places = places) { send(ask) } }
        Pill("더 보기", plain = true, label = "할 수 있는 일 모두 보기", onClick = more)
    }
}

/** 첫 화면에서 덜어 낸 것을 한곳에 모은다. 말하는 방법과 물어볼 말, 대화를 다루는 방법이다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuideSheet(welcome: Welcome, recent: String?, outside: Boolean, connect: (() -> Unit)?, dismiss: () -> Unit,
    send: (String) -> Unit, fill: (String) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    fun leave(then: () -> Unit) { scope.launch { sheet.hide() }.invokeOnCompletion { dismiss(); then() } }
    @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 20.dp, bottom = 10.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.onSurface)
    @Composable fun Words(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = sheet, containerColor = colors.surface,
        modifier = Modifier.semantics { paneTitle = "할 수 있는 일" }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            if (welcome.examples.isNotEmpty()) {
                Heading("말로 기록하기")
                Chips { welcome.examples.forEach { example -> Pill(example, plain = true, label = "$example 입력란에 넣기") { leave { fill(example) } } } }
                Spacer(Modifier.height(8.dp))
                Words("읽은 내용을 먼저 보여 드리고, 확인한 것만 기록해요.")
            }
            Heading("물어보기")
            Chips { (listOfNotNull(recent) + welcome.asks.map { it.question }).forEach { ask -> Pill(ask) { leave { send(ask) } } } }
            Heading("대화와 개인정보")
            Words("대화는 저장하지 않아요. 앱을 닫으면 사라져요. 계좌번호나 카드번호는 입력하지 마세요." +
                if (outside) " 외부 AI는 보내기를 누를 때만 사용하고, 보낸 문장만 따로 90일까지 적어 둬요." else "")
            if (connect != null) {
                Spacer(Modifier.height(12.dp))
                Pill("실제 AI 연결", open = true) { leave(connect) }
            }
        }
    }
}

@Composable
private fun Chips(content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
