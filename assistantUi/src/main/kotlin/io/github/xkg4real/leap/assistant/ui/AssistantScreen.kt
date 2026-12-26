package io.github.xkg4real.leap.assistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xkg4real.leap.assistant.*
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.InquiryDraft
import io.github.xkg4real.leap.followup.Outcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// 처음 보낼 때는 앱 확인, 세션과 해석까지 세 번 오갈 수 있다.
private const val SEND_TIMEOUT = 20_000L
private val NO_RECORD = ConversationReply(Reply("기록할 내용이 없다고 읽었어요",
    "묻는 말이나 지난 이야기, 한 번 쓴 돈으로 봤어요. 기록하려면 이름과 금액, 날짜를 함께 말해 주세요."), null)
private val UNUSED = ConversationReply(Reply("외부 AI의 답을 쓰지 않았어요",
    "문장에 없는 이름이나 금액을 골라서 버렸어요. 이름과 금액, 날짜를 나눠서 다시 말해 주세요."), null)

private fun AssistantLink.label() = when (this) {
    is AssistantLink.Guide -> "해지 방법 보기"
    is AssistantLink.Review -> "기록 확인하기"
    AssistantLink.Services -> "서비스 선택하기"
    AssistantLink.Records -> "내 기록 보기"
    AssistantLink.Monthly -> "정기지출 보기"
    AssistantLink.AddExpense -> "정기지출 추가하기"
    is AssistantLink.CheckSchedule -> "점검 일정 열기"
    AssistantLink.BankPlans -> "입출금 일정 보기"
    AssistantLink.Goals, is AssistantLink.Goal -> "목표 보기"
    is AssistantLink.Suggestion -> "$title 열기"
    AssistantLink.Assets -> "자산 보기"
    AssistantLink.Compare -> "지난달과 비교 보기"
    AssistantLink.Subscriptions -> "구독 보기"
    AssistantLink.Fixed -> "고정비 보기"
    AssistantLink.Insights -> "감지 내역 보기"
    AssistantLink.DetectionSettings -> "자동 감지 설정 보기"
    AssistantLink.RetryDetection -> "감지 기록 다시 읽기"
    AssistantLink.RestoreDetection -> "숨긴 내역 복원하기"
    is AssistantLink.SignalDetail -> when (kind) {
        SignalKind.RECHARGE -> "$name 재청구 확인하기"
        SignalKind.DUPLICATE -> "$name 중복 결제 확인하기"
        SignalKind.SEPARATE -> "$name 따로 결제 확인하기"
        SignalKind.INCREASE -> "$name 가격 인상 확인하기"
        SignalKind.RECURRING -> "$name 정기결제 확인하기"
    }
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
    onTryDemo: (() -> Unit)? = null,
    goals: List<GoalView> = emptyList(),
    advice: List<Advice> = emptyList(),
    /** 확인받은 기록을 저장한다. 없으면 대화로 기록할 수 없다. */
    onRecord: ((List<Entry>, (Recorded) -> Unit) -> Unit)? = null,
    /** 읽은 내용을 채운 입력 화면을 연다. */
    onEdit: ((Entry) -> Unit)? = null,
    onGoal: () -> Unit = {},
    goalActionLabel: String = "목표 설정",
    onSavePlan: (() -> Unit)? = null,
    session: AssistantSession? = null,
    /** 자금 계획을 물으면서 여는 화면의 이름. 같은 이름으로는 한 번만 묻는다. */
    openPlan: String? = null,
    receipts: List<Payment> = emptyList(),
    router: QuestionRouter? = null,
    assets: List<AssetBalance> = emptyList(),
) {
    val held = session ?: remember { AssistantSession() }
    // 날짜나 모드가 바뀌면 화면을 그리기 전에 비운다.
    val conversation = remember(held, today, demo) { held.apply { enter(today, demo) } }
    val localCheck by produceState<Boolean?>(null) {
        value = withContext(Dispatchers.Default) { localAssistantCheck() }
    }
    val colors = MaterialTheme.colorScheme
    val spending = samples != null
    val seen = remember(records, today, samples, bankPlans, assets, goals, signals, access, hiddenSignals, receipts) {
        Seen(listOf(records, today, samples, bankPlans, assets, goals), listOf(signals, access, hiddenSignals, receipts))
    }
    val bankQuestions = remember(bankPlans) { bankPrompts(bankPlans) }
    val comparePay = !samples.isNullOrEmpty() && bankPlans.any { it.kind == BankKind.SALARY }
    val engine = remember(seen, demo, advice) {
        Assistant(records, today, samples, demo, signals, access, hiddenSignals, bankPlans, receipts, assets, goals, advice)
    }
    // Each send captures the latest engine. Only clearing the conversation or changing modes resets it.
    key(conversation, conversation.generation) {
        val history = conversation.history
        val topic = conversation.topic
        var editing by remember { mutableStateOf<Turn?>(null) }
        var input by conversation::input
        var pending by remember { mutableStateOf(false) }
        var blocked by remember { mutableStateOf(false) }
        var outside by remember { mutableStateOf(false) }
        var routeProblem by remember { mutableStateOf<RouteResult?>(null) }
        val scope = rememberCoroutineScope()
        val focus = LocalFocusManager.current
        val inputFocus = remember { FocusRequester() }
        val scroll = rememberScrollState()
        /** 카드에 보여 준 내용만 넘긴다. [spoken]은 버튼 대신 "응"이라고 답했을 때의 말이다. */
        fun record(turn: Turn, spoken: String? = null) {
            val save = onRecord ?: return
            if (turn.state != CardState.WAITING || turn.seen.ledger != seen.ledger) return
            turn.state = CardState.SAVING
            val generation = conversation.generation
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
                if (spoken != null && conversation.generation == generation) conversation.add(Turn(spoken, if (result is Recorded.Done) Reply("기록했어요", "잘못 적었으면 ‘되돌려줘’라고 말해 주세요.")
                    else Reply("기록하지 못했어요", turn.problem.orEmpty()), seen, null))
            }
        }
        fun undo(turn: Turn, spoken: String? = null) {
            val back = turn.undo ?: return
            if (turn.state != CardState.SAVED) return
            val generation = conversation.generation
            back { done ->
                if (done) turn.state = CardState.UNDONE else turn.problem = "그 뒤에 기록이 또 바뀌어 되돌리지 못했어요. 해당 화면에서 고쳐 주세요."
                turn.undo = null
                // 기다리는 사이 대화를 지웠으면 새 대화에 답을 붙이지 않는다.
                if (conversation.generation != generation) return@back
                conversation.topic = null
                if (spoken != null) conversation.add(Turn(spoken, if (done) Reply("되돌렸어요", "기록하기 전 내용으로 돌아갔어요.")
                    else Reply("되돌리지 못했어요", turn.problem.orEmpty()), seen, null))
            }
        }
        fun ask(raw: String, previous: Topic?) {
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
            val generation = conversation.generation
            scope.launch {
                try {
                    val result = withContext(Dispatchers.Default) { engine.respond(question, previous) }
                    if (conversation.generation != generation) return@launch
                    val waiting = history.lastOrNull { it.reply.cards.isNotEmpty() }?.takeIf { it.state == CardState.WAITING }
                    when (result.act) {
                        Act.ACCEPT -> if (waiting != null && onRecord != null && waiting.seen.ledger == seen.ledger) record(waiting, question)
                            else conversation.add(Turn(question, Reply("다시 말해 주세요", "그 사이에 기록이 바뀌어 저장하지 않았어요."), seen, null))
                        Act.UNDO -> history.lastOrNull { it.state == CardState.SAVED }?.let { undo(it, question) }
                        else -> {
                            if (result.act == Act.DECLINE) waiting?.state = CardState.DECLINED
                            if (result.act == Act.REVISE) waiting?.state = CardState.REPLACED
                            conversation.topic = result.topic
                            conversation.add(Turn(question, result.reply, seen, previous))
                        }
                    }
                } finally {
                    pending = false
                }
            }
        }
        // 화면에 보여 준 문장 하나만 넘긴다. 질문이면 받은 코드를 기기가 아는 질문으로 바꾸고, 기록이면 가려 둔 금액과 날짜를 채워 여기서 답한다.
        fun sendOutside(turn: Turn, masked: MaskedSentence?) {
            val service = router ?: return
            if (pending || masked == null && !engine.maySend(turn.question, service.trial)) return
            pending = true
            outside = true
            conversation.sentOut = true
            routeProblem = null
            scope.launch {
                try {
                    val found = try {
                        withTimeoutOrNull(SEND_TIMEOUT) { if (masked != null) service.record(masked.text) else service.route(turn.question) }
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
                        history[history.lastIndex] = Turn(turn.question, result.reply, seen, turn.previous, service.provider, filled = true)
                        return@launch
                    }
                    if (found !is RouteResult.Found) {
                        routeProblem = found
                        return@launch
                    }
                    val readAs = routedQuestion(found)
                    val result = readAs?.let { withContext(Dispatchers.Default) { engine.respond(it, null) } }
                    // 기다리는 사이 대화를 지웠으면 답을 놓을 자리가 없다.
                    if (history.lastOrNull() !== turn) return@launch
                    conversation.topic = result?.topic
                    val reply = result?.reply ?: Reply("아직 답할 수 없는 질문이에요",
                        "정기지출, 구독, 고정비, 지난달과의 비교와 입출금 일정을 물어보세요.")
                    history[history.lastIndex] = Turn(turn.question, reply, seen, turn.previous, service.provider, readAs)
                } finally {
                    pending = false
                    outside = false
                }
            }
        }
        fun send(raw: String) = ask(raw, if (editing != null) editing?.previous else topic)
        LaunchedEffect(openPlan) {
            if (openPlan != null && conversation.openedPlan != openPlan) {
                conversation.openedPlan = openPlan
                ask(PLAN_QUESTION, null)
            }
        }
        val last = history.lastOrNull()
        val charged = records.any { it.outcome == Outcome.CHARGED }
        var latestHeight by remember { mutableIntStateOf(0) }
        // Include the scroll container's bottom padding and leave breathing room above the question.
        val turnPadding = with(LocalDensity.current) { 18.dp.roundToPx() }
        // "외부 AI로 읽기"를 누르면 보낼 문장과 버튼이 가려지지 않게 끌어올린다.
        var reread by remember(last) { mutableStateOf(false) }
        var offerHeight by remember(last) { mutableIntStateOf(0) }
        val shownHeight = if (reread) offerHeight else latestHeight
        LaunchedEffect(last, scroll.maxValue, shownHeight, turnPadding) {
            if (last != null && scroll.maxValue != Int.MAX_VALUE) {
                val overflow = (shownHeight + turnPadding - scroll.viewportSize).coerceAtLeast(0)
                scroll.scrollTo((scroll.maxValue - overflow).coerceAtLeast(0))
            }
        }
        Column(modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "뒤로" }) {
                    Arrow(back = true)
                }
                Text("LEAP AI", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, color = colors.onSurface, textAlign = TextAlign.Center)
                if (history.isNotEmpty() || topic != null || pending || input.isNotEmpty() || blocked) {
                    TextButton(onClick = { conversation.clear() }, modifier = Modifier.semantics {
                        contentDescription = "대화 지우기"
                    }) { Text("지우기") }
                } else Spacer(Modifier.width(48.dp))
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp,
                    if (history.isEmpty()) Alignment.CenterVertically else Alignment.Bottom),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (!conversation.sentOut) Symbol(Mark.Lock)
                    Text((if (demo) "예시 내역" else "내 기록") + if (conversation.sentOut) " · 보낸 문장만 외부에서 해석" else " · 기기에서만 처리",
                        style = MaterialTheme.typography.labelLarge.copy(
                            lineBreak = androidx.compose.ui.text.style.LineBreak.Heading,
                        ), textAlign = TextAlign.Center, color = colors.onSurfaceVariant)
                }
                if (history.isEmpty()) {
                    Text(when (localCheck) {
                        null -> "질문 처리 점검 중…"
                        true -> "질문 처리 점검 완료 · " +
                            if (router != null && router.trial == demo) "외부 AI는 보내기를 누를 때만 사용" else "외부 AI를 쓰지 않아요"
                        false -> "질문 처리 점검 실패 · 금액을 직접 확인하세요"
                    }, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center,
                        color = if (localCheck == false) colors.error else colors.onSurfaceVariant)
                    if (receipts.isNotEmpty()) {
                        TextButton(onClick = { send("최근 어디서 결제했어?") }) { Text("최근 어디서 결제했어?") }
                    }
                }
                if (onTryDemo != null && history.isEmpty() && !pending && input.isEmpty()) {
                    FilledTonalButton(onClick = onTryDemo, shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
                        )) {
                        Text("AI 모델 체험")
                        Spacer(Modifier.width(8.dp))
                        Arrow()
                    }
                }
                if (history.isEmpty()) Welcome(buildList {
                    val blank = spending && !demo && signals.isEmpty() && bankPlans.isEmpty() && !charged && records.isEmpty() &&
                        samples.isNullOrEmpty() && receipts.isEmpty() && assets.isEmpty()
                    if (blank) {
                        // 기록이 하나도 없으면 기록 없이도 답할 수 있는 질문을 먼저 보여 준다.
                        add(Mark.Guide to GUIDE_QUESTION)
                        add(Mark.Message to CHARGED_QUESTION)
                        return@buildList
                    }
                    if (charged) add(Mark.Message to "재결제 문의 문구 써줘")
                    if (advice.isNotEmpty()) add(Mark.Check to FIRST_QUESTION)
                    if (signals.isNotEmpty()) add(Mark.Chart to "지출을 줄이려면?")
                    if (spending) add(Mark.Wallet to "이번 달 정기지출 얼마야?")
                    if (spending && !demo) add(Mark.Chart to PLAN_QUESTION)
                    if (assets.isNotEmpty()) add(Mark.Wallet to ASSET_QUESTION)
                    if (goals.isNotEmpty()) add(Mark.Chart to "목표 진행 상황 보여줘")
                    if (spending && receipts.isNotEmpty()) add(Mark.Chart to COMPARE_QUESTION)
                    if (spending) add(Mark.Calendar to "다음 결제는 언제야?")
                    if (comparePay) add(Mark.Chart to PAY_QUESTION)
                    if (bankPlans.isNotEmpty()) add(Mark.Calendar to BANK_QUESTION)
                    if (signals.isEmpty() && spending && !demo) add(Mark.Chart to "지출을 줄이려면?")
                    if (spending) add(Mark.Chart to fixedQuestion(demo))
                    add(Mark.Check to "오늘 확인할 구독은?")
                    add(Mark.Guide to GUIDE_QUESTION)
                    if (!spending && !charged) add(Mark.Message to CHARGED_QUESTION)
                }, if (onRecord != null && spending) listOf("넷플릭스 17,000원 매달 5일", "월급 300만원 25일", "예금 500만원 있어") else emptyList(), ::send) {
                    input = it
                    inputFocus.requestFocus()
                }
                history.forEachIndexed { index, turn ->
                    key(turn) {
                        val latest = index == history.lastIndex
                        Column(Modifier.fillMaxWidth().onSizeChanged { if (latest) latestHeight = it.height },
                            verticalArrangement = Arrangement.spacedBy(18.dp)) {
                            Row(Modifier.align(Alignment.End).padding(start = 24.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                if (input.isEmpty() && !pending) {
                                    TextButton(onClick = {
                                        blocked = false
                                        editing = turn
                                        input = turn.question
                                        inputFocus.requestFocus()
                                    }, modifier = Modifier.semantics { contentDescription = "질문 수정하기" }) {
                                        Text("수정", color = colors.onSurfaceVariant)
                                    }
                                }
                                Text(turn.question, modifier = Modifier.weight(1f, fill = false)
                                    .background(colors.primaryContainer, RoundedCornerShape(22.dp, 22.dp, 6.dp, 22.dp))
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                    style = MaterialTheme.typography.bodyLarge, color = colors.onPrimaryContainer)
                            }
                            val moved = turn.seen.ledger != seen.ledger
                            if (turn.reply.usesDetection && turn.seen.detected != seen.detected) {
                                Text("감지 내역이나 접근 상태가 변경됐어요.", color = colors.onSurfaceVariant)
                                TextButton(onClick = { ask(turn.readAs ?: turn.question, turn.previous) }, enabled = !pending && input.isEmpty()) {
                                    Text("다시 물어보기")
                                }
                            } else {
                                if (turn.provider != null) Text(
                                    "외부 AI(${turn.provider})가 " + (if (turn.filled) "문장을 읽었어요. 금액과 날짜는 이 휴대폰에서 채웠어요." else turn.readAs?.let { "‘$it’로 해석했어요. 답은 이 휴대폰에서 계산했어요." }
                                        ?: "앱이 답하지 않는 주제로 해석했어요."),
                                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                else turn.reply.readAs?.let {
                                    Text("‘$it’로 읽었어요.", color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                }
                                if (moved && turn.reply.fromLedger) Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("이 답 뒤에 기록이 바뀌었어요.", Modifier.weight(1f), color = colors.onSurfaceVariant,
                                        style = MaterialTheme.typography.bodyMedium)
                                    if (latest) TextButton(onClick = { ask(turn.readAs ?: turn.question, turn.previous) }, enabled = !pending && input.isEmpty()) {
                                        Text("다시 물어보기")
                                    }
                                }
                                Answer(turn.reply, latest, onOpen, onGoal, goalActionLabel, onSavePlan)
                                if (turn.reply.cards.isNotEmpty()) Cards(turn, moved, onRecord != null && !pending,
                                    record = { record(turn) }, undo = { undo(turn) },
                                    decline = {
                                        turn.state = CardState.DECLINED
                                        if (latest) conversation.topic = null
                                    }, again = { ask(turn.question, turn.previous) },
                                    edit = turn.reply.cards.singleOrNull()?.entry?.takeIf { it.editable }?.let { entry -> onEdit?.let { open -> { open(entry) } } })
                                if (latest && !pending && turn.reply.choices.isNotEmpty()) FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    turn.reply.choices.forEach { choice -> Choice(choice) { send(choice) } }
                                }
                                if (router != null && latest && !pending && turn.provider == null && turn.state == CardState.WAITING) {
                                    // 되묻는 말에 답한 것은 앞에서 말한 기록에 딸린 말이라 따로 맡기지 않는다.
                                    val mayRecord = router.records && router.trial == demo && turn.previous !is Topic.Talk
                                    val whole = remember(turn, engine, mayRecord) { if (mayRecord) engine.mask(turn.question, router.trial) else null }
                                    // 가리지 못한 숫자가 있으면 질문으로도 내보내지 않는다.
                                    val sendable = engine.maySend(turn.question, router.trial) && (!mayRecord || whole != null)
                                    val masked = whole?.takeIf { it.hasFigures || !sendable }
                                    when {
                                        masked != null && (reread || !turn.reply.understood) -> RouteOffer(masked.text, router, routeProblem, Modifier.onSizeChanged { offerHeight = it.height }, record = true) { sendOutside(turn, masked) }
                                        masked != null -> TextButton(onClick = { reread = true }, modifier = Modifier.heightIn(min = 48.dp)) { Text("잘못 읽었나요? 외부 AI로 읽기") }
                                        !turn.reply.understood && sendable -> RouteOffer(turn.question, router, routeProblem) { sendOutside(turn, null) }
                                        !turn.reply.understood && mayRecord -> Text("가리지 못한 숫자나 표현이 있어 외부 AI에 보낼 수 없어요. 금액에 ‘원’을 붙이고 번호는 빼 주세요.",
                                            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                    }
                                }
                                if (latest && !pending && turn.reply.draft == null && turn.reply.choices.isEmpty() && turn.reply.cards.isEmpty() &&
                                    input.isEmpty() && topic !is Topic.Talk && !reread) {
                                    Related(turn, spending, charged, demo, bankQuestions, topic, ::send)
                                }
                            }
                        }
                    }
                }
                if (pending) {
                    Text(if (outside) "보낸 문장의 뜻을 확인하고 있어요" else "기기에서 확인하고 있어요", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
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
                }, !pending && !tooLong, inputFocus) { send(input) }
            }
        }
    }
}

private enum class Mark { Lock, Wallet, Calendar, Chart, Check, Guide, Message }

@Composable
private fun Symbol(mark: Mark) {
    val colors = MaterialTheme.colorScheme
    val color = when (mark) {
        Mark.Lock -> colors.onSurfaceVariant
        Mark.Check, Mark.Chart -> colors.secondary
        else -> colors.primary
    }
    Canvas(Modifier.size(if (mark == Mark.Lock) 17.dp else 21.dp)) {
        val unit = size.width / 24f
        val pen = Stroke(1.9f * unit, cap = StrokeCap.Round)
        fun line(x: Int, y: Int, x2: Int, y2: Int) =
            drawLine(color, Offset(x * unit, y * unit), Offset(x2 * unit, y2 * unit), pen.width, pen.cap)
        fun box(x: Int, y: Int, w: Int, h: Int) = drawRoundRect(color,
            Offset(x * unit, y * unit), Size(w * unit, h * unit), CornerRadius(2 * unit), style = pen)
        when (mark) {
            Mark.Lock -> {
                box(5, 10, 14, 11)
                drawArc(color, 180f, 180f, false, Offset(8 * unit, 2 * unit), Size(8 * unit, 12 * unit), style = pen)
                line(8, 8, 8, 10)
                line(16, 8, 16, 10)
                line(12, 15, 12, 16)
            }
            Mark.Wallet -> {
                box(3, 6, 18, 14)
                line(5, 4, 17, 3)
                line(16, 13, 18, 13)
            }
            Mark.Calendar -> {
                box(3, 5, 18, 16)
                line(8, 3, 8, 7)
                line(16, 3, 16, 7)
                line(3, 10, 21, 10)
                drawCircle(color, 1.6f * unit, Offset(9 * unit, 15 * unit))
            }
            Mark.Chart -> {
                line(3, 21, 21, 21)
                line(6, 16, 6, 13)
                line(12, 16, 12, 9)
                line(18, 16, 18, 4)
            }
            Mark.Check -> {
                drawCircle(color, 9 * unit, style = pen)
                line(8, 12, 11, 15)
                line(11, 15, 16, 9)
            }
            Mark.Guide -> {
                box(5, 3, 14, 18)
                line(9, 8, 15, 8)
                line(9, 12, 15, 12)
                line(9, 16, 12, 16)
            }
            Mark.Message -> {
                box(3, 5, 18, 14)
                line(4, 7, 12, 13)
                line(12, 13, 20, 7)
            }
        }
    }
}

private fun fixedQuestion(demo: Boolean) = if (demo) "고정비가 왜 늘었어?" else "이번 달 고정비 얼마야?"

private const val GUIDE_QUESTION = "넷플릭스 해지 방법 알려줘"
private const val CHARGED_QUESTION = "해지했는데 또 결제됐어"

@Composable
private fun Welcome(prompts: List<Pair<Mark, String>>, examples: List<String>, send: (String) -> Unit, fill: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Text(if (examples.isEmpty()) "무엇이 궁금하세요?" else "묻거나, 말로 기록하세요", Modifier.semantics { heading() },
        fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, color = colors.onSurface, style = MaterialTheme.typography.headlineMedium)
    if (examples.isNotEmpty()) Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("이렇게 말하면 확인한 뒤 기록해요", style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // 예시 금액을 그대로 기록하지 않게 보내지 않고 입력란에만 넣는다.
            examples.forEach { example -> Choice(example, label = "$example 입력란에 넣기") { fill(example) } }
        }
    }
    var all by remember { mutableStateOf(false) }
    if (prompts.isNotEmpty()) Suggestions("추천 질문") {
        val shape = RoundedCornerShape(24.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(colors.surface.copy(alpha = .86f))
            .border(1.dp, colors.outlineVariant.copy(alpha = .8f), shape)) {
            (if (all) prompts else prompts.take(SHOWN_PROMPTS)).forEachIndexed { index, (mark, prompt) ->
                if (index > 0) HorizontalDivider(Modifier.padding(start = 52.dp, end = 18.dp),
                    color = colors.outlineVariant.copy(alpha = .66f))
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { send(prompt) }
                    .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Symbol(mark)
                    Text(prompt, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium, color = colors.onSurface)
                    Arrow()
                }
            }
            if (!all && prompts.size > SHOWN_PROMPTS) TextButton(onClick = { all = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text("질문 ${prompts.size - SHOWN_PROMPTS}개 더 보기")
            }
        }
    }
    Text("대화는 저장하지 않아요. 앱을 닫으면 사라져요.\n계좌번호나 카드번호는 입력하지 마세요.",
        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
}

private const val SHOWN_PROMPTS = 5

@Composable
private fun Choice(text: String, label: String? = null, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Box(Modifier.clip(shape).background(colors.primaryContainer.copy(alpha = .72f))
        .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
        .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Text(text, color = colors.onPrimaryContainer, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

/** 저장할 내용을 모두 보여 주고 한 번 확인받는다. 저장한 뒤에는 같은 자리에서 되돌릴 수 있다. */
@Composable
private fun Cards(
    turn: Turn, moved: Boolean, enabled: Boolean, record: () -> Unit, undo: () -> Unit, decline: () -> Unit, again: () -> Unit, edit: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    val cards = turn.reply.cards
    Column(Modifier.fillMaxWidth().background(colors.surface.copy(alpha = .86f), shape)
        .border(1.dp, colors.outlineVariant, shape).padding(18.dp).testTag("record-card"),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        cards.forEachIndexed { index, card ->
            if (index > 0) HorizontalDivider(color = colors.outlineVariant.copy(alpha = .66f))
            Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(card.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                for ((label, value) in card.rows) FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, Modifier.padding(end = 12.dp), color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge)
                    Text(value, color = colors.onSurface, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                }
            }
        }
        val status = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
        when (turn.state) {
            CardState.WAITING -> if (moved) {
                Text("그 사이에 기록이 바뀌었어요.", status, color = colors.onSurfaceVariant)
                FilledTonalButton(onClick = again, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text("다시 읽기") }
            } else {
                Button(onClick = record, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)) {
                    Text(when {
                        cards.all { it.entry is Entry.Remove } -> if (cards.size > 1) "${cards.size}건 지우기" else "지우기"
                        cards.size > 1 -> "${cards.size}건 기록하기"
                        else -> "기록하기"
                    })
                }
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(onClick = decline, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text("안 할래요") }
                    if (edit != null) TextButton(onClick = edit, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text("화면에서 고치기") }
                }
            }
            CardState.SAVING -> Text("저장하고 있어요", status, color = colors.onSurfaceVariant)
            CardState.SAVED -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Symbol(Mark.Check)
                Text(turn.problem ?: if (cards.all { it.entry is Entry.Remove }) "지웠어요" else "기록했어요", status.weight(1f), color = colors.onSurface, fontWeight = FontWeight.SemiBold)
                if (turn.undo != null) TextButton(onClick = undo, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text("되돌리기") }
            }
            CardState.UNDONE -> Text("되돌렸어요", status, color = colors.onSurfaceVariant)
            CardState.DECLINED -> Text("기록하지 않았어요", status, color = colors.onSurfaceVariant)
            CardState.REPLACED -> Text("아래에서 고친 내용을 확인해 주세요", color = colors.onSurfaceVariant)
            CardState.FAILED -> {
                Text(turn.problem.orEmpty(), status, color = colors.error)
                FilledTonalButton(onClick = again, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp)) { Text("다시 읽기") }
            }
        }
    }
}

/** 입력 화면이 있는 기록. 확인 표시와 삭제는 고칠 값이 없다. */
private val Entry.editable get() = this is Entry.Charge || this is Entry.Plan || this is Entry.Asset || this is Entry.Stop

/** 저장한 기록에서 계산한 답. 기록이 바뀌면 숫자가 달라질 수 있다. */
private val Reply.fromLedger get() = cards.isEmpty() && (plan != null || link != null && link !is AssistantLink.Guide &&
    link != AssistantLink.Services && link != AssistantLink.AddExpense && (title + detail).any { it.isDigit() })

@Composable
private fun Related(
    turn: Turn, spending: Boolean, charged: Boolean, demo: Boolean,
    bankQuestions: List<String>, topic: Topic?, send: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val review = if (charged) "재결제 문의 문구 써줘" else "해지 방법 알려줘"
    val suggestions = when {
        topic != null && topic.suggestions.isNotEmpty() -> topic.suggestions.toList()
        turn.reply.link == AssistantLink.BankPlans && bankQuestions.isNotEmpty() ->
            bankQuestions + listOf(BANK_QUESTION, "이번 달 정기지출 얼마야?")
        turn.reply.link == AssistantLink.Monthly && bankQuestions.isNotEmpty() ->
            listOf("다음 결제는 언제야?", BANK_QUESTION, "지출을 줄이려면?")
        turn.reply.link == AssistantLink.AddExpense -> listOf(GUIDE_QUESTION, CHARGED_QUESTION)
        !spending -> listOf("오늘 확인할 구독은?", review, "내 해지 기록 보여줘")
        turn.reply.link == AssistantLink.Subscriptions ->
            listOf(YEAR_QUESTION, "이번 달 정기지출 얼마야?", "지출을 줄이려면?")
        turn.reply.usesDetection ->
            listOf("정기결제 감지 내역 보여줘", "가격 인상된 구독 있어?", "중복 결제 있어?")
        !demo && turn.reply.link == AssistantLink.Monthly ->
            listOf("다음 결제는 언제야?", YEAR_QUESTION, "지출을 줄이려면?")
        turn.reply.link == AssistantLink.Monthly -> listOf("다음 결제는 언제야?", fixedQuestion(demo), "구독료는 얼마야?")
        turn.reply.link == AssistantLink.Records || turn.reply.link is AssistantLink.Review ->
            listOf(review, "오늘 확인할 구독은?", "다음 결제는 언제야?")
        else -> listOf("이번 달 정기지출 얼마야?", "오늘 확인할 구독은?", "구독료는 얼마야?")
    }
    Suggestions(topic?.let { "${it.label} 이어서 묻기" } ?: "관련 질문") {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            suggestions.filterNot { it == turn.question }.take(2).forEach { prompt ->
                TextButton(onClick = { send(prompt) },
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                    colors = ButtonDefaults.textButtonColors(containerColor = colors.surfaceVariant.copy(alpha = .68f),
                        contentColor = colors.onSurface)) { Text(prompt) }
            }
        }
    }
}

@Composable
private fun Suggestions(title: String, content: @Composable () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(true) }
    val action = if (expanded) "접기" else "펼치기"
    Column {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = action) { expanded = !expanded }
            .semantics { stateDescription = if (expanded) "펼쳐짐" else "접힘" }
            .heightIn(min = 48.dp).padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            Text(action, style = MaterialTheme.typography.labelLarge, color = colors.primary)
        }
        if (expanded) content()
    }
}

@Composable
private fun Answer(
    reply: Reply, latest: Boolean, onOpen: (AssistantLink) -> Unit,
    onGoal: () -> Unit, goalActionLabel: String, onSavePlan: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(180)) }
    Column(Modifier.fillMaxWidth().graphicsLayer {
        alpha = reveal.value
        translationY = 6.dp.toPx() * (1 - reveal.value)
    }.semantics { if (latest) liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(reply.title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold, color = colors.onSurface)
        val plan = reply.plan
        if (plan != null) {
            PlanCard(plan, reply.detail, goalActionLabel, onGoal, onSavePlan)
            return@Column
        }
        if (reply.detail.isNotEmpty()) Text(reply.detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
            lineHeight = 26.sp)
        reply.inquiry?.let { Draft(it) }
        reply.link?.let { link ->
            val shape = RoundedCornerShape(16.dp)
            Row(Modifier.fillMaxWidth().clip(shape).background(colors.surface.copy(alpha = .84f))
                .border(1.dp, colors.outlineVariant, shape)
                .clickable(role = Role.Button) { onOpen(link) }
                .heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(link.label(), Modifier.weight(1f), color = colors.primary, fontWeight = FontWeight.SemiBold)
                Arrow()
            }
        }
    }
}

/** 보낼 문장을 그대로 보여 주고 한 번씩 허락받는다. 계속 허용하는 선택은 두지 않는다. 처음에는 받는 곳과 조건에 먼저 동의를 받는다. */
@Composable
private fun RouteOffer(question: String, router: QuestionRouter, problem: RouteResult?, modifier: Modifier = Modifier, record: Boolean = false, onSend: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    var first by remember { mutableStateOf(router.needsConsent) }
    var details by remember { mutableStateOf(first) }
    // 동의하기 전에는 정상 앱 확인도 시작하지 않는다.
    LaunchedEffect(Unit) { if (!first) router.prepare() }
    Column(modifier.fillMaxWidth().clip(shape).background(colors.surface.copy(alpha = .84f))
        .border(1.dp, colors.outlineVariant, shape).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(if (record) "외부 AI에게 맡겨 볼까요?" else "외부 AI에게 뜻을 물어볼까요?", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        Text((if (router.trial) "아래 문장만 본인 API 키로 ${router.provider}에 바로 보내요. API 요금이 들 수 있어요."
            else "아래 문장만 LEAP 서버를 거쳐 ${router.provider}에 보내요.") + if (record) " 금액과 날짜는 번호로 바꿨고, 실제 값은 이 휴대폰에서 채워요. 항목 이름은 가려지지 않으니 보내기 전에 확인해 주세요."
            else " 금액과 결제 기록은 보내지 않고, 답은 이 휴대폰에서 계산해요.",
            style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        Text("“$question”", style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        if (details) for ((title, text) in router.terms) Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
        }
        if (problem != null) Text(
            when (problem) {
                RouteResult.Limit -> "오늘 보낼 수 있는 횟수를 모두 썼어요. 추천 질문은 계속 쓸 수 있어요."
                is RouteResult.Failed -> problem.reason
                else -> "지금은 확인하지 못했어요. 인터넷 연결을 확인하고 다시 보내 주세요."
            },
            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = colors.error)
        if (problem != RouteResult.Limit) FilledTonalButton(onClick = {
            if (first) {
                router.agree()
                first = false
                details = false
            }
            onSend()
        }, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (first) "동의하고 보내기" else "이 문장 보내기")
        }
        if (router.terms.isNotEmpty() && !first) TextButton(onClick = { details = !details }, modifier = Modifier.heightIn(min = 48.dp)) {
            Text(if (details) "자세한 내용 접기" else "받는 곳과 보관 기간 보기")
        }
    }
}

@Composable
private fun PlanCard(
    plan: MonthlyPlan, limits: String, goalLabel: String, onGoal: () -> Unit, onSavePlan: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(colors.surface.copy(alpha = .86f), shape)
        .border(1.dp, colors.outlineVariant, shape).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (plan.savings != null || plan.cma != null) {
            Text("적금·CMA에 배정한 금액", color = colors.onSurfaceVariant)
            Text(won((plan.savings ?: 0L) + (plan.cma ?: 0L)), style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold, color = colors.primary)
            HorizontalDivider(color = colors.outlineVariant)
        }
        val short = plan.unallocated < 0
        Text(if (short) "월급을 초과한 금액" else "생활비를 빼기 전 남는 금액", color = colors.onSurfaceVariant)
        Text(won(kotlin.math.abs(plan.unallocated)), style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold, color = if (short) colors.error else colors.onSurface)
        Text(limits, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val actionPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp)
            Button(onClick = onGoal, contentPadding = actionPadding,
                modifier = Modifier.heightIn(min = 48.dp)) { Text(goalLabel) }
            FilledTonalButton(onClick = { expanded = !expanded }, contentPadding = actionPadding,
                modifier = Modifier.heightIn(min = 48.dp)) {
                Text(if (expanded) "계산 근거 접기" else "계산 근거 보기")
            }
        }
        if (expanded) {
            for ((label, amount) in listOf("월급" to plan.salary, "정기지출" to plan.expenses,
                "적금 납입" to plan.savings, "CMA 이체" to plan.cma)) {
                FlowRow(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(label, Modifier.padding(end = 8.dp), color = colors.onSurfaceVariant)
                    val value = when {
                        amount == null -> "미등록"
                        label == "월급" -> won(amount)
                        else -> "− ${won(amount)}"
                    }
                    Text(value, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                }
            }
        }
        if (onSavePlan != null) {
            TextButton(onClick = onSavePlan, modifier = Modifier.heightIn(min = 48.dp)) { Text("공간에 계산 저장") }
        }
    }
}

@Composable
private fun Draft(inquiry: InquiryDraft) {
    var polished by remember(inquiry) { mutableStateOf(false) }
    val draft = if (polished) inquiry.polished else inquiry.original
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Text(draft, Modifier.background(colors.surfaceVariant.copy(alpha = .68f), RoundedCornerShape(16.dp)).padding(16.dp),
        style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
    Text(if (polished) "서비스 이름과 날짜는 그대로 두고 요청 문장만 다듬었어요."
        else "요청 문장을 조금 더 정중하게 바꿀 수 있어요.",
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    FlowRow {
        TextButton(onClick = { polished = !polished }) {
            Text(if (polished) "원문 보기" else "문장 다듬기")
        }
        TextButton(onClick = {
            val clip = ClipData.newPlainText("문의 초안", draft)
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
            context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
            Toast.makeText(context, "초안을 복사했어요", Toast.LENGTH_SHORT).show()
        }) { Text("초안 복사") }
    }
}

@Composable
private fun Composer(value: String, change: (String) -> Unit, enabled: Boolean, focus: FocusRequester, submit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ready = enabled && value.isNotBlank()
    var focused by remember { mutableStateOf(false) }
    val highlight by animateFloatAsState(if (focused) 1f else 0f, tween(160), label = "input focus")
    val shape = RoundedCornerShape(29.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
        .background(colors.surface, shape)
        .border(1.dp, lerp(colors.outlineVariant, colors.primary, highlight), shape)
        .padding(start = 18.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(value, change, modifier = Modifier.weight(1f).testTag("assistant-input")
            .focusRequester(focus).onFocusChanged { focused = it.isFocused }
            .onPreviewKeyEvent {
                if (ready && it.key == Key.Enter && it.type == KeyEventType.KeyDown) {
                    submit()
                    true
                } else false
            }
            .semantics { contentDescription = "질문 입력" }, singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.onSurface),
            cursorBrush = SolidColor(colors.primary),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, autoCorrectEnabled = false),
            keyboardActions = KeyboardActions(onSend = { submit() }),
            decorationBox = { inner ->
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text("묻거나 기록할 내용을 적어 주세요", color = colors.onSurfaceVariant, maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    inner()
                }
            })
        IconButton(onClick = submit, enabled = ready,
            modifier = Modifier.semantics { contentDescription = "보내기" }) {
            Box(Modifier.size(39.dp).background(if (ready) colors.primary else colors.primaryContainer, CircleShape),
                contentAlignment = Alignment.Center) {
                val tint = if (ready) colors.onPrimary else colors.primary
                Canvas(Modifier.size(21.dp)) {
                    val mid = center
                    val d = size.width * .3f
                    drawLine(tint, mid + Offset(0f, d), mid - Offset(0f, d), 2.dp.toPx(), StrokeCap.Round)
                    for (sign in listOf(-1, 1)) drawLine(tint, mid - Offset(0f, d),
                        mid + Offset(sign * d, 0f), 2.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun Arrow(back: Boolean = false) {
    val color = if (back) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.primary
    Canvas(Modifier.size(if (back) 25.dp else 20.dp)) {
        val d = size.width * .21f
        val x = if (back) d else -d
        drawPath(Path().apply {
            moveTo(center.x + x / 2, center.y - d)
            lineTo(center.x - x / 2, center.y)
            lineTo(center.x + x / 2, center.y + d)
        }, color, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
    }
}
