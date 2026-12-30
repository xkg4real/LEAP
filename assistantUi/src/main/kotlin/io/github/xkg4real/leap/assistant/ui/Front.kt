package io.github.xkg4real.leap.assistant.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ScrollState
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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.xkg4real.leap.assistant.Greeting
import io.github.xkg4real.leap.assistant.Welcome
import io.github.xkg4real.leap.assistant.greeting
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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

/** 인사와 그 위아래 사이에 비워 두는 만큼. */
private val APART = 12.dp
/** 아래의 안내까지 이보다 가까워지면 창의 한가운데에서 비켜난다. */
private val NEAR = 64.dp

/**
 * 첫 화면에서는 위쪽 가운데에 크게 있고, 대화를 시작하면 머리글로 올라가 작아진다.
 * [arriving]은 이 대화에서 처음 만나는 것이다. 다른 화면에 다녀오거나 휴대폰을 돌렸을 때는 이미 와 있다.
 */
@Stable
internal class Host(blank: Boolean, arriving: Boolean, private val still: Boolean) {
    val pose = Pose(arriving)
    /** 큰 캐릭터 아래에 인사가 들어가는지. 첫 화면의 높이를 재기 전에는 모른다. */
    var fits by mutableStateOf<Boolean?>(null)
    /** 처음 자리를 잡았는지. 그 전에는 움직이지 않고 있어야 할 곳에 바로 있다. */
    private var settled by mutableStateOf(!blank)
    /** 머리글로 올라간 정도. */
    private val risen = Animatable(if (blank) 0f else 1f)
    /** 처음에는 캐릭터가 자리 잡은 뒤에 인사한다. */
    val greeted = Animatable(if (arriving) 0f else 1f)

    /** 지금 머리글로 올라간 정도. */
    val up get() = if (settled) risen.value else if (fits == false) 1f else 0f

    suspend fun move(up: Boolean) {
        val to = if (up) 1f else 0f
        if (still || !settled) risen.snapTo(to) else risen.animateTo(to, tween(if (up) 320 else 380, easing = leap))
        settled = true
    }

    fun character() = Modifier.graphicsLayer {
        transformOrigin = TransformOrigin(.5f, 0f)
        scaleX = lerp(1f, SMALL / TALL, up)
        scaleY = scaleX
        translationY = lerp(TALL_TOP.toPx(), SMALL_TOP.toPx(), up)
    }

    /** 인사의 [from]째 부분이 아래에서 떠오르며 나타난다. */
    fun coming(from: Float) = Modifier.graphicsLayer {
        val shown = ((greeted.value - from) / (1 - LAG * 2)).coerceIn(0f, 1f)
        alpha = shown
        translationY = 14.dp.toPx() * (1 - shown)
    }

    fun caption() = Modifier.graphicsLayer { translationY = DROP.toPx() * (1 - up) }
}

/**
 * 글자의 자리는 그대로 두고 누르는 곳만 48dp로 넓힌다. 첫 화면에서는 위에 캐릭터가 있어 아래로,
 * 머리글에서는 아래에 대화가 있어 작아진 캐릭터까지 위로 넓힌다.
 */
internal fun Modifier.roomy(hanging: Boolean, press: Modifier): Modifier {
    val above = if (hanging) 4.dp else 28.dp
    val below = if (hanging) 28.dp else 4.dp
    return layout { measurable, limits ->
        val whole = measurable.measure(limits.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val hidden = above.roundToPx() + below.roundToPx()
        layout(whole.width, whole.height - hidden) { whole.place(0, -above.roundToPx()) }
    }.then(press).padding(top = above, bottom = below)
}

/** 양옆의 단추가 달라져도 [title]은 늘 창의 가운데에 있다. */
@Composable
internal fun Header(modifier: Modifier, back: @Composable () -> Unit, title: @Composable () -> Unit, clear: (@Composable () -> Unit)?) =
    Layout({
        Box { back() }
        Box(contentAlignment = Alignment.Center) { title() }
        if (clear != null) Box { clear() }
    }, modifier) { parts, limits ->
        val loose = limits.copy(minWidth = 0, minHeight = 0)
        val left = parts[0].measure(loose)
        val right = parts.getOrNull(2)?.measure(loose)
        val side = maxOf(left.width, right?.width ?: 0)
        val middle = parts[1].measure(loose.copy(maxWidth = (limits.maxWidth - side * 2).coerceAtLeast(0)))
        val height = maxOf(limits.minHeight, left.height, middle.height, right?.height ?: 0)
        layout(limits.maxWidth, height) {
            left.place(0, (height - left.height) / 2)
            middle.place((limits.maxWidth - middle.width) / 2, (height - middle.height) / 2)
            right?.place(limits.maxWidth - right.width, (height - right.height) / 2)
        }
    }

/** 누르면 반갑게 뛴다. 하는 일이 없는 그림이라 화면 읽기에는 나오지 않는다. */
@Composable
internal fun HostCharacter(host: Host, mood: Mood, still: Boolean, modifier: Modifier = Modifier, touched: () -> Unit) {
    val latest by rememberUpdatedState(touched)
    Character(host.pose, mood, still, modifier.then(host.character()).size(TALL * CHARACTER_RATIO, TALL)
        .pointerInput(Unit) { detectTapGestures { latest() } }.testTag("character"))
}

/** 지금 시각의 인사. 다른 앱에 다녀오면 다시 맞추고, 보고 있는 동안에는 날이 바뀌어도 그대로 둔다. */
@Composable
internal fun currentGreeting(today: Long, hour: () -> Int): Greeting {
    val day by rememberUpdatedState(today)
    val clock by rememberUpdatedState(hour)
    var now by remember { mutableStateOf(greeting(today, hour())) }
    LifecycleResumeEffect(Unit) {
        now = greeting(day, clock())
        onPauseOrDispose { }
    }
    return now
}

/**
 * 첫 화면의 인사. 창의 한가운데에 놓고, 글자판이 올라오면 그 위로 밀려 올라간다.
 * 큰 캐릭터 아래에 들어가지 않으면 캐릭터가 머리글로 올라가고, 그래도 모자라면 시간대의 인사부터 뺀다.
 */
@Composable
internal fun Front(greeting: Greeting, host: Host, note: String, problem: String?) {
    val colors = MaterialTheme.colorScheme
    val window = LocalWindowInfo.current.containerSize.height
    LaunchedEffect(host) {
        if (host.greeted.value == 1f) return@LaunchedEffect
        delay(280)
        host.greeted.animateTo(1f, tween(560, easing = unfold))
    }
    Layout({
        Words(greeting, host)
        Column(host.coming(LAG * 2).testTag("privacy-note").padding(start = 20.dp, end = 20.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            if (problem != null) Text(problem, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, color = colors.error)
            Text(note, style = MaterialTheme.typography.labelSmall.copy(lineBreak = LineBreak.Heading), textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
        }
    }, Modifier.fillMaxSize()) { (words, notes), limits ->
        val apart = APART.roundToPx()
        val below = notes.measure(limits.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity))
        val bottom = limits.maxHeight - below.height
        host.fits = HANGING.roundToPx() + words.maxIntrinsicHeight(limits.maxWidth) + apart * 2 <= bottom
        // 높이가 0이면 묻는 말 한 줄도 들어갈 자리가 없다.
        val hello = words.measure(limits.copy(minWidth = 0, minHeight = 0, maxHeight = (bottom - apart * 2).coerceAtLeast(0)))
        layout(limits.maxWidth, limits.maxHeight) {
            val here = coordinates?.positionInWindow()?.y?.toInt() ?: 0
            val top = lerp(HANGING.toPx(), 0f, host.up) + apart
            val low = bottom - apart - hello.height.toFloat()
            val middle = window / 2f - here - hello.height / 2f
            // 아래가 좁아질수록 창의 한가운데에서 남은 자리의 한가운데로 옮겨 간다.
            val pushed = ((NEAR.toPx() - (low - middle)) / NEAR.toPx()).coerceIn(0f, 1f)
            val at = lerp(middle, (top + low) / 2, pushed).coerceAtMost(low).coerceAtLeast(minOf(top, low))
            if (hello.height > 0) hello.place((limits.maxWidth - hello.width) / 2, at.roundToInt())
            if (bottom >= 0) below.place((limits.maxWidth - below.width) / 2, bottom)
        }
    }
}

/** 인사와 묻는 말. 자리가 모자라면 묻는 말만 남기고, 그마저 들어가지 않으면 비운다. */
@Composable
private fun Words(greeting: Greeting, host: Host) {
    val colors = MaterialTheme.colorScheme
    Layout({
        Text(greeting.hello, host.coming(0f), style = MaterialTheme.typography.titleLarge.copy(lineBreak = LineBreak.Heading),
            fontWeight = FontWeight.Medium, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
        Text(greeting.offer, host.coming(LAG), style = MaterialTheme.typography.headlineMedium.copy(lineBreak = LineBreak.Heading),
            textAlign = TextAlign.Center, color = colors.onSurface)
    }, Modifier.testTag("greeting").semantics(mergeDescendants = true) { heading() }.padding(horizontal = 24.dp)) { (hello, offer), limits ->
        val loose = limits.copy(minWidth = 0, minHeight = 0, maxHeight = Constraints.Infinity)
        val gap = 6.dp.roundToPx()
        val asking = offer.measure(loose).takeIf { it.height <= limits.maxHeight }
        val meeting = hello.measure(loose).takeIf { asking != null && it.height + gap + asking.height <= limits.maxHeight }
        val above = if (meeting == null) 0 else meeting.height + gap
        val wide = maxOf(asking?.width ?: 0, meeting?.width ?: 0)
        layout(wide, above + (asking?.height ?: 0)) {
            meeting?.place((wide - meeting.width) / 2, 0)
            asking?.place((wide - asking.width) / 2, above)
        }
    }
}

/** 첫 화면과 대화의 맨 위에 늘 남기는 안내. 외부 AI를 연결했으면 보낸 문장이 남는다는 것도 함께 말한다. [company]는 비서의 회사다. */
internal fun privacy(outside: Boolean, company: String?) = "대화는 저장하지 않아요. " + (if (company != null) "물은 말과 비서가 찾은 기록은 ${company}에 보내고, 보낸 내역은 이 휴대폰에 90일까지 적어 둬요. "
    else if (outside) "외부 AI에 보낸 문장만 이 휴대폰에 90일까지 적어 둬요. " else "") +
    "계좌·카드번호는 적지 마세요."

/**
 * 비서에게 맡길 말의 예. 누르면 고쳐 쓰게 입력란에 넣는다. 바로 보내는 추천 질문은 기기가 답하기 때문이다.
 * "계획 세워 줘"처럼 기기가 목표로 받아 적는 말은 비서에게 가지 않으므로 넣지 않는다.
 */
internal fun helps(today: Long, spending: Boolean) = listOfNotNull("이번 달 여유 있게 쓰려면 뭘 줄이면 좋을까?".takeIf { spending },
    "${LocalDate.ofEpochDay(today).plusMonths(5).monthValue}월까지 200만 원을 모으려면 뭘 바꾸면 좋을까?")

/** 처음 할 말. [helps]는 비서에게 맡길 말의 예다. [guided]는 처음 안내가 가리키는 [example]에 두를 테두리다. 묻는 말은 셋까지만 두고 나머지는 [more]에 모은다. [free]가 아니면 쓰던 글이 있어 바로 물을 수 없다. 옆으로 밀지 않아도 [more]는 늘 보인다. */
@Composable
internal fun Openers(asks: List<String>, example: String?, helps: List<String>, guided: Modifier?, places: Places, modifier: Modifier = Modifier, free: Boolean = true,
    send: (String) -> Unit, fill: (String) -> Unit, more: () -> Unit) {
    val scroll = rememberScrollState()
    Row(modifier.fillMaxWidth().padding(end = 14.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f).fading(scroll).horizontalScroll(scroll).padding(start = 14.dp, end = 8.dp).testTag("openers"),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (example != null) Pill(example, guided ?: Modifier, plain = true, label = "$example 입력란에 넣기", lead = "기록 예") { fill(example) }
            helps.forEach { help -> Pill(help, plain = true, label = "$help 입력란에 넣기", lead = "비서", enabled = free) { fill(help) } }
            asks.forEach { ask -> Pill(ask, plain = true, enabled = free, places = places) { send(ask) } }
        }
        Pill("더 보기", label = "할 수 있는 일 모두 보기", onClick = more)
    }
}

/** 옆에 더 있으면 끝을 흐리게 해 밀 수 있음을 보인다. */
private fun Modifier.fading(scroll: ScrollState) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val edge = 20.dp.toPx()
    val left = (scroll.value / edge).coerceIn(0f, 1f)
    val right = ((scroll.maxValue - scroll.value) / edge).coerceIn(0f, 1f)
    if (left > 0f) drawRect(Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 1 - left), Color.Black), 0f, edge),
        size = Size(edge, size.height), blendMode = BlendMode.DstIn)
    if (right > 0f) drawRect(Brush.horizontalGradient(listOf(Color.Black, Color.Black.copy(alpha = 1 - right)), size.width - edge, size.width),
        Offset(size.width - edge, 0f), Size(edge, size.height), blendMode = BlendMode.DstIn)
}

/** 안내 창을 연 곳. 처리하는 곳을 적은 글자로 열었으면 대화와 개인정보부터 보여 준다. */
internal enum class Guided { TALK, PRIVACY }

/**
 * 첫 화면에서 덜어 낸 것을 한곳에 모은다. 말하는 방법과 물어볼 말, 대화를 다루는 방법이다.
 * [hold]가 있으면 지금은 고를 수 없는 까닭이다. 쓰던 글을 덮어쓰거나 고른 말이 사라지지 않게 한다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuideSheet(from: Guided, hold: String?, welcome: Welcome, recent: String?, helps: List<String>, outside: Boolean, company: String?, relayed: Boolean, connect: (() -> Unit)?, connectLabel: String, dismiss: () -> Unit,
    send: (String) -> Unit, fill: (String) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    fun leave(then: () -> Unit) { scope.launch { sheet.hide() }.invokeOnCompletion { dismiss(); then() } }
    @Composable fun Heading(text: String) = Text(text, Modifier.padding(top = 20.dp, bottom = 10.dp).semantics { heading() },
        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = colors.onSurface)
    @Composable fun Words(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    @Composable fun Privacy() {
        Heading("대화와 개인정보")
        Words("대화는 저장하지 않아요. 앱을 닫으면 사라져요. 계좌번호나 카드번호는 입력하지 마세요.")
        if (company != null) {
            Spacer(Modifier.height(8.dp))
            Words("비서에게 물으면 질문, 앞에서 비서와 나눈 말, 비서가 찾은 기록을 ${company}에 보내요. 물은 말과 보낸 기록의 종류는 이 휴대폰에 90일까지 적어 두고, ${if (relayed) "LEAP 서버는 질문과 기록, 답을 저장하지 않아요" else "받은 회사는 그 회사의 정책대로 보관해요"}. " +
                "적어 둔 내역은 내 정보의 ‘개인정보 보호’에서 보고 지울 수 있어요. 비서를 끄려면 내 정보의 ‘${if (relayed) "비서" else "실제 AI 연결"}’에서 동의를 거두면 돼요.")
        } else if (outside) {
            Spacer(Modifier.height(8.dp))
            Words("외부 AI는 보내기를 누를 때만 사용해요. 보낸 문장은 이 휴대폰에 90일까지 적어 두고, 받은 회사는 그 회사의 정책대로 보관해요. " +
                "적어 둔 문장은 ‘내 정보 → 개인정보 보호’에서 보고 지울 수 있어요.")
        }
        if (connect != null) {
            Spacer(Modifier.height(12.dp))
            Pill(connectLabel, open = true) { leave(connect) }
        }
    }
    ModalBottomSheet(onDismissRequest = dismiss, sheetState = sheet, containerColor = colors.surface,
        modifier = Modifier.semantics { paneTitle = if (from == Guided.PRIVACY) "대화와 개인정보" else "할 수 있는 일" }) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp)) {
            if (from == Guided.PRIVACY) Privacy()
            if (hold != null) Text(hold, Modifier.padding(top = 20.dp), style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            if (helps.isNotEmpty()) {
                Heading("비서에게 맡기기")
                Chips { helps.forEach { help -> Pill(help, plain = true, label = "$help 입력란에 넣기", enabled = hold == null) { leave { fill(help) } } } }
                Spacer(Modifier.height(8.dp))
                Words("계산해서 답하고 계획도 세워요. 바꿀 것이 있으면 카드로 먼저 보여 드려요.")
            }
            if (welcome.examples.isNotEmpty()) {
                Heading("말로 기록하기")
                Chips {
                    welcome.examples.forEach { example ->
                        Pill(example, plain = true, label = "$example 입력란에 넣기", enabled = hold == null) { leave { fill(example) } }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Words("읽은 내용을 먼저 보여 드리고, 확인한 것만 기록해요.")
            }
            Heading("물어보기")
            Chips { (listOfNotNull(recent) + welcome.asks.map { it.question }).forEach { ask -> Pill(ask, enabled = hold == null) { leave { send(ask) } } } }
            if (from != Guided.PRIVACY) Privacy()
        }
    }
}

@Composable
private fun Chips(content: @Composable FlowRowScope.() -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
