package io.github.xkg4real.leap.browser

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.browse.Approval
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.ownkey.SecureWindow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 해지 전용 브라우저의 화면. 위에는 주소와 지금 하는 일, 아래에는 누가 움직일지 고르는 단추를 둔다. */
@Composable
internal fun BrowserPage(session: BrowserSession, activity: Activity, close: (BrowseEnd) -> Unit) {
    val desk = session.desk
    val turn by desk.turn.collectAsState()
    var leaving by remember { mutableStateOf(false) }
    val end = (turn as? Turn.Over)?.end
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    // 가로로 눕히면 높이가 모자라 주소와 단추를 옆에 둔다. 글자판이 올라오면 페이지만 남긴다.
    val low = with(density) { window.height.toDp() } < 480.dp
    val keyboard = WindowInsets.ime
    val typing by remember(density, keyboard) { derivedStateOf { keyboard.getBottom(density) > 0 } }

    // 뒤의 대화 입력란이 글자판을 쥐고 있으면 멈추기와 직접 하기가 보이지 않는다.
    val focus = LocalFocusManager.current
    LaunchedEffect(session) { focus.clearFocus() }
    fun leave() {
        if (end != null) return close(end)
        // 닫을지 묻는 동안 비서가 해지까지 가지 않게 한다.
        desk.take()
        leaving = true
    }
    // 뒤로 가기는 승인도 해지도 아니다. 비서가 움직이는 중이면 화면을 넘겨받고, 사용자가 하는 중이면 앞 페이지로 간다.
    BackHandler { if (end != null && end !is BrowseEnd.Stopped) close(end) else if (!desk.take() && !session.page.goBack()) leave() }
    PauseWhileAway(desk, activity)
    val view = LocalView.current
    DisposableEffect(turn == Turn.Agent) {
        // 손을 대지 않는 동안 화면이 꺼지면 비서도 멈춘다.
        view.keepScreenOn = turn == Turn.Agent
        onDispose { view.keepScreenOn = false }
    }
    // 비밀번호를 적는 동안만 화면을 찍지 못하게 한다. 해지가 끝난 화면은 사용자가 증거로 남길 수 있어야 한다.
    if ((turn as? Turn.User)?.secret == true) SecureWindow()

    val background = if (LocalGlass.current) Modifier.glassBackground(grouped = true) else Modifier.plainBackground(backdrop, 0, 0)
    // 다른 화면 위에 겹쳐도 빈자리를 누른 손이 뒤의 화면에 닿지 않게 받아 둔다.
    Box(Modifier.fillMaxSize().then(background).pointerInput(Unit) {}.safeDrawingPadding().semantics { paneTitle = "해지 브라우저" }) {
        val web: @Composable (Modifier) -> Unit = { place ->
            val agent = turn == Turn.Agent
            Box(place.border(2.dp, if (agent) blue else Color.Transparent)) {
                AndroidView({ session.page.place(activity) }, Modifier.fillMaxSize().padding(2.dp), update = { session.page.heldByUser(!agent) })
                val loading by session.page.loading.collectAsState()
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
        if (low) Row(Modifier.fillMaxSize()) {
            web(Modifier.weight(1f).fillMaxHeight())
            if (!typing) Column(Modifier.width(300.dp).fillMaxHeight()) {
                Address(session, turn, ::leave)
                Controls(session, turn, close, stacked = true, Modifier.weight(1f))
            }
        } else Column(Modifier.fillMaxSize()) {
            Address(session, turn, ::leave)
            web(Modifier.fillMaxWidth().weight(1f))
            // 글자를 크게 해도 페이지가 절반은 남는다.
            if (!typing) Controls(session, turn, close, stacked = compact, Modifier.heightIn(max = with(density) { window.height.toDp() } * .5f))
        }
    }
    (turn as? Turn.Asking)?.let { key(it) { ApprovalSheet(it.ask, low, desk::reply) } }
    val question by desk.question.collectAsState()
    question?.let { asked ->
        AlertDialog(onDismissRequest = { desk.answer(false) }, containerColor = paper, title = { Section(asked.title) }, text = { Text(asked.text, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextAction(asked.yes) { desk.answer(true) } },
            dismissButton = asked.no?.let { { TextAction(it) { desk.answer(false) } } })
    }
    if (leaving) AlertDialog(onDismissRequest = { leaving = false }, containerColor = paper, title = { Section("브라우저를 닫을까요?") },
        text = { Text("비서가 멈추고 로그인한 흔적을 지워요. 아직 해지되지 않았을 수 있어요.") },
        confirmButton = { TextAction("닫기", danger = true) { close(end ?: BrowseEnd.Stopped("브라우저를 닫았어요.")) } },
        dismissButton = { TextAction("계속 보기") { leaving = false } })
}

/** 앱을 내리면 비서가 멈춘다. 화면을 돌리는 것은 내린 것이 아니다. */
@Composable
private fun PauseWhileAway(desk: BrowserDesk, activity: Activity) {
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val watch = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_STOP && !activity.isChangingConfigurations) desk.take(BrowserDesk.AWAY) }
        owner.lifecycle.addObserver(watch)
        onDispose { owner.lifecycle.removeObserver(watch) }
    }
}

/** 어느 사이트인지는 LEAP이 적는다. 이름이 길면 속이기 쉬운 앞쪽을 줄이고 진짜 주소가 있는 뒤쪽을 남긴다. */
@Composable
private fun Address(session: BrowserSession, turn: Turn, leave: () -> Unit) {
    val host by session.page.host.collectAsState()
    val doing by session.desk.doing.collectAsState()
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Row(Modifier.semantics(mergeDescendants = true) { contentDescription = "암호화된 연결, $host" }, verticalAlignment = Alignment.CenterVertically) {
                Icon(painterResource(R.drawable.ic_lock), null, Modifier.size(15.dp), tint = mint)
                Gap(5)
                Text(host, color = ink, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.StartEllipsis)
            }
            Note(when (turn) {
                Turn.Agent -> doing
                is Turn.User -> "비서는 멈춰 있어요"
                is Turn.Asking -> "승인을 기다리고 있어요"
                is Turn.Over -> if (turn.end is BrowseEnd.Stopped || turn.end == BrowseEnd.Declined) "비서가 멈췄어요" else "비서가 할 일을 마쳤어요"
            }, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        TextAction("닫기", accessibilityLabel = "브라우저 닫기", onClick = leave)
    }
}

@Composable
private fun Controls(session: BrowserSession, turn: Turn, close: (BrowseEnd) -> Unit, /** 두 단추를 위아래로 놓는다. */ stacked: Boolean, modifier: Modifier) {
    val desk = session.desk
    val notice by desk.notice.collectAsState()
    LaunchedEffect(notice) {
        if (notice == null) return@LaunchedEffect
        delay(8_000)
        desk.notice.value = null
    }
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            notice?.let {
                Note(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, danger)
                Gap(8)
            }
            val host by session.page.host.collectAsState()
            val site = session.site.domain
            // 로그인은 다른 주소에서 하는 일이 흔하다. 비슷한 이름으로 꾸민 가짜일 수도 있어 비밀번호를 적기 전에 알린다.
            if ((turn is Turn.User || turn is Turn.Over) && !host.isUnder(site)) {
                Hint("해지하는 ${site}이 아니라 다른 사이트예요. ‘${host.takeLast(80)}’ 주소가 맞는지 먼저 확인해 주세요.", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, danger)
                Gap(8)
            }
            val (title, body, note) = when (turn) {
                Turn.Agent, is Turn.Asking -> Triple(null, null, null)
                is Turn.User -> Triple(turn.title, turn.body, turn.note)
                is Turn.Over -> when (val end = turn.end) {
                    is BrowseEnd.Cancelled -> Triple("해지됐다는 글을 확인했어요", "아래 글과 화면이 맞는지 봐 주세요.", end.seen)
                    is BrowseEnd.Already -> Triple("이미 해지돼 있어요", "아래 글과 화면이 맞는지 봐 주세요.", end.seen)
                    BrowseEnd.Declined -> Triple("해지하지 않기로 했어요", "화면은 그대로 두었어요.", null)
                    is BrowseEnd.Stopped -> Triple("여기부터는 직접 해 주세요", "${end.reason.trimEnd('.')}. 화면은 그대로 두었어요.", null)
                }
            }
            if (title != null) Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Section(title)
                Gap(4)
                Hint(body.orEmpty())
                // 사이트의 글은 LEAP의 말과 섞이지 않게 따옴표를 둔다.
                note?.let {
                    Gap(4)
                    Hint("사이트의 글: “${it.take(200)}”", color = ink)
                }
                Gap(12)
            }
        }
        when (turn) {
            Turn.Agent -> TwoButtons(stacked, { Secondary("멈추기") { session.halt("비서를 멈췄어요.") } }, { Secondary("직접 하기") { desk.take() } })
            is Turn.User -> TwoButtons(stacked, { Secondary("그만두기") { if (desk.waiting) desk.reply(false) else session.halt("비서를 멈췄어요.") } }, { Primary("이어서 맡기기") { desk.reply(true) } })
            is Turn.Asking -> Unit
            is Turn.Over -> Primary(if (turn.end is BrowseEnd.Stopped) "마치고 닫기" else "확인") { close(turn.end) }
        }
    }
}

/** 두 단추를 같은 크기로 둔다. */
@Composable
private fun TwoButtons(stacked: Boolean, first: @Composable () -> Unit, second: @Composable () -> Unit) {
    if (stacked) Column {
        second()
        Gap(8)
        first()
    } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) { first() }
        Box(Modifier.weight(1f)) { second() }
    }
}

/** 해지 단추를 누르기 전에 묻는 창. 단추로만 답하고, 닫거나 뒤로 가면 누르지 않는다. 주의할 점까지 다 보여야 ‘해지하기’가 나온다. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ApprovalSheet(ask: Approval, low: Boolean, reply: (Boolean) -> Unit) {
    val heading = remember { FocusRequester() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val rest by remember { derivedStateOf { scroll.canScrollForward } }
    // 화면을 만지려던 손이나 급하게 두 번 누른 손이 막 나온 단추에 닿아 승인되지 않게 한다.
    var settled by remember { mutableStateOf(false) }
    LaunchedEffect(rest) {
        settled = false
        delay(700)
        settled = true
    }
    ModalBottomSheet(
        onDismissRequest = { reply(false) }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), sheetGesturesEnabled = false, dragHandle = null,
        containerColor = paper, modifier = Modifier.semantics { paneTitle = "해지 승인" },
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = true, shouldDismissOnClickOutside = false),
    ) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 20.dp)) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)) {
                Heading("이 단추를 눌러 해지할까요?", MaterialTheme.typography.headlineSmall, heading)
                LandOn(heading, null)
                Gap(8)
                Hint("비서가 사이트의 화면에서 읽은 내용이라 틀릴 수 있어요. 해지하려던 구독이 맞는지 확인해 주세요.")
                Gap(12)
                InfoRow("구독", ask.service.take(80))
                InfoRow("누를 단추", ask.button.take(80))
                InfoRow("요금제", ask.plan?.take(80) ?: UNREAD)
                InfoRow("끝나는 날", ask.ends?.take(80) ?: UNREAD)
                Gap(8)
                Rule()
                Gap(14)
                Text("주의할 점", color = ink, style = MaterialTheme.typography.titleSmall)
                Gap(4)
                if (ask.warnings.isEmpty()) Hint("위약금이나 자료 삭제를 알리는 글은 보이지 않았어요. 사이트의 안내도 직접 확인해 주세요.")
                for (warning in ask.warnings) Row(Modifier.padding(vertical = 4.dp)) {
                    Symbol("bell", 20, amber)
                    Gap(8)
                    Hint(warning.take(200), color = ink)
                }
                Gap(20)
            }
            TwoButtons(stacked = !low, { Secondary("그만두기") { reply(false) } }) {
                if (rest) Primary("아래 더 보기") { scope.launch { scroll.animateScrollBy(scroll.viewportSize * .8f) } }
                else Primary("해지하기") { if (settled) reply(true) }
            }
        }
    }
}

private const val UNREAD = "화면에서 찾지 못했어요"
