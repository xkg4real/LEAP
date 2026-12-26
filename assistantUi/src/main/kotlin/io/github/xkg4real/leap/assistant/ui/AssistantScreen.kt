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

// Each turn owns its draft selection, even if the same question is repeated.
private class Turn(
    val question: String, val reply: Reply, val snapshot: Any, val previous: Topic?,
    /** 바깥에서 해석한 답이면 그 회사와, 어떤 질문으로 읽었는지. 답하지 않는 주제로 읽었으면 [readAs]가 없다. */
    val provider: String? = null, val readAs: String? = null,
)

private fun AssistantLink.label() = when (this) {
    is AssistantLink.Guide -> "해지 방법 보기"
    is AssistantLink.Review -> "기록 확인하기"
    AssistantLink.Services -> "서비스 선택하기"
    AssistantLink.Records -> "내 기록 보기"
    AssistantLink.Monthly -> "정기지출 보기"
    AssistantLink.AddExpense -> "정기지출 추가하기"
    is AssistantLink.CheckSchedule -> "점검 일정 열기"
    AssistantLink.BankPlans -> "입출금 일정 보기"
    AssistantLink.Goals -> "목표 보기"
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

/** Host owns navigation and insets. Messages are scoped to this screen, never saved in a Bundle. */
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
    initialScope: String = "",
    goalContext: Pair<String, String>? = null,
    onGoal: () -> Unit = {},
    goalActionLabel: String = "목표 설정",
    onSavePlan: (() -> Unit)? = null,
    session: AssistantSession? = null,
    openPlan: Boolean = false,
    receipts: List<Payment> = emptyList(),
    router: QuestionRouter? = null,
    assets: List<AssetBalance> = emptyList(),
) {
    val conversation = session ?: remember { AssistantSession() }
    var selected by remember(initialScope) { mutableStateOf(initialScope) }
    val context = remember(selected, records, samples, signals, access, hiddenSignals, bankPlans, goalContext, receipts, assets) {
        AssistantContext(AssistantScope.from(selected), records, samples, signals, access, hiddenSignals, bankPlans, goalContext, receipts, assets)
    }
    val localCheck by produceState<Boolean?>(null) {
        value = withContext(Dispatchers.Default) { localAssistantCheck() }
    }
    val colors = MaterialTheme.colorScheme
    val spending = context.samples != null
    val snapshot = remember(context.signals, context.access, context.hiddenSignals, context.receipts) { Any() }
    val bankQuestions = remember(context.plans) { bankPrompts(context.plans) }
    val comparePay = !context.samples.isNullOrEmpty() && context.plans.any { it.kind == BankKind.SALARY }
    val engine = remember(context, today, demo) { context.engine(today, demo) }
    var generation by remember { mutableIntStateOf(0) }
    // A new receipt must not erase a question in progress. Each send captures the
    // latest engine. Clearing, changing modes or replacing the ledger resets the chat.
    key(conversation, selected, context.records, today, context.samples, demo, context.plans, context.goal, context.assets, generation) {
        var topic by remember { mutableStateOf(conversation.current(selected, today, demo)) }
        var editing by remember { mutableStateOf<Turn?>(null) }
        var input by remember { mutableStateOf("") }
        var pending by remember { mutableStateOf(false) }
        var blocked by remember { mutableStateOf(false) }
        var outside by remember { mutableStateOf(false) }
        // 답을 받지 못했어도 문장은 나갔을 수 있다. 이 대화에서는 더 이상 기기에서만 처리했다고 표시하지 않는다.
        var sentOut by remember { mutableStateOf(false) }
        var routeProblem by remember { mutableStateOf<RouteResult?>(null) }
        val history = remember { mutableStateListOf<Turn>() }
        val scope = rememberCoroutineScope()
        val focus = LocalFocusManager.current
        val inputFocus = remember { FocusRequester() }
        val scroll = rememberScrollState()
        fun ask(raw: String, previous: Topic?) {
            val question = raw.trim()
            if (question.isEmpty() || pending || raw.length > IntentModel.MAX_LENGTH) return
            input = ""
            focus.clearFocus()
            // Keep sensitive text out of Turn, the edit button and the background task.
            blocked = PrivateInput.mayContainSecret(question)
            editing = null
            routeProblem = null
            if (blocked) {
                topic = null
                conversation.clear()
                return
            }
            pending = true
            scope.launch {
                try {
                    val result = withContext(Dispatchers.Default) { engine.respond(question, previous) }
                    topic = result.topic
                    conversation.rememberTopic(selected, today, demo, result.topic)
                    if (history.size >= 20) history.removeAt(0)
                    history.add(Turn(question, result.reply, snapshot, previous))
                } finally {
                    pending = false
                }
            }
        }
        // 화면에 보여 준 문장 하나만 넘긴다. 답은 받은 코드를 기기가 아는 질문으로 바꿔 여기서 계산한다.
        fun sendOutside(turn: Turn) {
            val service = router ?: return
            if (pending || !engine.maySend(turn.question, service.trial)) return
            pending = true
            outside = true
            sentOut = true
            routeProblem = null
            scope.launch {
                try {
                    val found = try {
                        withTimeoutOrNull(SEND_TIMEOUT) { service.route(turn.question) }
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        null
                    } ?: RouteResult.Unavailable
                    if (found !is RouteResult.Found) {
                        routeProblem = found
                        return@launch
                    }
                    val readAs = routedQuestion(found)
                    val result = readAs?.let { withContext(Dispatchers.Default) { engine.respond(it, null) } }
                    topic = result?.topic
                    conversation.rememberTopic(selected, today, demo, result?.topic)
                    val reply = result?.reply ?: Reply("아직 답할 수 없는 질문이에요",
                        "정기지출, 구독, 고정비, 지난달과의 비교와 입출금 일정을 물어보세요.")
                    history[history.lastIndex] = Turn(turn.question, reply, snapshot, turn.previous, service.provider, readAs)
                } finally {
                    pending = false
                    outside = false
                }
            }
        }
        fun send(raw: String) = ask(raw, if (editing != null) editing?.previous else topic)
        LaunchedEffect(openPlan) {
            if (openPlan && initialScope.isEmpty() && context.scope == AssistantScope.ALL && !conversation.openedPlan) {
                conversation.openedPlan = true
                ask(PLAN_QUESTION, null)
            }
        }
        val last = history.lastOrNull()
        val charged = context.records.any { it.outcome == Outcome.CHARGED }
        var latestHeight by remember { mutableIntStateOf(0) }
        // Include the scroll container's bottom padding and leave breathing room above the question.
        val turnPadding = with(LocalDensity.current) { 18.dp.roundToPx() }
        LaunchedEffect(last, scroll.maxValue, latestHeight, turnPadding) {
            if (last != null && scroll.maxValue != Int.MAX_VALUE) {
                val overflow = (latestHeight + turnPadding - scroll.viewportSize).coerceAtLeast(0)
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
                    TextButton(onClick = { conversation.clear(); generation++ }, modifier = Modifier.semantics {
                        contentDescription = "대화 지우기"
                    }) { Text("지우기") }
                } else Spacer(Modifier.width(48.dp))
            }
            if (context.scope == AssistantScope.ALL) {
                Text(context.label, Modifier.align(Alignment.CenterHorizontally).padding(bottom = 8.dp),
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
            } else {
                FilledTonalButton(onClick = { conversation.clear(); selected = "" },
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(horizontal = 20.dp)
                        .heightIn(min = 48.dp).semantics { contentDescription = "${context.label} 해제하고 전체 재정 보기" },
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
                    )) {
                    Text(context.label, Modifier.weight(1f, fill = false), maxLines = 2,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                    Spacer(Modifier.width(10.dp))
                    Text("×", style = MaterialTheme.typography.titleLarge)
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp,
                    if (history.isEmpty()) Alignment.CenterVertically else Alignment.Bottom),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (!sentOut) Symbol(Mark.Lock)
                    Text((if (demo) "예시 내역" else "내 기록") + if (sentOut) " · 보낸 문장만 외부에서 해석" else " · 기기에서만 처리",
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
                    if (context.receipts.isNotEmpty()) {
                        TextButton(onClick = { send("최근 어디서 결제했어?") }) { Text("최근 어디서 결제했어?") }
                    }
                }
                if (context.scope == AssistantScope.ALL && onTryDemo != null && history.isEmpty() && !pending && input.isEmpty()) {
                    FilledTonalButton(onClick = onTryDemo, shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
                        )) {
                        Text("AI 모델 체험")
                        Spacer(Modifier.width(8.dp))
                        Arrow()
                    }
                }
                if (history.isEmpty()) Welcome(context, spending, charged, demo, context.signals.isNotEmpty(),
                    bankQuestions.isNotEmpty(), comparePay, topic, ::send)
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
                            if (turn.reply.usesDetection && turn.snapshot !== snapshot) {
                                Text("감지 내역이나 접근 상태가 변경됐어요.", color = colors.onSurfaceVariant)
                                TextButton(onClick = { ask(turn.readAs ?: turn.question, turn.previous) }, enabled = !pending && input.isEmpty()) {
                                    Text("다시 물어보기")
                                }
                            } else {
                                if (turn.provider != null) Text(
                                    "외부 AI(${turn.provider})가 " + (turn.readAs?.let { "‘$it’로 해석했어요. 답은 이 휴대폰에서 계산했어요." }
                                        ?: "앱이 답하지 않는 주제로 해석했어요."),
                                    color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
                                Answer(turn.reply, latest, onOpen, onGoal, goalActionLabel, onSavePlan)
                                if (router != null && latest && !pending && turn.provider == null && !turn.reply.understood &&
                                    context.scope in setOf(AssistantScope.ALL, AssistantScope.EXPENSE) && engine.maySend(turn.question, router.trial)
                                ) RouteOffer(turn.question, router, routeProblem) { sendOutside(turn) }
                                if (latest && !pending && turn.reply.draft == null && input.isEmpty() && context.scope != AssistantScope.UNAVAILABLE) {
                                    Related(turn, spending, charged, demo, bankQuestions, context.prompts, topic, ::send)
                                }
                            }
                        }
                    }
                }
                if (pending) {
                    Text(if (outside) "보낸 문장의 뜻을 확인하고 있어요" else "등록한 내용을 기기에서 확인하고 있어요", style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            }
            val tooLong = input.length > IntentModel.MAX_LENGTH
            if (tooLong) Text("질문은 ${IntentModel.MAX_LENGTH}자까지 입력할 수 있어요.",
                modifier = Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = colors.error)
            if (blocked) Text("민감한 정보가 포함될 수 있어 입력을 지웠어요. 번호와 이메일을 빼고 물어보세요.",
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
private fun Welcome(
    context: AssistantContext,
    spending: Boolean, charged: Boolean, demo: Boolean, hasSignals: Boolean,
    hasBankPlans: Boolean, comparePay: Boolean, topic: Topic?, send: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val prompts = if (topic != null) {
        topic.suggestions.mapIndexed { index, question ->
            val mark = when (index) {
                0 -> Mark.Chart
                1 -> Mark.Calendar
                else -> Mark.Guide
            }
            mark to question
        }
    } else if (context.scope != AssistantScope.ALL) {
        context.prompts.mapIndexed { index, question -> (if (index == 0) Mark.Chart else Mark.Calendar) to question }
    } else if (spending && !demo && !hasSignals && !hasBankPlans && !charged && context.records.isEmpty() &&
        context.samples.isNullOrEmpty() && context.receipts.isEmpty() && context.assets.isEmpty()) {
        // 기록이 하나도 없으면 기록 없이도 답할 수 있는 질문을 먼저 보여 준다.
        listOf(Mark.Guide to GUIDE_QUESTION, Mark.Message to CHARGED_QUESTION, Mark.Wallet to "이번 달 정기지출 얼마야?")
    } else buildList {
        if (charged) add(Mark.Message to "재결제 문의 문구 써줘")
        if (spending) add(Mark.Wallet to "이번 달 정기지출 얼마야?")
        if (hasBankPlans) add(Mark.Calendar to BANK_QUESTION)
        if (comparePay) add(Mark.Chart to PAY_QUESTION)
        if (spending && !demo) add(Mark.Chart to PLAN_QUESTION)
        if (context.assets.isNotEmpty()) add(Mark.Wallet to ASSET_QUESTION)
        if (spending && context.receipts.isNotEmpty()) add(Mark.Chart to COMPARE_QUESTION)
        if (hasSignals || (spending && !demo)) add(Mark.Chart to "지출을 줄이려면?")
        if (spending) {
            add(Mark.Calendar to "다음 결제는 언제야?")
            add(Mark.Chart to fixedQuestion(demo))
        }
        add(Mark.Check to "오늘 확인할 구독은?")
        add(Mark.Guide to GUIDE_QUESTION)
        if (!spending && !charged) add(Mark.Message to CHARGED_QUESTION)
    }
    Column(Modifier.semantics(mergeDescendants = true) { heading() },
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(when {
            topic != null -> "${topic.label},"
            context.scope == AssistantScope.SAVINGS && context.plans.isEmpty() && context.assets.any { it.amount > 0 } ->
                "직접 적은 예·적금 ${context.assets.count { it.amount > 0 }}개,"
            context.scope == AssistantScope.SAVINGS -> "적금 납입 일정 ${context.plans.size}건,"
            context.scope == AssistantScope.ASSET && context.assets.isNotEmpty() -> "직접 적은 자산 ${context.assets.size}개,"
            context.scope == AssistantScope.ASSET -> "CMA 이체 일정 ${context.plans.size}건,"
            context.scope == AssistantScope.BANK -> "이번 달 수입·이체 일정,"
            context.scope == AssistantScope.GOAL -> "선택한 목표에 대해"
            context.scope == AssistantScope.UNAVAILABLE -> "위의 범위를 해제해 주세요."
            hasBankPlans -> "이번 달 지출과 입출금,"
            spending -> "이번 달 지출과 구독,"
            else -> "구독 해지 후,"
        },
            textAlign = TextAlign.Center, fontWeight = FontWeight.Bold, color = colors.primary,
            style = MaterialTheme.typography.headlineMedium)
        if (prompts.isNotEmpty()) Text("무엇이 궁금하세요?", fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center, color = colors.onSurface, style = MaterialTheme.typography.headlineMedium)
    }
    if (prompts.isNotEmpty()) Suggestions(if (topic == null) "추천 질문" else "이어서 묻기") {
        val shape = RoundedCornerShape(24.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(colors.surface.copy(alpha = .86f))
            .border(1.dp, colors.outlineVariant.copy(alpha = .8f), shape)) {
            prompts.forEachIndexed { index, (mark, prompt) ->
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
        }
    }
    Text("대화 내용은 저장하지 않아요. 화면을 옮기면 비워져요.\n계좌번호나 카드번호는 입력하지 마세요.",
        textAlign = TextAlign.Center, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
}

@Composable
private fun Related(
    turn: Turn, spending: Boolean, charged: Boolean, demo: Boolean,
    bankQuestions: List<String>, scopedQuestions: List<String>, topic: Topic?, send: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val review = if (charged) "재결제 문의 문구 써줘" else "해지 방법 알려줘"
    val suggestions = when {
        topic != null -> topic.suggestions.toList()
        scopedQuestions.isNotEmpty() -> scopedQuestions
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
        Text(reply.detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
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
private fun RouteOffer(question: String, router: QuestionRouter, problem: RouteResult?, onSend: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(20.dp)
    var first by remember { mutableStateOf(router.needsConsent) }
    var details by remember { mutableStateOf(first) }
    // 동의하기 전에는 정상 앱 확인도 시작하지 않는다.
    LaunchedEffect(Unit) { if (!first) router.prepare() }
    Column(Modifier.fillMaxWidth().clip(shape).background(colors.surface.copy(alpha = .84f))
        .border(1.dp, colors.outlineVariant, shape).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("외부 AI에게 뜻을 물어볼까요?", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        Text((if (router.trial) "아래 문장만 본인 API 키로 ${router.provider}에 바로 보내요. API 요금이 들 수 있어요."
            else "아래 문장만 LEAP 서버를 거쳐 ${router.provider}에 보내요.") + " 금액과 결제 기록은 보내지 않고, 답은 이 휴대폰에서 계산해요.",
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
                    if (value.isEmpty()) Text("질문을 입력하세요", color = colors.onSurfaceVariant)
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
