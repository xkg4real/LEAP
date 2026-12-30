package io.github.xkg4real.leap.assistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Recorded
import io.github.xkg4real.leap.assistant.SampleCharge
import io.github.xkg4real.leap.assistant.UNDO_TOO_LATE
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.CancelWay
import io.github.xkg4real.leap.cancel.cancelWay
import io.github.xkg4real.leap.cancel.lacksSite
import io.github.xkg4real.leap.cancel.promise
import io.github.xkg4real.leap.cancel.question
import io.github.xkg4real.leap.cancel.record
import io.github.xkg4real.leap.cancel.renewed
import io.github.xkg4real.leap.cancel.siteIn
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.subscriptionServices

/** 해지 카드가 앱에 부탁하는 일. */
class CancelHost(
    /** 해지 화면이나 메일 앱을 연다. 열지 못하면 false다. */
    val open: (CancelWay) -> Boolean,
    /** 다음 결제일을 묻는 해지 기록 화면을 연다. LEAP이 화면에서 읽은 끝나는 날([until])은 미리 골라 둔다. 저장하면 저장한 내용과 되돌리기를 돌려받는다. */
    val ask: (CancelOffer, until: LocalDate?, saved: (Card, undo: ((Boolean) -> Unit) -> Unit) -> Unit) -> Unit,
    val record: (List<Entry>, (Recorded) -> Unit) -> Unit,
    /** 이 구독의 버튼까지 대신 누르는 기능. 없으면 null이고 화면만 연다. */
    val hands: (CancelOffer) -> CancelHands? = { null },
    /** 사용자가 적은 사이트에서 비서가 대신 누르지 않는 까닭. 대신 누르거나 알릴 것이 없으면 null이다. */
    val caution: (CancelOffer) -> String? = { null },
    /** 예시 내역을 둘러보는 중이다. 기록은 예시에만 남는다. */
    val example: Boolean = false,
    /** 다른 구독이라도 맡겨 둔 해지가 돌고 있는지. */
    val busy: () -> Boolean = { false },
)

/** 버튼을 대신 누르는 기능의 지금 모습. 앱이 그 기능의 상태를 읽어 채운다. */
class CancelHands(
    /** 누를 버튼의 순서. */
    val steps: List<String>,
    /** 동의와 권한이 모두 있는지. */
    val ready: Boolean,
    /** 누르는 중이면 하고 있는 일 한 줄. */
    val doing: String?,
    /** 해지됐다는 글을 화면에서 보았다. */
    val seen: Boolean,
    /** 중간에 멈춘 까닭. */
    val stopped: String?,
    val start: () -> Boolean, val stop: () -> Unit, val clear: () -> Unit,
    /** 무엇을 누르는지 알리고 동의를 받는 화면을 연다. */
    val consent: () -> Unit,
    /** 고르면 무엇이 일어나는지 한 줄로. */
    val promise: String = "LEAP이 해지 버튼까지 눌러요.",
    /** 화면의 글을 AI 회사에 보내며 진행한다. */
    val sends: Boolean = false,
    /** 해지된 화면에서 읽은 끝나는 날. */
    val until: LocalDate? = null,
    /** 마지막에 묻는 창에서 해지하지 않기로 했다. 멈춘 것이 아니라 카드를 처음으로 돌린다. */
    val declined: Boolean = false,
)

enum class CancelStage {
    ASKING,
    /** 해지 화면이나 메일 앱을 열었거나 순서를 보여 줬고, 아직 다녀오지 않았다. */
    OPENED,
    /** LEAP이 버튼을 누르고 있다. */
    PRESSING,
    /** 돌아온 사용자에게 마쳤는지 묻는다. */
    CHECKING,
    SAVING, RECORDED, KEPT,
}

/**
 * 해지 카드 하나의 상태. 대화의 Turn이 갖고 있어 화면을 돌리거나 다른 앱에 다녀와도 남는다.
 * 화면을 열었다는 것만으로는 해지했다고 적지 않는다.
 */
@Stable
class CancelFlow(offer: CancelOffer) {
    private var offer by mutableStateOf(offer)
    var stage by mutableStateOf(CancelStage.ASKING)
        private set
    private var channel by mutableStateOf(offer.channel)
    private var site by mutableStateOf(offer.site)
    /** 사이트 칸에 적었지만 아직 이 사이트로 하겠다고 하지 않은 글. */
    var typed by mutableStateOf("")
        private set
    /** 적은 글을 사이트의 이름으로 읽을 수 없었다. */
    var misread by mutableStateOf(false)
        private set
    /** 사이트 칸에 적는 중이다. 글자판이 올라오면 대화가 이 칸에 자리를 준다. */
    internal var writing by mutableStateOf(false)
    /** 버튼까지 맡기지 않고 직접 누른다. */
    var byHand by mutableStateOf(false)
        private set
    /** 열지 못했거나 멈췄거나 저장하지 못한 까닭. */
    var problem by mutableStateOf<String?>(null)
        private set
    /** 해지됐다는 글을 LEAP이 화면에서 보았다. */
    var confirmed by mutableStateOf(false)
        private set
    /** LEAP이 이번 해지의 화면에서 읽은 끝나는 날. 직접 한 해지의 기록에는 쓰지 않는다. */
    private var until: LocalDate? = null
    /** 남긴 기록. */
    var entry by mutableStateOf<Entry?>(null)
        private set
    var undo by mutableStateOf<(((Boolean) -> Unit) -> Unit)?>(null)
        private set

    /** 고른 결제처를 담은 구독. */
    val picked get() = offer.copy(channel = channel, site = site)

    fun pick(chosen: BillingChannel?) {
        if (stage != CancelStage.ASKING) return
        channel = chosen
        problem = null
        // 대신 눌러 줄 수 있는지는 결제처마다 다르다.
        byHand = false
    }

    fun type(text: String) {
        typed = text.take(200)
        misread = false
    }

    /** 결제한 사이트를 정했다. 사이트의 이름으로 읽을 수 없으면 false다. 비우면 다시 묻는다. */
    fun visit(text: String?): Boolean {
        if (stage != CancelStage.ASKING) return false
        val host = text?.let(::siteIn)
        misread = text != null && host == null
        if (misread) return false
        site = host
        typed = ""
        problem = null
        byHand = false
        return true
    }

    fun pressMyself() { byHand = true }

    /** 직접 하기로 했거나 도중에 멈췄어도 다시 맡긴다. */
    fun handOver() { byHand = false }

    fun keep() { if (stage == CancelStage.ASKING) stage = CancelStage.KEPT }

    /** 카드가 떠 있는 사이 정기지출을 고쳤거나 결제일이 지났으면 지금 값으로 바꾼다. 맡겨 둔 일과 남긴 기록은 바꾸지 않는다. */
    internal fun renew(charges: List<SampleCharge>) {
        if (stage == CancelStage.ASKING || stage == CancelStage.OPENED || stage == CancelStage.CHECKING) offer = offer.renewed(charges)
    }

    /** ‘해지하기’. 화면의 글을 밖으로 보내는 일을 시작했으면 [sent]를 부른다. */
    fun start(host: CancelHost, sent: () -> Unit = {}) {
        if (stage != CancelStage.ASKING || channel == null) return
        // 적기만 한 사이트가 있으면 시작하지 않는다. 그 사이트에서 무엇을 하는지 보고 한 번 더 누르게 한다.
        if (site == null && typed.isNotBlank() && picked.lacksSite) {
            visit(typed)
            return
        }
        problem = null
        val able = host.hands(picked)
        // 두 해지가 같은 앱의 화면에서 섞인다. 직접 누를 때도 마찬가지다.
        if (host.busy() || able?.doing != null) {
            problem = "하고 있는 해지가 끝난 뒤에 해 주세요."
            return
        }
        val hands = able.takeUnless { byHand }
        if (hands != null && !hands.ready) return hands.consent()
        if (hands != null && hands.start()) {
            stage = CancelStage.PRESSING
            if (hands.sends) sent()
            return
        }
        // 대신 누르지 못하면 화면만 연다.
        if (hands != null) byHand = true
        val way = cancelWay(picked)
        stage = CancelStage.OPENED
        problem = when (way) {
            is CancelWay.Open -> "인터넷 앱에서 ${way.url.removePrefix("https://")}를 열어 주세요."
            is CancelWay.Mail -> "${way.to}로 아래 문구를 보내 주세요."
            is CancelWay.Guide -> null
        }?.takeUnless { host.open(way) }
    }

    /** LEAP으로 돌아왔다. */
    fun returned() { if (stage == CancelStage.OPENED) stage = CancelStage.CHECKING }

    /** 대신 누르던 일이 끝났으면 기록하고, 멈췄으면 남은 것을 사용자에게 넘긴다. 해지하지 않기로 했으면 처음으로 돌아간다. */
    fun follow(hands: CancelHands, today: LocalDate, host: CancelHost) {
        if (stage != CancelStage.PRESSING || !hands.seen && !hands.declined && hands.stopped == null) return
        if (hands.declined) {
            stage = CancelStage.ASKING
            return hands.clear()
        }
        stage = CancelStage.CHECKING
        problem = hands.stopped
        byHand = hands.stopped != null
        confirmed = hands.seen
        until = hands.until
        hands.clear()
        // 다음 결제일을 모르면 화면을 옮기지 않고 물어볼 것이 있다고 카드에 적어 둔다.
        if (hands.seen && picked.record(today) != null) finish(today, host)
    }

    /** ‘마쳤어요’. 다음 결제일을 모르면 날짜를 묻는 화면에서 적는다. */
    fun finish(today: LocalDate, host: CancelHost) {
        if (stage != CancelStage.OPENED && stage != CancelStage.CHECKING) return
        problem = null
        val made = picked.record(today) ?: return host.ask(picked, until) { card, undo -> recorded(card.entry, undo) }
        stage = CancelStage.SAVING
        host.record(listOf(made)) { result ->
            when (result) {
                is Recorded.Done -> recorded(made, result.undo)
                is Recorded.Failed -> {
                    stage = CancelStage.CHECKING
                    problem = result.reason
                }
            }
        }
    }

    private fun recorded(made: Entry, back: ((Boolean) -> Unit) -> Unit) {
        entry = made
        undo = back
        problem = null
        stage = CancelStage.RECORDED
    }

    /** ‘아직이에요’. 화면을 다시 열 수 있다. */
    fun later() {
        if (stage != CancelStage.OPENED && stage != CancelStage.CHECKING) return
        problem = null
        confirmed = false
        until = null
        stage = CancelStage.ASKING
    }

    fun takeBack() {
        val back = undo ?: return
        undo = null
        back { done ->
            if (done) {
                entry = null
                stage = CancelStage.CHECKING
            } else problem = UNDO_TOO_LATE
        }
    }
}

/** 급하게 두 번 누른 것을 한 번으로 센다. 첫 번째에 카드가 바뀌면 ‘해지하기’가 있던 자리에 ‘마쳤어요’가 놓인다. */
private fun Modifier.oneTap(flow: CancelFlow) = pointerInput(flow) {
    var last = 0L
    var before = flow.stage to flow.picked
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val now = flow.stage to flow.picked
        val again = now != before && down.uptimeMillis - last < viewConfiguration.doubleTapTimeoutMillis
        if (!again) before = now else down.consume()
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            last = event.changes.first().uptimeMillis
            if (again) event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

private class Band(val mark: Mark, val text: String, val fill: Color, val ink: Color)

@Composable
private fun band(flow: CancelFlow, way: CancelWay): Band {
    val colors = MaterialTheme.colorScheme
    fun open(text: String) = Band(Mark.WAIT, text, colors.primaryContainer, colors.onPrimaryContainer)
    return when (flow.stage) {
        CancelStage.ASKING -> open(flow.picked.question)
        CancelStage.OPENED -> open(when (way) {
            is CancelWay.Open -> if (flow.problem == null) "화면을 열었어요" else "화면을 열 수 없어요"
            is CancelWay.Mail -> if (flow.problem == null) "메일 앱에 써 뒀어요" else "메일 앱을 열 수 없어요"
            is CancelWay.Guide -> "이 순서로 신청해 주세요"
        })
        CancelStage.PRESSING -> open("LEAP이 해지하고 있어요")
        CancelStage.CHECKING -> open("해지를 마쳤나요?")
        CancelStage.SAVING -> open("기록하고 있어요")
        CancelStage.RECORDED -> Band(Mark.DONE, if (flow.entry is Entry.Task) "확인할 일로 남겼어요" else "해지 기록을 남겼어요", colors.secondaryContainer, colors.secondary)
        CancelStage.KEPT -> Band(Mark.NONE, "그대로 두었어요", colors.surfaceVariant, colors.onSurfaceVariant)
    }
}

/**
 * 구독을 해지할지 묻고, 고른 대로 진행하고, 돌아오면 마쳤는지 묻는 카드. 단추를 누르기 전에는 아무 화면도 열지 않는다.
 * [flow]는 화면보다 오래 살아야 한다. [today]는 기록할 신청일이다. [sent]는 화면의 글을 AI 회사에 보내기 시작했을 때 부른다.
 */
@Composable
fun CancelCard(flow: CancelFlow, today: Long, host: CancelHost, enabled: Boolean, modifier: Modifier = Modifier, sent: () -> Unit = {}) {
    val colors = MaterialTheme.colorScheme
    val stage = flow.stage
    val offer = flow.picked
    val way = remember(offer) { cancelWay(offer) }
    val hands = if (flow.byHand) null else host.hands(offer)
    val day = LocalDate.ofEpochDay(today)
    val still = LocalContext.current.still
    val view = LocalView.current
    val opened = remember(flow) { stage }
    // 다른 앱이 화면을 나눠 쓰고 있어도 돌아온 것을 안다.
    val focused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(flow, focused) { if (focused) flow.returned() }
    LaunchedEffect(flow, hands?.seen, hands?.stopped, hands?.declined, stage) { if (hands != null) flow.follow(hands, day, host) }
    LaunchedEffect(flow, stage) {
        if (stage == CancelStage.RECORDED && opened != stage) view.performHapticFeedback(
            if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
    }
    val band = band(flow, way)
    val fill by animateColorAsState(band.fill, if (still) snap() else tween(260), label = "band")
    Column(modifier.oneTap(flow).widthIn(max = bubbleWidth).fillMaxWidth().clip(cardShape).background(colors.surface).border(1.dp, colors.outlineVariant, cardShape).testTag("cancel-card")) {
        Row(Modifier.fillMaxWidth().background(fill).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatusMark(band.mark, band.ink, band.fill)
            Text(band.text, Modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
            }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = if (stage == CancelStage.KEPT) colors.onSurface else band.ink)
        }
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (stage != CancelStage.ASKING) Text(offer.name, style = MaterialTheme.typography.titleMedium, color = colors.onSurface)
            when (stage) {
                CancelStage.ASKING -> Asking(flow, offer, way, hands, host, enabled, sent)
                CancelStage.OPENED, CancelStage.CHECKING -> Checking(flow, offer, way, day, host, enabled)
                CancelStage.PRESSING -> {
                    Quiet(hands?.doing ?: "화면을 열고 있어요", live = true)
                    PressButton({ hands?.stop?.invoke() }, Modifier.heightIn(min = 48.dp), look = Look.LINE) { Text("멈추기") }
                }
                CancelStage.SAVING -> Unit
                CancelStage.RECORDED -> {
                    val made = flow.entry
                    (if (made is Entry.Stop) made.due else (made as? Entry.Task)?.due)?.let { Fact("확인할 날", fullDate(it)) }
                    Quiet(flow.problem ?: ("그날이 지나면 또 결제됐는지 확인해 주세요." + if (made is Entry.Task && offer.chargeId != null) " 정기지출에서 빼려면 ‘${offer.name} 지워줘’라고 말해 주세요." else ""))
                    if (flow.undo != null) PressButton(flow::takeBack, Modifier.heightIn(min = 48.dp), enabled, Look.LINE) { Text("되돌리기") }
                }
                CancelStage.KEPT -> Quiet("해지하지 않았고 기록도 그대로예요.")
            }
        }
    }
}

@Composable
private fun Asking(flow: CancelFlow, offer: CancelOffer, way: CancelWay, hands: CancelHands?, host: CancelHost, enabled: Boolean, sent: () -> Unit) {
    val focus = LocalFocusManager.current
    for ((label, value) in offer.rows) Fact(label, value)
    val channel = offer.channel
    if (channel == null) {
        Text("어디에서 결제했나요?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        val sold = subscriptionServices.find { it.id == offer.serviceId }?.routes?.map { it.channel } ?: BillingChannel.entries
        Pills { sold.forEach { Pill(it.label, enabled = enabled) { flow.pick(it) } } }
    } else {
        Column {
            Fact("결제처", channel.label)
            PressText({ flow.pick(null) }, flush, enabled) { Text("결제처 바꾸기") }
            Quiet(if (hands == null) way.promise else hands.promise + if (hands.ready) "" else " 처음에는 무엇을 보고 누르는지 알리고 동의를 받아요.")
            Steps(hands?.steps ?: way.steps, open = false)
        }
        if (offer.lacksSite) SiteField(flow, offer, if (hands == null) host.caution(offer) else null, enabled)
    }
    if (host.example) Quiet("예시 내역이라 기록은 예시에만 남아요. 실제로 해지하려면 내 기록에서 해 주세요.")
    flow.problem?.let { Trouble(it) }
    Twins {
        PressButton({
            flow.start(host, sent)
            // 적은 사이트를 읽지 못했으면 바로 고칠 수 있게 글자판을 둔다.
            if (!flow.misread) focus.clearFocus()
        }, Modifier.heightIn(min = 48.dp), enabled && channel != null) { Text("해지하기") }
        PressButton(flow::keep, Modifier.heightIn(min = 48.dp), enabled, Look.LINE) { Text("그대로 두기") }
    }
    if (channel != null && hands != null) PressText(flow::pressMyself, flush, enabled) { Text("화면만 열고 직접 누를게요") }
    else if (flow.byHand && host.hands(offer) != null) PressText(flow::handOver, flush, enabled) { Text("LEAP에 맡길게요") }
}

@Composable
private fun Checking(flow: CancelFlow, offer: CancelOffer, way: CancelWay, today: LocalDate, host: CancelHost, enabled: Boolean) {
    val context = LocalContext.current
    val problem = flow.problem
    if (problem != null) Trouble(problem)
    if (flow.confirmed) Quiet("화면에서 해지됐다는 글을 확인했어요.")
    // 화면을 열지 못했으면 순서와 문구가 할 수 있는 전부다.
    val request = when (way) {
        is CancelWay.Guide -> way.request
        is CancelWay.Mail -> way.body.takeIf { problem != null }
        is CancelWay.Open -> null
    }
    val onlySteps = way is CancelWay.Guide || problem != null
    Column {
        if (flow.stage == CancelStage.OPENED && !onlySteps) Quiet("마치고 돌아오면 여기에서 알려 주세요.")
        Steps(way.steps, open = onlySteps)
    }
    if (request != null) {
        Text(request, Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, cardShape).padding(14.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
        PressButton({ context.copy(request) }, Modifier.heightIn(min = 48.dp), look = Look.SOFT) { Text("문구 복사") }
    }
    if (offer.record(today) == null) Quiet("‘마쳤어요’를 누르면 다음 결제일을 물어봐요. 그날 또 결제됐는지 확인할 수 있게 적어 둬요.")
    Twins {
        PressButton({ flow.finish(today, host) }, Modifier.heightIn(min = 48.dp), enabled) { Text("마쳤어요") }
        PressButton(flow::later, Modifier.heightIn(min = 48.dp), enabled, Look.LINE) { Text("아직이에요") }
    }
}

/** 글자만 있는 단추의 글자를 위아래 글과 왼쪽에 맞춘다. */
private val flush = Modifier.offset(x = (-12).dp).heightIn(min = 48.dp)

@Composable
private fun Fact(label: String, value: String) = FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, Modifier.padding(end = 12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
}

@Composable
private fun Quiet(text: String, live: Boolean = false) = Text(text, if (live) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Trouble(text: String) = Text(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)

/** 사용자나 LEAP이 누를 순서. [open]이면 처음부터 펼쳐 둔다. */
@Composable
private fun Steps(steps: List<String>, open: Boolean) {
    var shown by remember(open) { mutableStateOf(open) }
    val colors = MaterialTheme.colorScheme
    if (!open) PressText({ shown = !shown }, flush) { Text(if (shown) "순서 접기" else "순서 보기") }
    if (shown) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        steps.forEachIndexed { index, step ->
            Row(Modifier.semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${index + 1}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = colors.primary)
                Text(step, style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
            }
        }
    }
}

/** 크기가 같은 두 단추. 한 줄에 글자가 다 들어가지 않으면 위아래로 놓는다. */
@Composable
private fun Twins(content: @Composable () -> Unit) = Layout(content, Modifier.fillMaxWidth()) { buttons, limits ->
    val gap = 8.dp.roundToPx()
    val half = (limits.maxWidth - gap) / 2
    val beside = buttons.all { it.maxIntrinsicWidth(Constraints.Infinity) <= half }
    val width = if (beside) half else limits.maxWidth
    val height = buttons.maxOf { it.minIntrinsicHeight(width) }
    val placed = buttons.map { it.measure(Constraints.fixed(width, height)) }
    layout(limits.maxWidth, if (beside) height else height * 2 + gap) {
        placed.forEachIndexed { index, one -> if (beside) one.place(index * (width + gap), 0) else one.place(0, index * (height + gap)) }
    }
}

/** 받는 곳의 이름과 결제일이 든 문구라 복사 알림에 내용을 띄우지 않는다. */
private fun Context.copy(request: String) {
    val clip = ClipData.newPlainText("해지 요청 문구", request)
    clip.description.extras = PersistableBundle().apply { putBoolean("android.content.extra.IS_SENSITIVE", true) }
    getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
    Toast.makeText(this, "문구를 복사했어요", Toast.LENGTH_SHORT).show()
}

/** 앱이 해지 화면을 모르는 구독의 사이트를 적는 칸. 적지 않아도 순서와 문구로 이어 갈 수 있다. */
@Composable
private fun SiteField(flow: CancelFlow, offer: CancelOffer, caution: String?, enabled: Boolean) {
    val colors = MaterialTheme.colorScheme
    val focus = LocalFocusManager.current
    val site = offer.site
    if (site != null) Column {
        Fact("사이트", site)
        PressText({ flow.visit(null) }, flush, enabled) { Text("사이트 바꾸기") }
        if (caution != null) Quiet(caution)
    } else {
        val enter = { if (flow.visit(flow.typed)) focus.clearFocus() }
        // 칸이 사라질 때는 초점을 잃었다고 알려 주지 않는다.
        DisposableEffect(flow) { onDispose { flow.writing = false } }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(flow.typed, flow::type, Modifier.fillMaxWidth().onFocusChanged { flow.writing = it.isFocused }.testTag("cancel-site"), enabled, singleLine = true,
                label = { Text("결제한 사이트 주소 (선택)") }, placeholder = { Text("example.com") }, isError = flow.misread,
                supportingText = { Text(if (flow.misread) "사이트 주소로 읽을 수 없어요. example.com처럼 적어 주세요." else "적으면 그 사이트를 바로 열어 드려요.") },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { enter() }), shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(unfocusedBorderColor = colors.outlineVariant))
            if (flow.typed.isNotBlank()) PressButton(enter, Modifier.heightIn(min = 48.dp), enabled, Look.SOFT) { Text("이 사이트로 할게요") }
        }
    }
}
