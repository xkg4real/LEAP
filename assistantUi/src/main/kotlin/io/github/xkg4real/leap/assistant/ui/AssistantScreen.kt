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
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.declinesBudgetDraft
import io.github.xkg4real.leap.agent.original
import io.github.xkg4real.leap.agent.Noticed
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.agent.Spent
import io.github.xkg4real.leap.agent.noticed
import io.github.xkg4real.leap.agent.questionOnly
import io.github.xkg4real.leap.assistant.*
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.cancel.CancelStage
import io.github.xkg4real.leap.cancel.answersBiller
import io.github.xkg4real.leap.cancel.answersCancel
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import java.time.LocalTime
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

// 처음 보낼 때는 앱 확인, 세션과 해석까지 세 번 오갈 수 있다.
private const val SEND_TIMEOUT = 20_000L
private val NO_RECORD = ConversationReply(Reply("기록할 내용이 없다고 읽었어요",
    "묻는 말이나 지난 이야기, 한 번 쓴 돈으로 봤어요. 기록하려면 이름과 금액, 날짜를 함께 말해 주세요."), null)
private val UNUSED = ConversationReply(Reply("외부 AI의 답을 쓰지 않았어요",
    "문장에 없는 이름이나 금액을 골라서 버렸어요. 이름과 금액, 날짜를 나눠서 다시 말해 주세요."), null)
/** 비서에게 하는 말은 사정을 함께 적어 길어질 수 있다. */
private const val MAX_ENTRUSTED = 600
private val UNREAD = AgentOutcome.Failed("감지 내역을 읽지 못해 결제한 곳의 이름을 가릴 수 없어서 보내지 않았어요. 감지 설정에서 다시 읽어 주세요", sent = false)
/** 읽는 동안 떠난 화면은 새 내역을 받지 못한다. 이만큼만 기다린다. */
private const val CATCH_UP = 1_000L
private val TOO_LONG = ConversationReply(Reply("앱은 긴 말을 읽지 못해요",
    "${IntentModel.MAX_LENGTH}자 안으로 짧게 적으면 비서 없이도 답할 수 있어요."), null)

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
    /** 비서를 켜는 화면을 연다. 켤 수 없는 앱이거나 비서가 이미 켜져 있으면 null이다. */
    onConnect: (() -> Unit)? = null,
    /** 전에 켰던 비서가 안내하는 글이 바뀌어 꺼져 있다. */
    lapsed: Boolean = false,
    /** 안내 창에서 그 화면을 여는 단추의 이름. 없으면 본인 키를 연결하는 앱이고, 연결하기 전에만 단추를 둔다. */
    connectLabel: String? = null,
    goals: List<GoalView> = emptyList(),
    /** 답에는 쓰지 않지만 비서가 고치자고 할 수 있어 바뀌었는지 본다. */
    tasks: List<CheckTask> = emptyList(),
    advice: List<Advice> = emptyList(),
    /** 확인받은 기록을 저장한다. 없으면 대화로 기록할 수 없다. */
    onRecord: ((List<Entry>, (Recorded) -> Unit) -> Unit)? = null,
    /** 읽은 내용을 채운 입력 화면을 연다. 그 화면에서 저장하면 저장한 내용과 되돌리기를 돌려받아 카드에 남긴다. */
    onEdit: ((Entry, saved: (Card, undo: ((Boolean) -> Unit) -> Unit) -> Unit) -> Unit)? = null,
    /** 해지 카드가 앱에 부탁하는 일. 없으면 카드를 그리지 않는다. */
    cancel: CancelHost? = null,
    onGoal: () -> Unit = {},
    goalActionLabel: String = "목표 설정",
    onSavePlan: (() -> Unit)? = null,
    /** 남겨 둘 돈과 월 한도만 채운 자동 점검 설정 화면을 연다. 저장은 그 화면에서 확인받는다. */
    onRuleDraft: ((String) -> Unit)? = null,
    onWatchDraft: ((Long, Long) -> Unit)? = null,
    onCompoundWatchDraft: ((CompoundWatchDraft) -> Unit)? = null,
    onFlexibleWatchDraft: ((FlexibleWatchDraft) -> Unit)? = null,
    onPurchaseDraft: ((Long) -> Unit)? = null,
    onBudget: ((io.github.xkg4real.leap.agent.BudgetDraft, io.github.xkg4real.leap.agent.BudgetView) -> Unit)? = null,
    session: AssistantSession? = null,
    /** 자금 계획을 물으면서 여는 화면의 이름. 같은 이름으로는 한 번만 묻는다. */
    openPlan: String? = null,
    /** 오늘 먼저 살펴본 것을 대화에 넣으면서 여는 화면의 이름. */
    openReview: String? = null,
    receipts: List<Payment> = emptyList(),
    router: QuestionRouter? = null,
    /** 기록을 보고 답하는 비서. 연결하고 동의한 동안에만 있다. 없으면 기기가 모두 답한다. */
    secretary: Secretary? = null,
    /** 비서에게 보여 줄 지금 기록. 감지 내역을 읽는 중이면 기다린다. 읽지 못해 가려야 할 이름을 모르면 null이다. */
    book: suspend (Share) -> AgentBook? = { error("비서에게 보여 줄 기록이 없어요") },
    /** 지금 [book]이 보는 감지 내역과 가리는 이름. 없으면 화면이 받은 결제에서 얻는다. */
    noticed: Noticed? = null,
    /** 감지 내역을 아직 읽지 못해 밖으로 보낼 문장에서 가릴 이름을 모른다. */
    unread: Boolean = access == DetectionAccess.LOADING || access == DetectionAccess.FAILED,
    /** 비서가 오늘 먼저 살펴본 내용. 아직 살펴보지 않았으면 null이다. */
    daily: AgentOutcome.Reviewed? = null,
    /** 먼저 살펴볼 때의 [noticed]. 모르면 그 글은 비서에게 다시 알려 주지 않는다. */
    dailyNoticed: Noticed? = null,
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
    val own = rememberCoroutineScope()
    val held = session ?: remember { AssistantSession(own) }
    // 날짜나 모드가 바뀌면 화면을 그리기 전에 비운다. 비서가 바뀌면 하던 요청을 멈춘다.
    val conversation = remember(held, today, demo, secretary) {
        held.apply {
            enter(today, demo)
            serve(secretary)
        }
    }
    val localCheck by produceState<Boolean?>(null) {
        value = withContext(Dispatchers.Default) { localAssistantCheck() }
    }
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val spending = samples != null
    val seen = remember(records, today, samples, bankPlans, assets, goals, tasks, signals, access, hiddenSignals, receipts, noticed) {
        Seen(listOf(today, samples, bankPlans, assets, goals), listOf(signals, access, hiddenSignals, receipts), listOf(records, tasks),
            noticed ?: AgentBook(Ledger(records, emptyList()), LocalDate.ofEpochDay(today), receipts, signals).noticed())
    }
    // 비서가 있으면 문장 하나만 맡기는 길이 없다. 기기의 안내도 보내기를 누를 때만 나간다고 말하지 않는다.
    val single = router?.takeIf { secretary == null && it.reach.covers(demo) }
    val engine = remember(seen, demo, advice, otherNames, single, secretary, unread) {
        Assistant(records, today, samples, demo, signals, access, hiddenSignals, bankPlans, receipts, assets, goals, advice, otherNames,
            single?.provider, secretary?.provider?.company, secretary?.relayed == true, unread)
    }
    val still = context.still
    // 대화를 지우면 큰 모습으로 내려오도록 대화보다 오래 둔다.
    val host = remember(held) {
        val blank = conversation.history.isEmpty() && conversation.errand == null && openPlan == null && openReview == null
        Host(blank, arriving = blank && !still && !held.greeted, still)
    }
    // Each send captures the latest engine. Only clearing the conversation or changing modes resets it.
    // 보내는 동안 기록이 바뀌었는지는 지금 기록으로 확인한다.
    val current by rememberUpdatedState(seen)
    val phone by rememberUpdatedState(engine)
    key(conversation, conversation.generation) {
        val history = conversation.history
        val topic = conversation.topic
        var editing by remember { mutableStateOf<Turn?>(null) }
        var input by conversation::input
        var pending by remember { mutableStateOf(false) }
        /** 답을 기다리는 말. 답이 나오면 대화에 넣는다. */
        var asking by remember { mutableStateOf<String?>(null) }
        val errand = conversation.errand
        /** 기기든 비서든 답을 기다린다. */
        val busy by remember { derivedStateOf { pending || conversation.errand != null } }
        val awaited = asking ?: errand?.asking
        val limit = if (secretary == null) IntentModel.MAX_LENGTH else MAX_ENTRUSTED
        val left = secretary?.left
        val spent = secretary?.spent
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
            if (turn.state != CardState.WAITING || turn.moved(current)) return null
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
                if (spoken != null && conversation.generation == generation) {
                    val reply = recordedReply(turn.problem)
                    // "응"은 해지하겠다는 답이 아니다. 해지까지 된 줄 알고 넘어가지 않게 한다.
                    val left = cancel != null && turn.cancel?.stage == CancelStage.ASKING
                    conversation.add(Turn(spoken, if (left) reply.copy(detail = "${reply.detail}\n해지는 아직이에요. 위 해지 카드에서 골라 주세요.") else reply, seen, null))
                }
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
                    conversation.add(Turn(spoken, takenBackReply(turn.cards, turn.problem), seen, null))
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
        /** 기기의 답을 대화에 놓는다. "응"이나 "되돌려줘"면 그 일을 끝내고 놓는다. [at]은 답할 때 본 기록이다. */
        suspend fun reply(question: String, previous: Topic?, typed: Boolean, result: ConversationReply, failed: AgentOutcome.Failed? = null, over: Turn? = null, at: Seen = seen) {
            val waiting = history.lastOrNull { it.reply.cards.isNotEmpty() }?.takeIf { it.state == CardState.WAITING }
            when (result.act) {
                Act.ACCEPT -> waiting?.let { record(it, question) }?.join()
                    ?: conversation.add(Turn(question, expiredReply, at, null))
                Act.UNDO -> history.lastOrNull { it.undo != null }?.let { undo(it, question) }?.join() ?: run {
                    conversation.topic = null
                    conversation.add(Turn(question, undoneReply(UNDO_TOO_LATE), at, null))
                }
                else -> {
                    if (result.act == Act.DECLINE) waiting?.state = CardState.DECLINED
                    if (result.act == Act.REVISE) waiting?.state = CardState.REPLACED
                    conversation.topic = result.topic
                    conversation.add(Turn(question, result.reply, at, previous, typed = typed && result.act == null, failed = failed,
                        mayEntrust = result.act == null && result.reply.cancel == null && previous !is Topic.Talk && (!typed || result.reply.cards.isNotEmpty())), over)
                }
            }
        }
        /**
         * 비서에게 맡긴다. 기기의 답을 먼저 들고 있다가 비서가 답하지 못하면 보인다.
         * [sure]면 기기의 답을 보고도 맡긴 말이라 누가 답할지 따지지 않는다. 비서의 답은 [over]의 자리에 놓는다.
         */
        fun entrust(question: String, previous: Topic?, sure: Boolean, over: Turn? = null, purchaseOnly: Boolean = false, draftOnly: Boolean = false) {
            val helper = secretary?.takeUnless { busy } ?: return
            if (helper.relayed && deviceOnlyRequest(question)) return
            if (purchaseOnly) {
                if (demo || question.length > limit || !conversation.canReviewPurchase(question, helper)) return
                conversation.dismissPurchaseReview()
            }
            val isolated = purchaseOnly || draftOnly
            conversation.start(question, over, isolated) { mine ->
                // 다 읽기 전에는 어느 말이 가게의 이름인지 모른다. 읽은 뒤의 기록으로 묻고 답한다.
                val waits = access == DetectionAccess.LOADING
                if (waits) mine.doing = "감지 내역을 읽고 있어요"
                val records = book(if (isolated) Share(notices = false) else helper.share)?.let {
                    if (isolated) it.questionOnly(draftOnly)
                    else it
                }
                if (waits) {
                    withTimeoutOrNull(CATCH_UP) { snapshotFlow { current }.first { it != seen } }
                    mine.doing = null
                }
                val now = current
                val local = phone
                val (device, settled) = if (draftOnly) ConversationReply(Reply("입력 조건을 확인하지 못했어요",
                    "월 생활비와 월 입금처럼 항목마다 금액을 원으로 적어 주세요. 저장한 내용은 없어요."), null) to false
                else if (purchaseOnly) ConversationReply(Reply("구매 검토를 마치지 못했어요",
                    "구매 시점 비교에서 계산 결과를 다시 확인해 주세요."), null) to false else withContext(Dispatchers.Default) {
                    val long = question.length > IntentModel.MAX_LENGTH
                    val found = if (long) TOO_LONG else local.respond(question, previous)
                    val done = !sure && !long && local.settles(question, previous, found)
                    if (done && !still) delay(TYPING_MILLIS)
                    found to done
                }
                if (settled) return@start reply(question, previous, typed = true, device, at = now)
                if (records == null) {
                    if (isolated) conversation.add(Turn(question, device.reply, now, null, failed = UNREAD, purchaseOnly = purchaseOnly, draftOnly = draftOnly))
                    else reply(question, previous, typed = true, device, failed = UNREAD, over, now)
                    return@start
                }
                val before = if (isolated) emptyList() else conversation.told(over, now, helper.share, records)
                mine.doing = "질문을 읽고 있어요"
                // 다 쓴 날에는 비서가 보내지 않고 까닭만 알려 준다.
                if (helper.spent == null) conversation.consulted = true
                val outcome = try {
                    withContext(Dispatchers.Default) { helper.ask(question, before, records) { mine.doing = it } }
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    null
                }
                if (conversation.errand !== mine) return@start
                if (draftOnly) {
                    val answer = (outcome as? AgentOutcome.Answered)?.takeIf {
                        it.budget != null && it.reply.cards.isEmpty() && it.reply.cancel == null
                    }
                    conversation.add(Turn(question, answer?.let { Reply(it.reply.title, it.reply.detail) } ?: device.reply, now, null,
                        written = answer?.let { Written(it.checked) }, failed = outcome as? AgentOutcome.Failed,
                        budget = answer?.budget, draftOnly = true))
                } else if (purchaseOnly) {
                    // 이 검토는 설명만 받는다. 기록 변경 제안이나 재전송 경로를 만들지 않는다.
                    val answer = (outcome as? AgentOutcome.Answered)?.takeIf { it.reply.cards.isEmpty() && it.reply.cancel == null && it.budget == null }
                    val result = answer?.reply?.let { Reply(it.title, it.detail) } ?: device.reply
                    conversation.add(Turn(question, result, now, null, written = answer?.let { Written(it.checked) },
                        failed = outcome as? AgentOutcome.Failed, purchaseOnly = true))
                } else if (outcome is AgentOutcome.Answered) {
                    val proposed = outcome.reply.cards.isNotEmpty()
                    if (proposed) history.forEach { if (it.cards.isNotEmpty() && it.state == CardState.WAITING) it.state = CardState.REPLACED }
                    conversation.topic = if (proposed) Topic.Proposed else outcome.reply.cancel?.let(Topic::Ending)
                    conversation.add(Turn(question, outcome.reply, now, previous, typed = true, written = Written(outcome.checked), original = outcome.original, budget = outcome.budget), over)
                } else reply(question, previous, typed = true, device, failed = outcome as? AgentOutcome.Failed ?: AgentOutcome.Failed("답을 만들다가 문제가 생겼어요"), over, now)
            }
        }
        var preparing by remember(secretary, demo, conversation.generation) { mutableStateOf<String?>(null) }
        val request = preparing
        if (request != null && secretary != null && !demo) AlertDialog(
            onDismissRequest = { preparing = null; input = request },
            title = { Text("AI로 입력 조건 정리") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(request)
                    Spacer(Modifier.height(12.dp))
                    Text("${secretary.provider}에 이 문장만 보내요. 이전 대화와 원장은 보내지 않아요. 금액을 검토한 뒤 직접 저장할 수 있어요.",
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && secretary.spent == null && request.length <= limit,
                    onClick = { preparing = null; entrust(request, null, sure = true, draftOnly = true) }) { Text("조건 정리하기") }
            },
            dismissButton = { TextButton(onClick = { preparing = null; input = request }) { Text("다시 쓰기") } },
        )
        val review = conversation.purchaseQuestion
        if (review != null && secretary != null && !demo) AlertDialog(
            onDismissRequest = conversation::dismissPurchaseReview,
            title = { Text("구매 검토 질문 초안") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(review)
                    Spacer(Modifier.height(12.dp))
                    Text("${secretary.provider}에 이 질문만 보내요. 이전 대화와 원장, 감지 내역은 보내지 않아요.",
                        style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy && secretary.spent == null && review.length <= limit,
                    onClick = { entrust(review, null, sure = true, purchaseOnly = true) }) { Text("검토 질문 보내기") }
            },
            dismissButton = { TextButton(onClick = conversation::dismissPurchaseReview) { Text("취소") } },
        )
        fun ask(raw: String, previous: Topic?, typed: Boolean = false) {
            val question = raw.trim()
            if (question.isEmpty() || busy || raw.length > limit) return
            input = ""
            focus.clearFocus()
            // Keep sensitive text out of Turn, the edit button and the background task.
            blocked = holdsSecret(question, previous)
            editing = null
            routeProblem = null
            if (blocked) {
                // 확인을 기다리는 카드에는 이어서 "응"이라고 할 수 있다.
                if (previous !is Topic.Talk && previous !is Topic.Ending && previous != Topic.Proposed) conversation.topic = null
                return
            }
            if (typed && declinesBudgetDraft(question)) {
                conversation.topic = null
                conversation.add(Turn(null, Reply("초안을 만들지 않았어요",
                    "이 요청은 외부 AI에 보내지 않았어요."), seen, null).apply { withheld = true })
                return
            }
            // 비서와 대화 중이어도 이 문장은 기기에서만 처리한다. 이후 질문의 앞말에도 섞지 않는다.
            if (typed && io.github.xkg4real.leap.assistant.ruleRequest(question)) {
                conversation.topic = null
                if (!demo && onRuleDraft != null && question.length <= 160) onRuleDraft(question)
                else conversation.add(Turn(null, Reply("규칙을 저장하지 않았어요",
                    "내 기록의 목표 → 자동화 규칙에서 조건 하나를 160자 이내로 적어 주세요."), seen, null).apply { withheld = true })
                return
            }
            if (typed) compoundWatchDraft(question)?.let { request ->
                conversation.topic = null
                if (!demo && onCompoundWatchDraft != null) onCompoundWatchDraft(request)
                else conversation.add(Turn(null, Reply("내 기록에서 자동 점검을 설정해 주세요",
                    "이 화면에서는 저축 조건을 저장할 수 없어요."), seen, null).apply { withheld = true })
                return
            }
            if (typed) savingsWatchDraft(question)?.let { (reserve, limit) ->
                conversation.topic = null
                if (!demo && onWatchDraft != null) onWatchDraft(reserve, limit)
                else conversation.add(Turn(null, Reply("내 기록에서 자동 점검을 설정해 주세요",
                    "이 화면에서는 저축 조건을 저장할 수 없어요."), seen, null).apply { withheld = true })
                return
            }
            if (typed) {
                fun localNote(title: String, detail: String) {
                    conversation.topic = null
                    conversation.add(Turn(null, Reply(title, detail), seen, null).apply { withheld = true })
                }
                flexibleWatchDraft(question)?.let { draft ->
                    conversation.topic = null
                    if (!demo && onFlexibleWatchDraft != null) onFlexibleWatchDraft(draft)
                    else localNote("내 기록에서 자동 점검을 설정해 주세요", "이 화면에서는 저축 조건을 저장할 수 없어요.")
                    return
                }
                purchaseDraft(question)?.let { price ->
                    conversation.topic = null
                    if (!demo && onPurchaseDraft != null) onPurchaseDraft(price)
                    else localNote("내 기록에서 구매 시점을 비교해 주세요", "목표에서 구매 시점 비교를 열 수 있어요.")
                    return
                }
                if (!demo && onBudget != null) io.github.xkg4real.leap.assistant.deviceBudget(question)?.let { draft ->
                    conversation.topic = null
                    conversation.add(Turn(null, Reply("기기에서 초안을 준비했어요",
                        "입력값을 확인해 주세요. 아직 저장하지 않았어요."), seen, null,
                        budget = draft, draftOnly = true, localDraft = true))
                    return
                }
                if (!demo && onBudget != null && secretary != null && secretary.spent == null &&
                    relayTask(question) == RelayTask.BUDGET) {
                    conversation.topic = null
                    // 회사 비서는 최초 동의 범위에서 질문 한 건만 보낸다. 개인 키 체험판은 기존 확인 절차를 유지한다.
                    if (secretary.relayed) entrust(question, null, sure = true, draftOnly = true)
                    else preparing = question
                    return
                }
                draftProblem(question)?.let { problem ->
                    when (problem) {
                        DraftProblem.WATCH -> localNote("저축 조건을 적용하지 않았어요",
                            "조건을 전부 확인하기 어려워요. ‘매월 30만 원 남겨 두고 10만 원까지 저축해 줘’처럼 적거나 자동 점검에서 직접 설정해 주세요.")
                        DraftProblem.PURCHASE -> localNote("구매 금액과 조건을 확인해 주세요",
                            "‘180만 원짜리 노트북 지금 사도 돼?’처럼 한 번에 살 물건의 원화 가격 하나만 적어 주세요.")
                    }
                    return
                }
            }
            // 눌러서 보낸 추천 질문은 기기가 답할 수 있는 말이다.
            if (typed && secretary != null) {
                val follow = history.lastOrNull()?.let {
                    it.written != null && !it.withheld && conversation.currentTerm(it)
                } == true
                // 기기에서 처리할 질문은 비서용 원장을 읽거나 네트워크 세션을 열지 않는다.
                if (!secretary.relayed || relayTask(question, follow) == RelayTask.ANALYSIS)
                    return entrust(question, previous, sure = false)
            }
            pending = true
            asking = question
            conversation.waiting = true
            val generation = conversation.generation
            scope.launch {
                var answered = false
                try {
                    val answer = async(Dispatchers.Default) {
                        if (question.length > IntentModel.MAX_LENGTH) TOO_LONG else engine.respond(question, previous)
                    }
                    if (!context.still) typingPause()
                    val result = answer.await()
                    answered = true
                    if (conversation.generation == generation) reply(question, previous, typed, result)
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
            val service = single ?: return
            val question = turn.question ?: return
            if (busy || masked == null && engine.offer(question, service, answering = turn.previous is Topic.Talk) != Offer.Question) return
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
        /** 답 아래의 단추로 맡긴다. 답이 그 자리에서 바뀐다. */
        fun handOver(turn: Turn) = entrust(turn.question.orEmpty(), turn.previous, sure = true, over = turn)
        /** 먼저 살펴본 것을 대화에 넣는다. 묻지 않은 말이라 물은 말풍선이 없다. */
        fun show(found: AgentOutcome.Reviewed) {
            conversation.consulted = true
            conversation.topic = Topic.Proposed.takeIf { found.cards.isNotEmpty() }
            // 살펴본 뒤에 결제가 왔을 수 있다. 글에 든 합계는 살펴볼 때의 것이다.
            val reply = Reply(found.headline, found.items.joinToString("\n\n") { "${it.title}\n${it.reason}" }, cards = found.cards)
            conversation.add(Turn(null, reply, dailyNoticed?.let { seen.copy(noticed = it) } ?: seen, null,
                written = Written(found.checked, found.items.mapNotNull { it.link }.distinct()),
                original = found.original("${reply.title}\n${reply.detail}".trim())).apply { withheld = dailyNoticed == null && secretary?.share?.shops != true })
        }
        fun edit(turn: Turn) {
            if (busy) return
            blocked = false
            editing = turn
            input = turn.question ?: return
            inputFocus.requestFocus()
        }
        // 비서가 앞의 말에 답하는 중이면 끝난 뒤에 묻는다.
        LaunchedEffect(openPlan, errand == null) {
            if (openPlan != null && conversation.openedPlan != openPlan && errand == null) {
                conversation.openedPlan = openPlan
                ask(PLAN_QUESTION, null)
            }
        }
        LaunchedEffect(openReview, daily, errand == null) {
            if (openReview != null && conversation.openedReview != openReview && errand == null && daily != null) {
                conversation.openedReview = openReview
                show(daily)
            }
        }
        val last = history.lastOrNull()
        // "외부 AI로 읽기"를 누르면 보낼 문장과 버튼이 가려지지 않게 끌어올린다.
        var reread by remember(last) { mutableStateOf(false) }
        var offerHeight by remember(last) { mutableIntStateOf(0) }
        /** 맨 아래에 보일 것. 답을 기다리는 동안에는 보낸 말과 점 세 개다. */
        val tail: Any? = if (busy) awaited ?: TYPING else last
        val places = remember { Places(context.still) }
        val shown = places.follow(history, busy, awaited)
        val moves = remember { Moves(context.still) }
        // 카드의 단추가 바뀌어 높이가 달라질 때도 앞의 말이 튀지 않는다.
        val change = listOf(tail, reread, errand?.doing, history.map { Triple(it.state, it.open, it.cancel?.stage) })
        moves.notice(change, sending = busy)
        LaunchedEffect(change) { moves.settle() }
        // Include the scroll container's bottom padding and leave breathing room above the question.
        val tailPadding = with(LocalDensity.current) { 18.dp.roundToPx() }
        val shownHeight = if (reread && !busy) offerHeight else shown.lastOrNull()?.height ?: 0
        val rest = remember { Rest() }
        /** 해지 카드의 사이트 칸에 적는 중이다. */
        val naming by remember { derivedStateOf { history.any { it.cancel?.writing == true } } }
        LaunchedEffect(tail, reread, shownHeight, scroll.viewportSize, scroll.maxValue) {
            if (tail == null || scroll.maxValue == Int.MAX_VALUE) return@LaunchedEffect
            val cause = tail to reread
            val covered = rest.viewport - scroll.viewportSize
            rest.viewport = scroll.viewportSize
            // 사이트를 적는 동안에는 스크롤이 적는 칸을 스스로 보인다. 여기서 함께 옮기면 그 움직임이 끊겨 칸이 글자판에 가린다.
            if (naming) return@LaunchedEffect
            // 새 말이 오면 그 말을 보인다. 그 뒤에 직접 옮겼으면 보던 자리에 두고, 글자판이 가린 만큼만 올린다.
            if (rest.cause == cause && scroll.value != minOf(rest.at, scroll.maxValue)) {
                if (covered > 0) scroll.scrollTo(scroll.value + covered)
                return@LaunchedEffect
            }
            // 큰 글자에서는 말풍선과 카드가 한 화면을 넘는다. 저장한 카드와 해지를 시작한 카드는 말풍선보다 아래의 단추가 보이게 끝을 맞춘다.
            val settled = last?.state == CardState.SAVED || last?.cancel?.let { it.stage != CancelStage.ASKING } == true
            // 짧은 단일 카드라면 입력 말풍선 일부보다 금액·날짜와 승인/거절 버튼을 함께 보인다.
            // 긴 제안은 확인해야 할 첫 항목부터 읽도록 기존 위치를 유지한다.
            val compact = last?.reply?.cards?.singleOrNull()?.let { card ->
                last.state == CardState.WAITING && !reread && card.rows.size <= 3 &&
                    scroll.viewportSize > 0 && shownHeight <= scroll.viewportSize + tailPadding * 6
            } == true
            val overflow = if (!busy && (settled || compact)) 0 else (shownHeight + tailPadding - scroll.viewportSize).coerceAtLeast(0)
            scroll.scrollTo((scroll.maxValue - overflow).coerceAtLeast(0))
            rest.cause = cause
            rest.at = scroll.value
        }
        // 다른 화면에서 묻고 들어온 말은 다음 장면에 나온다. 그 사이에 인사가 번쩍이지 않게 한다.
        val blank = history.isEmpty() && awaited == null && (openPlan == null || conversation.openedPlan == openPlan) &&
            (openReview == null || daily == null || conversation.openedReview == openReview)
        val welcome = remember(engine, onRecord != null) { engine.welcome(writes = onRecord != null) }
        val helps = if (secretary == null || spent != null) emptyList() else helps(today, spending = !samples.isNullOrEmpty()) +
            listOfNotNull("월 입금 300만 원, 생활비 90만 원으로 6개월 예측 초안 준비해 줘".takeIf { !demo && onBudget != null })
        val fill: (String) -> Unit = {
            blocked = false
            input = it
            inputFocus.requestFocus()
        }
        val company = secretary?.provider?.company
        val note = if (secretary != null) TRANSFER_NOTE else chatNote(single != null)
        /** 처음 할 말이나 이어서 물을 말의 줄이 차지하던 높이. */
        @Composable fun rowHeight() = with(LocalDensity.current) { rest.row?.toDp() ?: 48.dp }
        /** 추천 질문 위의 한 줄. 낮은 화면에서는 인사에, 처음 안내를 보는 동안에는 안내 카드에 자리를 준다. */
        val line: Pair<String, () -> Unit>? = when {
            lowWindow || guided != null -> null
            secretary == null -> onConnect?.let { (if (lapsed) "안내가 바뀌었어요. 비서 다시 켜기" else "내 비서 켜기") to it }
            else -> daily?.takeIf { it.items.isNotEmpty() || it.cards.isNotEmpty() }?.let { found -> found.headline to { show(found) } }
        }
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
            GuideSheet(from, holdNote(busy, input.isNotEmpty()), welcome, helps, single != null, company, secretary?.relayed == true,
                onConnect?.takeIf { connectLabel != null || router == null }, connectLabel ?: "실제 AI 연결", { guiding = null }, ::send, fill)
        }
        var head by remember { mutableIntStateOf(0) }
        var tall by remember { mutableIntStateOf(Int.MAX_VALUE) }
        // 가로 화면에 글자판이 올라오면 사이트 칸과 입력란이 함께 들어갈 자리가 없다.
        val cramped = naming && tall < with(LocalDensity.current) { 240.dp.roundToPx() }
        Box(modifier.fillMaxSize().onSizeChanged { tall = it.height }) {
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
                            .clickable(null, PressRipple(Pressed.TEXT), onClickLabel = PLACE_LABEL, role = Role.Button) { guiding = Guided.PRIVACY }).padding(start = 8.dp, end = 4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            // 큰 글자에서도 전송 상태가 보이게 한다. 받는 곳은 이 머리글을 누르면 확인할 수 있다.
                            val source = if (demo) "예시 내역" else "내 기록"
                            LockedText(when {
                                secretary != null && narrow -> "외부 전송 켜짐"
                                secretary != null -> "$source · 외부 전송 켜짐"
                                conversation.consulted -> "$source · 외부 AI에 보냈어요"
                                conversation.sentOut -> "$source · 보낸 문장만 외부에서 해석"
                                single?.ownKey == true -> "$source · 외부 AI는 보내기를 누를 때만"
                                else -> chatPlace(demo)
                            }, locked = company == null && !conversation.consulted && !conversation.sentOut, Modifier.weight(1f, fill = false))
                            Arrow(colors.onSurfaceVariant, with(LocalDensity.current) { 14.sp.toDp() })
                        }
                    }
                }, clear = if (history.isEmpty() && topic == null && !busy && input.isEmpty() && !blocked) null else {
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
                                val written = turn?.written
                                Run(place)
                                Column(Modifier.fillMaxWidth().pushed(moves, place.push) { !place.sent.done }.onSizeChanged { place.height = it.height }) {
                                    (if (turn == null) awaited else turn.question)?.let { question ->
                                        val again = { if (turn != null) edit(turn) }
                                        Column(Modifier.align(Alignment.End).padding(bottom = 8.dp), horizontalAlignment = Alignment.End) {
                                            // 쓰던 글을 덮어쓰지 않는다.
                                            Sent(question, Modifier.sending(place.sent, place.from), edit = again.takeIf { !busy && input.isEmpty() && turn?.isolated != true })
                                            if (turn != null && !turn.isolated && turn === lastSent && !busy) EditLast(enabled = input.isEmpty(), Modifier.graphicsLayer { alpha = place.answer.pop(0) }, again)
                                        }
                                    }
                                    if (turn?.outdated(seen) == true) {
                                        Bubble("감지 내역이나 접근 상태가 변경됐어요.", Modifier.padding(bottom = 8.dp))
                                        Pill("다시 물어보기", enabled = !busy && input.isEmpty()) { ask(turn.readAs ?: turn.question.orEmpty(), turn.previous, turn.typed) }
                                        return@Column
                                    }
                                    val heard = when {
                                        turn == null -> null
                                        turn.failed != null -> "비서가 답하지 못해 앱이 답했어요. ${turn.failed.reason.trimEnd('.')}."
                                        turn.provider != null -> "외부 AI가 " + (if (turn.filled) "문장을 읽었어요. 금액과 날짜는 이 휴대폰에서 채웠어요."
                                            else turn.readAs?.let { "‘$it’로 해석했어요. 답은 이 휴대폰에서 계산했어요." } ?: "앱이 답하지 않는 주제로 해석했어요.")
                                        else -> turn.reply.readAs?.let(::heardAs)
                                    }
                                    // 자리가 모자란데 물을 때마다 같은 까닭이 붙는 날에는 답을 먼저 보인다.
                                    val later = tight && spent != null && turn?.failed != null
                                    if (heard != null && !later) Caption(heard, Modifier.pushed(moves).semantics { if (turn?.failed != null) liveRegion = LiveRegionMode.Polite }.padding(bottom = 8.dp).graphicsLayer { alpha = place.answer.part(0, ANSWER) })
                                    // 저장하거나 그만둔 뒤에는 "누르기 전에는 저장하지 않아요"가 아래 카드와 어긋난다.
                                    val asked = turn == null || turn.state == CardState.WAITING || turn.state == CardState.SAVING
                                    Speech(place, turn?.reply?.title, turn?.reply?.takeIf { (asked || written != null) && it.plan == null }?.detail.orEmpty(), Modifier.pushed(moves, place.bubble),
                                        note = if (errand != null) errand.doing else if (asking == null) "보낸 문장의 뜻을 확인하고 있어요" else null, live = latest)
                                    if (turn != null) Following(place.answer, Modifier.pushed(moves)) {
                                        val reply = turn.reply
                                        val moved = turn.moved(seen)
                                        val again = {
                                            if (written != null && secretary != null) entrust(turn.question.orEmpty(), turn.previous, sure = true)
                                            else ask(turn.readAs ?: turn.question.orEmpty(), turn.previous, turn.typed)
                                        }
                                        // 비서를 끈 뒤에는 길게 물은 말을 다시 물을 수 없다.
                                        val askable = !turn.isolated && turn.question != null && turn.question.length <= limit
                                        if (written != null) Caption("AI가 만든 답")
                                        turn.budget?.let { draft ->
                                            Caption(draft.summary)
                                            if (latest && !moved && !busy && !demo && onBudget != null &&
                                                (turn.localDraft || (secretary != null && conversation.currentTerm(turn)))) {
                                                Pills {
                                                    for (view in draft.views) Pill(view.label, open = true) { onBudget(draft, view) }
                                                }
                                            }
                                        }
                                        if (later) Caption(heard.orEmpty(), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                                        else if (latest && tight) fewLeft(left, spent)?.let {
                                            val reset = when (spent) {
                                                Spent.DAY -> " 한국 시각으로 자정이 지나면 다시 물을 수 있어요."
                                                Spent.MONTH -> " 다음 달에 다시 물을 수 있어요."
                                                null -> ""
                                            }
                                            Caption("$it.$reset", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, strong = true)
                                        }
                                        if (written != null && written.assumed.isNotEmpty()) Caption("$ASSUMED · ${written.assumed.joinToString(", ")}")
                                        reply.plan?.let { PlanCard(it, reply.detail, goalActionLabel, onGoal, onSavePlan) }
                                        reply.inquiry?.let { Draft(it) }
                                        reply.link?.takeIf { reply.plan == null }?.let { link -> Pill(link.label, open = true) { onOpen(link) } }
                                        if (written != null && written.links.isNotEmpty()) Pills { written.links.forEach { link -> Pill(link.label, open = true) { onOpen(link) } } }
                                        if (reply.cards.isNotEmpty()) RecordCard(turn, moves, moved, onRecord != null && !busy,
                                            record = { record(turn) }, undo = { undo(turn) },
                                            decline = {
                                                turn.state = CardState.DECLINED
                                                if (latest) conversation.topic = null
                                            }, again = again.takeIf { askable },
                                            edit = reply.cards.singleOrNull()?.entry?.takeIf { it.editable }?.let { entry -> onEdit?.let { open -> { open(entry) { card, undo -> entered(turn, card, undo) } } } })
                                        turn.cancel?.let { flow -> if (cancel != null) {
                                            LaunchedEffect(flow, samples, flow.stage) { flow.renew(samples.orEmpty()) }
                                            CancelCard(flow, today, cancel, enabled = !busy) { conversation.consulted = true }
                                        } }
                                        if (written != null && written.checked.isNotEmpty()) CheckedRecords(written.checked, turn.open) {
                                            turn.open = !turn.open
                                            // 맨 아래로 맞추면 앞의 답에서 누른 자리가 화면 밖으로 밀린다.
                                            rest.at = -1
                                        }
                                        if (moved && (reply.fromLedger || written != null && reply.cards.isEmpty())) {
                                            Caption(ANSWER_MOVED)
                                            if (latest && askable) Pill("다시 물어보기", enabled = !busy && input.isEmpty(), onClick = again)
                                        }
                                        if (latest && reply.choices.isNotEmpty()) Leaving(gone = busy, Modifier.layoutId(EACH)) {
                                            // 고른 것은 보낸 말풍선이 되어 떠났다.
                                            Pills { reply.choices.forEachIndexed { order, choice ->
                                                Pill(choice, Modifier.alpha(if (choice == asking) 0f else 1f).popping(place.answer, order), places = places) { send(choice) }
                                            } }
                                        }
                                        val question = turn.question
                                        if (!turn.isolated && secretary != null && spent == null && latest && !busy && turn.state == CardState.WAITING &&
                                            (turn.failed?.again ?: turn.mayEntrust) && (!secretary.relayed || !deviceOnlyRequest(question.orEmpty())))
                                            Pill(if (turn.failed != null) "다시 시도" else "비서에게 맡기기", plain = true) { handOver(turn) }
                                        if (!turn.isolated && single != null && question != null && latest && !busy && turn.provider == null && written == null && turn.state == CardState.WAITING) {
                                            // 알아들은 말에는 링크만 두고, 누르면 보낼 문장을 편다. 편 것은 다시 접을 수 있다.
                                            val open = reread || !reply.understood
                                            val close = { reread = false; routeProblem = null }.takeIf { reply.understood }
                                            when (val offer = remember(turn, engine, single) { engine.offer(question, single, answering = turn.previous is Topic.Talk) }) {
                                                is Offer.Record -> if (open)
                                                    RouteOffer(offer.masked.text, single, routeProblem, Modifier.onSizeChanged { offerHeight = it.height }, record = true, onClose = close) { sendOutside(turn, offer.masked) }
                                                else if (turn.typed && reply.cards.none { it.entry is Entry.Remove }) Reread { reread = true }
                                                Offer.Question -> if (open)
                                                    RouteOffer(question, single, routeProblem, Modifier.onSizeChanged { offerHeight = it.height }, onClose = close) { sendOutside(turn, null) }
                                                else if (remember(turn, engine) { turn.mayReread(engine) }) Reread { reread = true }
                                                Offer.Private -> if (!reply.understood) Caption("묻는 말에 금액이나 날짜, 직접 지은 이름이 있으면 외부 AI에 보내지 않아요. 알림에서 읽은 가맹점도 마찬가지예요. 빼고 다시 물어봐 주세요.")
                                                Offer.Unmasked -> if (!reply.understood) Caption("가리지 못한 숫자나 표현이 있어 외부 AI에 보낼 수 없어요. 금액에 ‘원’을 붙이고 번호는 빼 주세요.")
                                                Offer.Unread -> if (!reply.understood) Caption("감지 내역을 읽지 못해 결제한 곳의 이름을 가릴 수 없어서 외부 AI에 보낼 수 없어요. 감지 설정에서 다시 읽어 주세요.")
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
                        Front(currentGreeting(today, hour).let { if (secretary == null || spent != null) it else it.served }, host, note,
                            CHECK_FAILED.takeIf { localCheck == false })
                    }
                }
                if (!cramped) Footer(Modifier.onSizeChanged { footed(it.height) }, { needed(head + it) }, {
                    if (last != null && !busy && input.isEmpty() && !reread && !last.outdated(seen)) {
                        val questions = remember(last, engine, topic) { engine.related(last.question.orEmpty(), last.reply, topic) }
                        if (questions.isNotEmpty()) FollowUps(questions, places, shown.last().answer, Modifier.onSizeChanged { rest.row = it.height }, ::send)
                    } else if (blank) {
                        // 적기 시작해도 줄의 자리는 비워 둔다. 인사와 캐릭터가 글자 하나에 오르내리지 않는다.
                        Box(Modifier.heightIn(min = if (input.isEmpty()) 48.dp else rowHeight())) {
                            Column(Modifier.onSizeChanged { if (input.isEmpty() || guided != null) rest.row = it.height }) {
                                line?.let { (text, open) -> Pill(text, host.coming(LAG * 2).padding(horizontal = 14.dp, vertical = 4.dp), open = true, onClick = open) }
                                // 글을 적어 둔 채로 처음 안내의 카드가 돌아와도, 카드가 누르라고 하는 예시는 그 자리에 있다.
                                androidx.compose.animation.AnimatedVisibility(input.isEmpty() || guided != null, enter = if (still) EnterTransition.None else fadeIn(tween(160)),
                                    exit = if (still) ExitTransition.None else fadeOut(tween(90))) {
                                    Openers(welcome.openers.take(3 - helps.size), welcome.opener(guided != null), helps, guided, places,
                                        host.coming(LAG * 2), input.isEmpty() || guided == null,
                                        { if (input.isEmpty()) send(it) }, { if (input.isEmpty() || guided != null) fill(it) }) { guiding = Guided.TALK }
                                }
                            }
                        }
                    } else if (busy) Spacer(Modifier.height(rowHeight()))
                }) {
                    if (blank || !tight) LeftToday(left, spent)
                    val tooLong = input.length > limit
                    if (tooLong) Text(lengthNote(limit),
                        modifier = Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = colors.error)
                    if (blocked) Text(HELD_BACK,
                        modifier = Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                        style = MaterialTheme.typography.bodySmall, color = colors.error)
                    // 기기가 읽는 동안은 거의 바로 끝나므로 비서에게 물은 뒤에만 단추를 바꾼다.
                    val stoppable = errand?.doing != null
                    /** 조금 늦게 따라온다. 급하게 두 번 누른 것이 같은 자리에 막 바뀐 단추를 누르지 않게 그동안 둘 다 막는다. */
                    val settled by produceState(stoppable, stoppable) {
                        if (value != stoppable) delay(TYPING_MILLIS)
                        value = stoppable
                    }
                    CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                        Composer(input, {
                            blocked = false
                            if (it.isEmpty()) editing = null
                            input = it
                        }, !busy && !settled && !tooLong, inputFocus, guided != null, secretary != null && spent == null, { writing = it },
                            stop = conversation::stop.takeIf { stoppable && settled }) { send(input, typed = true) }
                    }
                }
            }
            val mood = when {
                busy -> Mood.THINK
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
private fun Turn.mayReread(engine: Assistant) = question != null && typed && reply.cards.isEmpty() && reply.cancel == null && previous !is Topic.Talk &&
    !engine.chatted(question, reply) && !engine.asksStopped(question)

/** 앱이 쓰는 한 줄. AI가 쓴 말은 대화에 넣은 뒤 ‘AI가 만든 답’ 표시와 함께 보인다. */
private val AgentOutcome.Reviewed.headline get() = if (items.isEmpty()) "오늘 정리할 기록을 찾았어요" else "오늘 할 일 ${items.size}가지를 찾았어요"

/**
 * 비서가 있어도 기기가 답할 말인지. "응"처럼 할 일이 정해진 말, 빠진 값 없이 읽은 기록, 기기가 되묻던 말에 이은 답이다.
 * 되묻던 말을 버리고 새로 읽었거나, 알아듣지 못해 똑같이 다시 물었으면 이어 읽은 것이 아니다.
 */
private fun Assistant.settles(said: String, previous: Topic?, found: ConversationReply): Boolean = when {
    previous is Topic.Talk && found.topic == previous && found.act != Act.ACCEPT -> false
    found.act != null || found.reply.cards.isNotEmpty() || found.reply.cancel != null -> true
    // 해지 카드나 결제처를 되물은 말 다음에 다른 것을 물으면 기기는 그 구독의 금액으로 잘못 읽는다.
    previous is Topic.Ending -> answersCancel(said, previous)
    previous is Topic.Stopping -> answersBiller(said)
    // 문의 문구가 든 답은 부를 때마다 다른 것이라 답 전체를 견주지 않는다.
    else -> previous is Topic.Talk && respond(said, null).let { it.topic != found.topic || it.reply.title != found.reply.title }
}

/** 답한 뒤에 기록이 바뀌었는지. 이 답의 해지 카드가 남긴 기록은 바뀐 것으로 보지 않는다. 고칠 할 일이 그대로인지는 저장할 때 다시 본다. */
private fun Turn.moved(now: Seen) = seen.ledger != now.ledger || cancel?.stage != CancelStage.RECORDED && seen.stops != now.stops

/** 감지 내역으로 답한 뒤에 그 내역이 바뀌었는지. 비서의 답은 결제 알림이 새로 와도 가리지 않는다. */
private fun Turn.outdated(now: Seen) = written == null && reply.usesDetection && seen.detected != now.detected
