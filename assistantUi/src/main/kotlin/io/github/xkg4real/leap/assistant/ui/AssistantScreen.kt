package io.github.xkg4real.leap.assistant.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.xkg4real.leap.assistant.*
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.followup.FollowUp
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// 처음 보낼 때는 앱 확인, 세션과 해석까지 세 번 오갈 수 있다.
private const val SEND_TIMEOUT = 20_000L
private val NO_RECORD = ConversationReply(Reply("기록할 내용이 없다고 읽었어요",
    "묻는 말이나 지난 이야기, 한 번 쓴 돈으로 봤어요. 기록하려면 이름과 금액, 날짜를 함께 말해 주세요."), null)
private val UNUSED = ConversationReply(Reply("외부 AI의 답을 쓰지 않았어요",
    "문장에 없는 이름이나 금액을 골라서 버렸어요. 이름과 금액, 날짜를 나눠서 다시 말해 주세요."), null)

/** 바깥의 답을 기다리는 동안 맨 아래에 있는 점 세 개. */
private val TYPING = Any()

/** 마지막으로 맞춰 둔 자리와 그때의 까닭. */
private class Rest {
    var cause: Any? = null
    var at = 0
    var viewport = 0
    /** 이어서 물을 말이 차지하던 높이. 답을 기다리는 동안 비워 두어 대화가 내려갔다 올라오지 않는다. */
    var row: Int? = null
}

/**
 * 앱에 하나뿐인 대화. 묻는 말에 답하고, 말한 내용은 확인을 받은 뒤 [onRecord]로 넘겨 저장한다.
 * Host owns navigation and insets. [session] keeps the messages in memory, never in a Bundle.
 */
@Composable
fun AssistantScreen(
    records: List<FollowUp>,
    today: Long,
    onBack: () -> Unit,
    onOpen: (AssistantLink) -> Unit,
    modifier: Modifier = Modifier,
    samples: List<SampleCharge>? = null,
    demo: Boolean = samples != null,
    signals: List<Signal> = emptyList(),
    access: DetectionAccess = DetectionAccess.READY,
    hiddenSignals: List<Signal> = emptyList(),
    bankPlans: List<BankPlan> = emptyList(),
    /** 본인 키로 외부 AI를 연결하는 화면을 연다. 연결할 수 없는 앱이거나 이미 연결했으면 null이다. */
    onConnect: (() -> Unit)? = null,
    goals: List<GoalView> = emptyList(),
    advice: List<Advice> = emptyList(),
    /** 확인받은 기록을 저장한다. 없으면 대화로 기록할 수 없다. */
    onRecord: ((List<Entry>, (Recorded) -> Unit) -> Unit)? = null,
    /** 읽은 내용을 채운 입력 화면을 연다. 그 화면에서 저장하면 저장한 내용과 되돌리기를 돌려받아 카드에 남긴다. */
    onEdit: ((Entry, saved: (Card, undo: ((Boolean) -> Unit) -> Unit) -> Unit) -> Unit)? = null,
    onGoal: () -> Unit = {},
    goalActionLabel: String = "목표 설정",
    onSavePlan: (() -> Unit)? = null,
    session: AssistantSession? = null,
    /** 자금 계획을 물으면서 여는 화면의 이름. 같은 이름으로는 한 번만 묻는다. */
    openPlan: String? = null,
    receipts: List<Payment> = emptyList(),
    router: QuestionRouter? = null,
    assets: List<AssetBalance> = emptyList(),
    /** 답에는 쓰지 않지만 밖으로 보낼 문장에서 가릴 이름. */
    otherNames: List<String> = emptyList(),
    /** 처음 안내가 말하는 예시에 두를 테두리. 있으면 입력란에도 테두리를 두른다. */
    guided: Modifier? = null,
    /** 대화 아래에 있는 추천 질문과 입력란의 높이. 화면 위에 뜨는 알림이 가리지 않게 한다. */
    footed: (Int) -> Unit = {},
    /** 머리글과 추천 질문, 입력란이 모두 들어가는 데 드는 높이. 처음 안내의 카드가 이만큼을 남긴다. */
    needed: (Int) -> Unit = {},
    /** 지금 몇 시인지. 인사만 달라진다. */
    hour: () -> Int = { LocalTime.now().hour },
) {
    val held = session ?: remember { AssistantSession() }
    // 날짜나 모드가 바뀌면 화면을 그리기 전에 비운다.
    val conversation = remember(held, today, demo) { held.apply { enter(today, demo) } }
    val localCheck by produceState<Boolean?>(null) {
        value = withContext(Dispatchers.Default) { localAssistantCheck() }
    }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val spending = samples != null
    val seen = remember(records, today, samples, bankPlans, assets, goals, signals, access, hiddenSignals, receipts) {
        Seen(listOf(records, today, samples, bankPlans, assets, goals), listOf(signals, access, hiddenSignals, receipts))
    }
    val engine = remember(seen, demo, advice, otherNames, router) {
        Assistant(records, today, samples, demo, signals, access, hiddenSignals, bankPlans, receipts, assets, goals, advice, otherNames,
            router?.takeIf { it.reach.covers(demo) }?.provider)
    }
    val still = context.still
    // 대화를 지우면 큰 모습으로 내려오도록 대화보다 오래 둔다.
    val host = remember(held) {
        val blank = conversation.history.isEmpty() && openPlan == null
        Host(blank, arriving = blank && !still && !held.greeted, still)
    }
    // Each send captures the latest engine. Only clearing the conversation or changing modes resets it.
    // 보내는 동안 기록이 바뀌었는지는 지금 기록으로 확인한다.
    val current by rememberUpdatedState(seen)
    key(conversation, conversation.generation) {
        val history = conversation.history
        val topic = conversation.topic
        var editing by remember { mutableStateOf<Turn?>(null) }
        var input by conversation::input
        var pending by remember { mutableStateOf(false) }
        /** 답을 기다리는 말. 답이 나오면 대화에 넣는다. */
        var asking by remember { mutableStateOf<String?>(null) }
        var blocked by remember { mutableStateOf(false) }
        var routeProblem by remember { mutableStateOf<RouteResult?>(null) }
        val scope = rememberCoroutineScope()
        val focus = LocalFocusManager.current
        val inputFocus = remember { FocusRequester() }
        val scroll = rememberScrollState()
        /**
         * 카드에 보여 준 내용만 넘긴다. [spoken]은 버튼 대신 "응"이라고 답했을 때의 말이다.
         * 저장을 시작하지 못하면 null이고, 시작하면 끝날 때 완료된다.
         */
        fun record(turn: Turn, spoken: String? = null): CompletableJob? {
            val save = onRecord ?: return null
            if (turn.state != CardState.WAITING || turn.seen.ledger != current.ledger) return null
            turn.state = CardState.SAVING
            val generation = conversation.generation
            val saving = Job()
            save(turn.reply.cards.map { it.entry }) { result ->
                when (result) {
                    is Recorded.Done -> {
                        turn.undo = result.undo
                        turn.state = CardState.SAVED
                        if (conversation.generation == generation) conversation.topic = Topic.Recorded
                    }
                    is Recorded.Failed -> {
                        turn.problem = result.reason
                        turn.state = CardState.FAILED
                        if (conversation.generation == generation) conversation.topic = null
                    }
                }
                if (spoken != null && conversation.generation == generation) conversation.add(Turn(spoken, recordedReply(turn.problem), seen, null))
                saving.complete()
            }
            return saving
        }
        /** 단추를 눌러도, 말로 되돌려도 카드와 답이 같다. */
        fun undo(turn: Turn, spoken: String? = null): CompletableJob? {
            val back = turn.undo ?: return null
            if (turn.state != CardState.SAVED) return null
            turn.undo = null
            val generation = conversation.generation
            val undoing = Job()
            back { done ->
                if (done) turn.state = CardState.UNDONE else turn.problem = UNDO_TOO_LATE
                // 기다리는 사이 대화를 지웠으면 새 대화에 답을 붙이지 않는다.
                if (conversation.generation == generation) {
                    conversation.topic = null
                    // 카드에 "되돌렸어요"라고 적히므로 말풍선은 무엇이 어떻게 됐는지만 말한다.
                    val reply = undoneReply(turn.cards, turn.problem)
                    conversation.add(Turn(spoken, if (done) Reply(reply.detail, "") else reply, seen, null))
                }
                undoing.complete()
            }
            return undoing
        }
        /** 카드에서 연 입력 화면에서 저장했다. 말한 값이 아니라 저장한 값을 카드에 남긴다. */
        fun entered(turn: Turn, card: Card, undo: ((Boolean) -> Unit) -> Unit) {
            if (turn.state != CardState.WAITING) return
            turn.entered = card
            turn.undo = undo
            turn.state = CardState.SAVED
            if (history.lastOrNull() === turn) conversation.topic = Topic.Recorded
        }
        fun ask(raw: String, previous: Topic?, typed: Boolean = false) {
            val question = raw.trim()
            if (question.isEmpty() || pending || raw.length > IntentModel.MAX_LENGTH) return
            input = ""
            focus.clearFocus()
            // Keep sensitive text out of Turn, the edit button and the background task.
            blocked = holdsSecret(question, previous)
            editing = null
            routeProblem = null
            if (blocked) {
                if (previous !is Topic.Talk) conversation.topic = null
                return
            }
            pending = true
            asking = question
            conversation.waiting = true
            val generation = conversation.generation
            scope.launch {
                var answered = false
                try {
                    val answer = async(Dispatchers.Default) { engine.respond(question, previous) }
                    if (!context.still) typingPause()
                    val result = answer.await()
                    answered = true
                    if (conversation.generation != generation) return@launch
                    val waiting = history.lastOrNull { it.reply.cards.isNotEmpty() }?.takeIf { it.state == CardState.WAITING }
                    when (result.act) {
                        Act.ACCEPT -> waiting?.let { record(it, question) }?.join()
                            ?: conversation.add(Turn(question, expiredReply, seen, null))
                        Act.UNDO -> history.lastOrNull { it.undo != null }?.let { undo(it, question) }?.join() ?: run {
                            conversation.topic = null
                            conversation.add(Turn(question, undoneReply(UNDO_TOO_LATE), seen, null))
                        }
                        else -> {
                            if (result.act == Act.DECLINE) waiting?.state = CardState.DECLINED
                            if (result.act == Act.REVISE) waiting?.state = CardState.REPLACED
                            conversation.topic = result.topic
                            conversation.add(Turn(question, result.reply, seen, previous, typed = typed && result.act == null))
                        }
                    }
                } finally {
                    pending = false
                    asking = null
                    if (conversation.generation == generation) conversation.waiting = false
                    // 답이 나오기 전에 화면을 떠났으면 물은 말을 입력란에 남긴다.
                    if (!answered && conversation.generation == generation && conversation.input.isEmpty()) conversation.input = question
                }
            }
        }
        // 화면에 보여 준 문장 하나만 넘긴다. 질문이면 받은 코드를 기기가 아는 질문으로 바꾸고, 기록이면 가려 둔 금액과 날짜를 채워 여기서 답한다.
        fun sendOutside(turn: Turn, masked: MaskedSentence?) {
            val service = router ?: return
            val question = turn.question ?: return
            if (pending || masked == null && engine.offer(question, service, answering = turn.previous is Topic.Talk) != Offer.Question) return
            pending = true
            conversation.sentOut = true
            routeProblem = null
            scope.launch {
                try {
                    val found = try {
                        withTimeoutOrNull(SEND_TIMEOUT) { if (masked != null) service.record(masked.text) else service.route(question) }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    } ?: RouteResult.Unavailable
                    if (found is RouteResult.Records && masked != null) {
                        val result = if (found.codes.isEmpty()) NO_RECORD else
                            withContext(Dispatchers.Default) { engine.fill(masked, found.codes) } ?: UNUSED
                        if (history.lastOrNull() !== turn) return@launch
                        conversation.topic = result.topic
                        history[history.lastIndex] = Turn(question, result.reply, seen, turn.previous, service.provider, filled = true)
                        return@launch
                    }
                    if (found !is RouteResult.Found) {
                        routeProblem = found
                        return@launch
                    }
                    val readAs = routedQuestion(found, engine.asksCount(question))
                    val result = readAs?.let { withContext(Dispatchers.Default) { engine.respond(it, null) } }
                    // 기다리는 사이 대화를 지웠으면 답을 놓을 자리가 없다.
                    if (history.lastOrNull() !== turn) return@launch
                    conversation.topic = result?.topic
                    val reply = result?.reply ?: Reply("아직 답할 수 없는 질문이에요",
                        "정기지출, 구독, 고정비, 지난달과의 비교와 입출금 일정을 물어보세요.")
                    history[history.lastIndex] = Turn(question, reply, seen, turn.previous, service.provider, readAs)
                } finally {
                    pending = false
                }
            }
        }
        fun send(raw: String, typed: Boolean = false) = ask(raw, if (editing != null) editing?.previous else topic, typed)
        fun edit(turn: Turn) {
            if (pending) return
            blocked = false
            editing = turn
            input = turn.question ?: return
            inputFocus.requestFocus()
        }
        LaunchedEffect(openPlan) {
            if (openPlan != null && conversation.openedPlan != openPlan) {
                conversation.openedPlan = openPlan
                ask(PLAN_QUESTION, null)
            }
        }
        val last = history.lastOrNull()
        // "외부 AI로 읽기"를 누르면 보낼 문장과 버튼이 가려지지 않게 끌어올린다.
        var reread by remember(last) { mutableStateOf(false) }
        var offerHeight by remember(last) { mutableIntStateOf(0) }
        /** 맨 아래에 보일 것. 답을 기다리는 동안에는 보낸 말과 점 세 개다. */
        val tail: Any? = if (pending) asking ?: TYPING else last
        val places = remember { Places(context.still) }
        val shown = places.follow(history, pending, asking)
        val moves = remember { Moves(context.still) }
        // 카드의 단추가 바뀌어 높이가 달라질 때도 앞의 말이 튀지 않는다.
        val change = listOf(tail, reread, history.map { it.state })
        moves.notice(change, sending = pending)
        LaunchedEffect(change) { moves.settle() }
        // Include the scroll container's bottom padding and leave breathing room above the question.
        val tailPadding = with(LocalDensity.current) { 18.dp.roundToPx() }
        val shownHeight = if (reread && !pending) offerHeight else shown.lastOrNull()?.height ?: 0
        val rest = remember { Rest() }
        LaunchedEffect(tail, reread, shownHeight, scroll.viewportSize, scroll.maxValue) {
            if (tail == null || scroll.maxValue == Int.MAX_VALUE) return@LaunchedEffect
            val cause = tail to reread
            val covered = rest.viewport - scroll.viewportSize
            rest.viewport = scroll.viewportSize
            // 새 말이 오면 그 말을 보인다. 그 뒤에 직접 옮겼으면 보던 자리에 두고, 글자판이 가린 만큼만 올린다.
            if (rest.cause == cause && scroll.value != minOf(rest.at, scroll.maxValue)) {
                if (covered > 0) scroll.scrollTo(scroll.value + covered)
                return@LaunchedEffect
            }
            // 큰 글자에서는 말풍선과 카드가 한 화면을 넘는다. 저장한 카드는 말풍선보다 되돌리기가 보이게 끝을 맞춘다.
            val overflow = if (!pending && last?.state == CardState.SAVED) 0 else (shownHeight + tailPadding - scroll.viewportSize).coerceAtLeast(0)
            scroll.scrollTo((scroll.maxValue - overflow).coerceAtLeast(0))
            rest.cause = cause
            rest.at = scroll.value
        }
        // 다른 화면에서 묻고 들어온 말은 다음 장면에 나온다. 그 사이에 인사가 번쩍이지 않게 한다.
        val blank = history.isEmpty() && asking == null && (openPlan == null || conversation.openedPlan == openPlan)
        val welcome = remember(engine, onRecord != null) { engine.welcome(writes = onRecord != null) }
        val recent = "최근 어디서 결제했어?".takeIf { receipts.isNotEmpty() }
        val fill: (String) -> Unit = {
            blocked = false
            input = it
            inputFocus.requestFocus()
        }
        val outside = router != null && router.reach.covers(demo)
        val note = privacy(outside)
        /** 처음 할 말이나 이어서 물을 말의 줄이 차지하던 높이. */
        @Composable fun rowHeight() = with(LocalDensity.current) { rest.row?.toDp() ?: 48.dp }
        var guiding by remember { mutableStateOf<Guided?>(null) }
        var writing by remember { mutableStateOf(false) }
        /** 기록했거나 캐릭터를 건드렸을 때 잠깐 웃는다. */
        var cheers by remember { mutableIntStateOf(0) }
        var cheering by remember { mutableStateOf(false) }
        val saved = history.count { it.state == CardState.SAVED }
        LaunchedEffect(saved) {
            if (saved > conversation.cheered) cheers++
            conversation.cheered = saved
        }
        LaunchedEffect(cheers) {
            if (cheers == 0) return@LaunchedEffect
            cheering = true
            delay(1_100)
            cheering = false
        }
        LaunchedEffect(blank) { if (blank) held.greeted = true }
        // 낮은 화면이나 큰 글자에서는 인사가 들어갈 자리를 남기려고 캐릭터가 머리글에 올라가 있다.
        val fits = host.fits
        val hanging = blank && fits != false
        // 같은 안내가 두 곳에 겹쳐 보이지 않게, 첫 화면의 것이 사라진 뒤에 나타난다.
        val noted = animateFloatAsState(if (blank) 0f else 1f, if (still) snap() else tween(200, 110), label = "Note")
        LaunchedEffect(blank, fits) { if (!blank || fits != null) host.move(up = !hanging) }
        guiding?.let { from ->
            val hold = when {
                pending -> "답이 나온 뒤에 고를 수 있어요."
                input.isNotEmpty() -> "쓰던 말을 보내거나 지운 뒤에 고를 수 있어요."
                else -> null
            }
            GuideSheet(from, hold, welcome, recent, outside, onConnect, { guiding = null }, ::send, fill)
        }
        var head by remember { mutableIntStateOf(0) }
        Box(modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                // 첫 화면에서는 머리글의 글자가 아래까지 내려와 있다. 대화보다 위에 두어야 누를 수 있다.
                Header(Modifier.zIndex(1f).onSizeChanged { head = it.height }.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 6.dp), back = {
                    PressIcon(onBack, Modifier.semantics { contentDescription = "뒤로" }) {
                        BackArrow()
                    }
                }, title = {
                    Column(Modifier.padding(bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(Modifier.size(HEAD_ROOM).semantics {
                            contentDescription = "LEAP AI"
                            heading()
                        })
                        Row(host.caption().roomy(hanging, Modifier.clip(RoundedCornerShape(14.dp))
                            .clickable(null, PressRipple(Pressed.TEXT), onClickLabel = "대화와 개인정보 안내 보기", role = Role.Button) { guiding = Guided.PRIVACY }).padding(start = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            LockedText((if (demo) "예시 내역" else "내 기록") + when {
                                conversation.sentOut -> " · 보낸 문장만 외부에서 해석"
                                router != null && router.ownKey && router.reach.covers(demo) -> " · 외부 AI는 보내기를 누를 때만"
                                else -> " · 기기에서만 처리"
                            }, locked = !conversation.sentOut, Modifier.weight(1f, fill = false))
                            Arrow(colors.onSurfaceVariant, with(LocalDensity.current) { 14.sp.toDp() })
                        }
                    }
                }, clear = if (history.isEmpty() && topic == null && !pending && input.isEmpty() && !blocked) null else {
                    {
                        PressText({ conversation.clear() }, Modifier.semantics {
                            contentDescription = "대화 지우기"
                        }) { Text("지우기") }
                    }
                })
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.fillMaxSize().verticalScroll(scroll).gliding(moves, scroll).padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom)) {
                        if (!blank) Text(note, Modifier.fillMaxWidth().pushed(moves).graphicsLayer { alpha = noted.value }.padding(bottom = 6.dp),
                            style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                        val lastSent = history.lastOrNull { it.question != null }
                        shown.forEach { place ->
                            key(place) {
                                val turn = place.turn
                                val latest = turn != null && turn === last
                                Run(place)
                                Column(Modifier.fillMaxWidth().pushed(moves, place.push) { !place.sent.done }.onSizeChanged { place.height = it.height }) {
                                    (if (turn == null) asking else turn.question)?.let { question ->
                                        val again = { if (turn != null) edit(turn) }
                                        Column(Modifier.align(Alignment.End).padding(bottom = 8.dp), horizontalAlignment = Alignment.End) {
                                            // 쓰던 글을 덮어쓰지 않는다.
                                            Sent(question, Modifier.sending(place.sent, place.from), edit = again.takeIf { !pending && input.isEmpty() })
                                            if (turn != null && turn === lastSent && !pending) EditLast(enabled = input.isEmpty(), Modifier.graphicsLayer { alpha = place.answer.pop(0) }, again)
                                        }
                                    }
                                    if (turn?.outdated(seen) == true) {
                                        Bubble("감지 내역이나 접근 상태가 변경됐어요.", Modifier.padding(bottom = 8.dp))
                                        Pill("다시 물어보기", enabled = !pending && input.isEmpty()) { ask(turn.readAs ?: turn.question.orEmpty(), turn.previous, turn.typed) }
                                        return@Column
                                    }
                                    val heard = when {
                                        turn == null -> null
                                        turn.provider != null -> "외부 AI(${turn.provider})가 " + (if (turn.filled) "문장을 읽었어요. 금액과 날짜는 이 휴대폰에서 채웠어요."
                                            else turn.readAs?.let { "‘$it’로 해석했어요. 답은 이 휴대폰에서 계산했어요." } ?: "앱이 답하지 않는 주제로 해석했어요.")
                                        else -> turn.reply.readAs?.let { "‘$it’로 읽었어요." }
                                    }
                                    if (heard != null) Caption(heard, Modifier.pushed(moves).padding(bottom = 8.dp).graphicsLayer { alpha = place.answer.part(0, ANSWER) })
                                    // 저장하거나 그만둔 뒤에는 "누르기 전에는 저장하지 않아요"가 아래 카드와 어긋난다.
                                    val asked = turn == null || turn.state == CardState.WAITING || turn.state == CardState.SAVING
                                    Speech(place, turn?.reply?.title, turn?.reply?.takeIf { asked && it.plan == null }?.detail.orEmpty(), Modifier.pushed(moves, place.bubble),
                                        note = if (asking == null) "보낸 문장의 뜻을 확인하고 있어요" else null, live = latest)
                                    if (turn != null) Following(place.answer, Modifier.pushed(moves)) {
                                        val reply = turn.reply
                                        val moved = turn.seen.ledger != seen.ledger
                                        val again = { ask(turn.readAs ?: turn.question.orEmpty(), turn.previous, turn.typed) }
                                        reply.plan?.let { PlanCard(it, reply.detail, goalActionLabel, onGoal, onSavePlan) }
                                        reply.inquiry?.let { Draft(it) }
                                        reply.link?.takeIf { reply.plan == null }?.let { link -> Pill(link.label, open = true) { onOpen(link) } }
                                        if (reply.cards.isNotEmpty()) RecordCard(turn, moves, moved, onRecord != null && !pending,
                                            record = { record(turn) }, undo = { undo(turn) },
                                            decline = {
                                                turn.state = CardState.DECLINED
                                                if (latest) conversation.topic = null
                                            }, again = { ask(turn.question.orEmpty(), turn.previous, turn.typed) },
                                            edit = reply.cards.singleOrNull()?.entry?.takeIf { it.editable }?.let { entry -> onEdit?.let { open -> { open(entry) { card, undo -> entered(turn, card, undo) } } } })
                                        if (moved && reply.fromLedger) {
                                            Caption("이 답 뒤에 기록이 바뀌었어요.")
                                            if (latest) Pill("다시 물어보기", enabled = !pending && input.isEmpty(), onClick = again)
                                        }
                                        if (latest && reply.choices.isNotEmpty()) Leaving(gone = pending, Modifier.layoutId(EACH)) {
                                            // 고른 것은 보낸 말풍선이 되어 떠났다.
                                            Pills { reply.choices.forEachIndexed { order, choice ->
                                                Pill(choice, Modifier.alpha(if (choice == asking) 0f else 1f).popping(place.answer, order), places = places) { send(choice) }
                                            } }
                                        }
                                        val question = turn.question
                                        if (router != null && question != null && latest && !pending && turn.provider == null && turn.state == CardState.WAITING) {
                                            // 알아들은 말에는 링크만 두고, 누르면 보낼 문장을 편다. 편 것은 다시 접을 수 있다.
                                            val open = reread || !reply.understood
                                            val close = { reread = false; routeProblem = null }.takeIf { reply.understood }
                                            when (val offer = remember(turn, engine, router) { engine.offer(question, router, answering = turn.previous is Topic.Talk) }) {
                                                is Offer.Record -> if (open)
                                                    RouteOffer(offer.masked.text, router, routeProblem, Modifier.onSizeChanged { offerHeight = it.height }, record = true, onClose = close) { sendOutside(turn, offer.masked) }
                                                else if (turn.typed && reply.cards.none { it.entry is Entry.Remove }) Reread { reread = true }
                                                Offer.Question -> if (open)
                                                    RouteOffer(question, router, routeProblem, Modifier.onSizeChanged { offerHeight = it.height }, onClose = close) { sendOutside(turn, null) }
                                                else if (remember(turn, engine) { turn.mayReread(engine) }) Reread { reread = true }
                                                Offer.Private -> if (!reply.understood) Caption("묻는 말에 금액이나 날짜, 직접 지은 이름이 있으면 외부 AI에 보내지 않아요. 알림에서 읽은 가맹점도 마찬가지예요. 빼고 다시 물어봐 주세요.")
                                                Offer.Unmasked -> if (!reply.understood) Caption("가리지 못한 숫자나 표현이 있어 외부 AI에 보낼 수 없어요. 금액에 ‘원’을 붙이고 번호는 빼 주세요.")
                                                Offer.None -> Unit
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    // 인사는 첫 말이 떠날 때 함께 사라진다.
                    androidx.compose.animation.AnimatedVisibility(blank, Modifier.fillMaxSize(), EnterTransition.None,
                        if (still) ExitTransition.None else fadeOut(tween(110))) {
                        Front(currentGreeting(today, hour), host, note,
                            "앱이 스스로 해 본 계산이 맞지 않아요. 답에 나온 금액을 직접 확인해 주세요.".takeIf { localCheck == false })
                    }
                }
                Footer(Modifier.onSizeChanged { footed(it.height) }, { needed(head + it) }, {
                    if (last != null && !pending && input.isEmpty() && !reread && !last.outdated(seen)) {
                        val questions = remember(last, engine, topic) { engine.related(last.question.orEmpty(), last.reply, topic) }
                        if (questions.isNotEmpty()) FollowUps(questions, places, shown.last().answer, Modifier.onSizeChanged { rest.row = it.height }, ::send)
                    } else if (blank) {
                        // 물어볼 것이 거의 없는 첫날과 처음 안내를 보는 동안에는 기록하는 말을 먼저 보인다.
                        val asks = listOfNotNull(recent) + welcome.asks.map { it.question }
                        // 적기 시작해도 줄의 자리는 비워 둔다. 인사와 캐릭터가 글자 하나에 오르내리지 않는다.
                        Box(Modifier.heightIn(min = rowHeight())) {
                            // 글을 적어 둔 채로 처음 안내의 카드가 돌아와도, 카드가 누르라고 하는 예시는 그 자리에 있다.
                            androidx.compose.animation.AnimatedVisibility(input.isEmpty() || guided != null, enter = if (still) EnterTransition.None else fadeIn(tween(160)),
                                exit = if (still) ExitTransition.None else fadeOut(tween(90))) {
                                Openers(asks.take(3), welcome.examples.firstOrNull().takeIf { guided != null || asks.size < 3 }, guided, places,
                                    host.coming(LAG * 2).onSizeChanged { rest.row = it.height }, input.isEmpty() || guided == null,
                                    { if (input.isEmpty()) send(it) }, { if (input.isEmpty() || guided != null) fill(it) }) { guiding = Guided.TALK }
                            }
                        }
                    } else if (pending) Spacer(Modifier.height(rowHeight()))
                }) {
                    val tooLong = input.length > IntentModel.MAX_LENGTH
                    if (tooLong) Text("질문은 ${IntentModel.MAX_LENGTH}자까지 입력할 수 있어요.",
                        modifier = Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = colors.error)
                    if (blocked) Text("번호나 이메일처럼 보이는 내용이 있어 입력을 지웠어요. 금액이면 ‘17,000원’처럼 ‘원’을 붙여 주세요.",
                        modifier = Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = colors.error)
                    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                        Composer(input, {
                            blocked = false
                            if (it.isEmpty()) editing = null
                            input = it
                        }, !pending && !tooLong, inputFocus, guided != null, { writing = it }) { send(input, typed = true) }
                    }
                }
            }
            val mood = when {
                pending -> Mood.THINK
                cheering -> Mood.GLAD
                writing || input.isNotEmpty() -> Mood.LISTEN
                else -> Mood.REST
            }
            HostCharacter(host, mood, still, Modifier.align(Alignment.TopCenter)) { if (hanging) cheers++ else guiding = Guided.PRIVACY }
        }
    }
}

@Composable
private fun Reread(onClick: () -> Unit) = Pill("잘못 읽었나요? 외부 AI로 읽기", plain = true, onClick = onClick)

/**
 * 알아듣고 답한 질문을 외부 AI로 다시 읽어 볼 만한지. 질문으로 다시 읽으면 확인을 기다리던 카드나 묻던 말이 사라진다.
 * 인사와 쓰는 방법, 해지한 개수는 바깥의 코드에 없어 다시 읽어도 나아지지 않는다.
 */
private fun Turn.mayReread(engine: Assistant) = question != null && typed && reply.cards.isEmpty() && previous !is Topic.Talk &&
    !engine.chatted(question, reply) && !engine.asksStopped(question)

/** 감지 내역으로 답한 뒤에 그 내역이 바뀌었는지. */
private fun Turn.outdated(now: Seen) = reply.usesDetection && seen.detected != now.detected
