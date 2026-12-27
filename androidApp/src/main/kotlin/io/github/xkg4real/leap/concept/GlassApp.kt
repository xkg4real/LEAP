package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.R
import androidx.activity.compose.BackHandler
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import io.github.xkg4real.leap.followup.CollectionLab
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import io.github.xkg4real.leap.assistant.Advice
import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.AssistantSession
import io.github.xkg4real.leap.assistant.CHARGE_EXAMPLE
import io.github.xkg4real.leap.assistant.ui.AssistantScreen
import io.github.xkg4real.leap.followup.Backup
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.Stage
import io.github.xkg4real.leap.followup.goalViews
import io.github.xkg4real.leap.guide.Guide
import io.github.xkg4real.leap.guide.GuideProgress
import io.github.xkg4real.leap.guide.GuideTab
import io.github.xkg4real.leap.outside.OutsideAi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal val LocalResumeCount = staticCompositionLocalOf { 0 }

// Only the lab Application implements this. Never pass a ledger, message or Context to the demo.
internal interface SyntheticDemo {
    /** [onAsk] opens the LEAP AI conversation with the built-in examples. */
    @Composable fun DemoScreen(onAsk: () -> Unit)
}

private val PAGE_WIDTH = 600.dp

internal enum class Page(val label: String, val icon: String = "") {
    HOME("오늘", "home"), SPACES("공간", "subs"), ASSISTANT("LEAP AI", "chat"),
    GOALS("목표", "goal"), MORE("내 정보", "more"),
    SPACE_DETAIL("공간 상세"), GOAL_FORM("목표 설정"), GOAL_REVIEW("목표 검토"), GOAL_PICKER("검토할 목표"),
    TASKS("점검 일정"), TASK_FORM("점검 설정"),
    CUSTOM_SPACE("맞춤 공간"), SPACE_FORM("공간 설정"), SAVE_PLAN("자금 계획 보관"),
    SUBS("구독"), FIXED("고정비"), BANK("입출금"), PERKS("혜택"),
    BANK_FORM("입출금 일정"), ASSET_FORM("자산 금액"), BANK_SETTINGS("입출금 감지 설정"),
    MONEY("정기지출"), CANDIDATE("새로 발견한 결제"), SERVICES("해지 안내"),
    GUIDE("해지 방법"), FORM("해지 신청 기록"), REVIEW("결제 확인"), BILL("고정비 상세"),
    PERKS_INFO("혜택"), BENEFIT("혜택 상세"), SCENARIOS("체험 시나리오"), PREFS("결제 알림"),
    COMPARE("지난달과 비교"), RECEIPTS("결제 내역 찾기"), RECEIPT("결제 상세"), INSIGHTS("결제 자동 감지"), DETECTION_SETTINGS("감지 설정"), DETECTED_EXPENSE("정기지출 확인"),
    SOURCES("감지 범위"), LOG("활동 기록"), PRIVACY("개인정보 보호"),
    DATA("데이터 관리"), BACKUP("백업 만들기"), RESTORE("백업에서 되살리기"),
    CONSENT("알림 읽기 동의"), POLICY("개인정보 처리방침"), LICENSES("오픈소스 라이선스"), SENT(SENT_TITLE),
    EXPENSE("정기지출"), PASTE("결제 문구 붙여 넣기"), HELP("사용법"), LAB("수집 시험"), AI_DEMO("AI 모델 체험"), ACTIVITY("알림"), SUB("구독 상세");

    val isTab get() = icon.isNotEmpty()
    val tab get() = when (this) {
        SUBS, FIXED, BANK, SPACE_DETAIL -> SPACES
        else -> takeIf { it.isTab }
    }
}

internal data class Route(
    val page: Page, val id: String = "", val channel: BillingChannel? = null, val visit: Int = 0,
) {
    // Kept only while this route is reachable in the navigation ViewModel.
    val draft by lazy { FormDraft() }
    val key get() = "${page.name}-${visit}"
}

internal sealed interface ReminderTarget {
    data object Activity : ReminderTarget
    data class FollowUps(val recordId: String?) : ReminderTarget
}

internal class Navigation : ViewModel() {
    var stack by mutableStateOf(listOf(Route(Page.HOME)))
        private set
    var epoch by mutableIntStateOf(0)
        private set
    private var visit = 0
    /** 앱에 하나뿐인 대화. 어느 화면에서 열어도 이어지고 기기에 저장하지 않는다. */
    val assistant = AssistantSession()
    val current get() = stack.last()
    val previous get() = stack.dropLast(1).lastOrNull()

    var pendingReminder by mutableStateOf<ReminderTarget?>(null)
    /** 안내 카드가 막 나온 탭. 그 화면이 첫 단추를 보여 주면 비운다. */
    var revealing by mutableStateOf<GuideTab?>(null)
    /** 공간의 순서를 바꾸는 중이다. 그동안에는 누르면 열리는 카드가 없어 처음 안내를 감춘다. */
    var editingSpaces by mutableStateOf(false)
    /** 숨겨서 화면에 없는 공간의 이름. */
    var hiddenSpaces by mutableStateOf(emptySet<String>())

    fun openReminder(model: ConceptModel) {
        val target = pendingReminder ?: return
        if (model.state.demo) {
            restart()
            model.load()
            return
        }
        pendingReminder = null
        if (target is ReminderTarget.Activity) {
            if (current.page != Page.ACTIVITY) push(Page.ACTIVITY, "", null)
            return
        }
        val state = model.state
        val recordId = (target as ReminderTarget.FollowUps).recordId
        val item = state.records.find {
            it.id == recordId && it.remind && state.reminders && it.stage(state.today) == Stage.DUE
        }
        // Keep an unfinished form reachable with Back when a notification interrupts it.
        val keepForm = current.page in setOf(Page.FORM, Page.EXPENSE, Page.DETECTED_EXPENSE, Page.BANK_FORM, Page.ASSET_FORM,
            Page.GOAL_FORM, Page.SPACE_FORM, Page.SAVE_PLAN, Page.TASK_FORM, Page.PASTE)
        if (!keepForm) focusSubscription("records")
        if (item != null) push(Page.REVIEW, item.id, null)
        else if (keepForm) push(Page.ACTIVITY, "", null)
    }

    fun select(page: Page) {
        stack = if (page == Page.HOME) listOf(Route(page)) else listOf(Route(Page.HOME), Route(page))
    }
    fun push(page: Page, id: String, channel: BillingChannel?, fill: FormDraft.() -> Unit = {}) {
        // An AI shortcut keeps its originating space or form on the back stack.
        if (page.isTab && page != Page.ASSISTANT && id.isEmpty()) return select(page)
        stack = stack + Route(page, id, channel, ++visit).also { it.draft.fill() }
    }
    fun pop() { if (stack.size > 1) stack = stack.dropLast(1) }
    fun saved(id: String) {
        val prior = stack.takeWhile { it.page !in listOf(Page.SERVICES, Page.GUIDE, Page.FORM) }
        stack = if (prior.lastOrNull()?.page == Page.REVIEW) prior
        else prior + Route(Page.REVIEW, id, visit = ++visit)
    }
    /** 붙여 넣기로 채운 항목을 저장했으면 붙여 넣기와 그 앞의 빈 입력 화면도 닫는다. 저장하기 전에는 뒤로 가서 글을 고칠 수 있다. */
    fun savedExpense() {
        pop()
        if (current.page == Page.PASTE) stack = stack.dropLastWhile { it.page == Page.PASTE || it.page == Page.EXPENSE && it.id.isEmpty() }
    }
    fun focusSubscription(id: String = "") {
        stack = listOf(Route(Page.HOME), Route(Page.SUBS, id, visit = ++visit))
    }
    fun restart() {
        select(Page.HOME)
        editingSpaces = false
        assistant.clear()
        epoch++
    }
}

/** Each outgoing screen keeps its own route until the transition completes. */
internal class Concept(
    val vm: ConceptModel, val route: Route, private val nav: Navigation,
    val fromReview: Boolean, private val notify: (String, (() -> Unit)?) -> Unit,
) {
    val state get() = vm.state
    val assistant get() = nav.assistant
    val editingSpaces get() = nav.editingSpaces
    fun editSpaces(editing: Boolean) { nav.editingSpaces = editing }
    fun hideSpaces(names: Set<String>) { nav.hiddenSpaces = names }
    /** [fill] puts values into the form before it is shown. */
    fun open(page: Page, id: String = "", channel: BillingChannel? = null, fill: FormDraft.() -> Unit = {}) {
        if (nav.current == route) nav.push(page, id, channel, fill)
    }
    fun replace(page: Page, id: String = "") {
        if (nav.current == route) {
            nav.pop()
            nav.push(page, id, null)
        }
    }
    fun back() { if (nav.current == route) nav.pop() }
    fun saved(id: String) = nav.saved(id)
    fun savedExpense() { if (nav.current == route) nav.savedExpense() }
    /** 이미 적기 시작한 입력 화면이 있으면 그 화면으로, 없으면 새 입력 화면으로 간다. */
    fun writeExpense() { if (nav.previous?.page == Page.EXPENSE) back() else open(Page.EXPENSE) }
    /** 기록이 있어도 처음부터 보여 준다. */
    fun showGuide() {
        vm.updateGuide(GuideProgress.started)
        nav.guideTo(GuideTab.TODAY)
    }
    fun showTracked(id: String) = nav.focusSubscription(id)
    fun showSubscriptions(records: Boolean) {
        if (nav.current == route) nav.focusSubscription(if (records) "records" else "using")
    }
    fun reset(scenario: Scenario) {
        vm.reset(scenario)
        nav.restart()
        if (scenario == Scenario.BANK) nav.select(Page.BANK)
        if (scenario == Scenario.DETECTION) nav.push(Page.INSIGHTS, "", null)
    }
    /** 저장한 기록 대신 예시 내역을 펼치고 대화를 새로 연다. */
    fun askExample() {
        vm.reset(Scenario.DETECTION)
        nav.restart()
        nav.select(Page.ASSISTANT)
    }
    fun resumeLive() { nav.restart(); vm.load() }
    fun restore(backup: Backup) = vm.restore(backup) { nav.restart() }
    fun feedback(message: String, undo: (() -> Unit)? = null) = notify(message, undo)
}

// The form owns its action and validation. The page lays the action out below the scroll area.
private class ActionSlot {
    var render by mutableStateOf<(@Composable () -> Unit)?>(null)
}
private val LocalSnackbar = staticCompositionLocalOf<SnackbarHostState> { error("Missing host") }
private val LocalAction = staticCompositionLocalOf<ActionSlot> { error("Missing page") }

@Composable
internal fun FixedAction(content: @Composable () -> Unit) {
    val slot = LocalAction.current
    val latest by rememberUpdatedState(content)
    DisposableEffect(slot) {
        slot.render = { latest() }
        onDispose { slot.render = null }
    }
}

@Composable
internal fun GlassApp(model: ConceptModel, nav: Navigation) {
    if (model.loading || model.loadFailed) {
        Box(Modifier.fillMaxSize().background(backdrop).safeDrawingPadding().padding(24.dp),
            contentAlignment = Alignment.Center) {
            if (model.loading || model.saving) CircularProgressIndicator()
            else Column(Modifier.widthIn(max = 600.dp).imePadding().verticalScroll(rememberScrollState())) { LoadFailure(model) }
        }
        return
    }
    model.error?.let { message ->
        AlertDialog(onDismissRequest = { model.error = null }, title = { Text("기록 확인") },
            text = { Text(message) }, confirmButton = {
                TextButton(onClick = { model.error = null }) { Text("확인") }
            })
    }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    var feedbackRoute by remember { mutableStateOf<Route?>(null) }
    val notify: (String, (() -> Unit)?) -> Unit = { message, undo ->
        feedbackRoute = nav.current
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val result = snackbar.showSnackbar(message, if (undo == null) null else "되돌리기",
                duration = SnackbarDuration.Short)
            if (result == SnackbarResult.ActionPerformed) undo?.invoke()
        }
    }
    LaunchedEffect(nav.epoch) { snackbar.currentSnackbarData?.dismiss() }
    LaunchedEffect(nav.current) {
        if (feedbackRoute != nav.current) snackbar.currentSnackbarData?.dismiss()
    }
    // 글자판이 떠 있는 동안에는 탭을 감춰 대화와 입력란에 자리를 준다.
    val density = LocalDensity.current
    val keyboard = WindowInsets.ime
    val typing by remember(density, keyboard) { derivedStateOf { keyboard.getBottom(density) > 0 } }
    Surface(Modifier.fillMaxSize(), color = backdrop) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            val card = model.guideStep(nav).takeUnless { typing }
            val hidden = nav.hiddenSpaces.takeIf { card?.tab == GuideTab.SPACES }.orEmpty()
            val step = remember(card, hidden) { card?.without(hidden) }
            LaunchedEffect(step) {
                val seen = model.guide.visited(step?.tab ?: return@LaunchedEffect)
                if (seen != model.guide) nav.revealing = step.tab
                model.updateGuide(seen)
            }
            // 대화가 있으면 그 탭에는 카드가 나오지 않는다. 본 것으로 세지 않으면 `다음`이 그 탭으로만 돌아가 끝나지 않는다.
            // 예시에서 나눈 대화는 세지 않는다. 예시를 나가면 대화도 지워져 카드가 나온다.
            val talking = nav.assistant.started && !model.state.demo
            LaunchedEffect(model.guide, talking) {
                if (talking) model.updateGuide(model.guide.visited(GuideTab.ASSISTANT))
            }
            val room = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
            Column(Modifier.widthIn(max = PAGE_WIDTH).fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    CompositionLocalProvider(LocalSnackbar provides snackbar,
                        LocalGuide provides remember(step) { step?.let { GuideTarget(it, nav) } }) {
                        key(nav.epoch) { Screens(model, nav, notify) }
                    }
                }
                if (step != null) GuideCard(step, model.guide, room, skip = {
                    model.updateGuide(GuideProgress.done)
                    notify("‘내 정보 → 사용법’에서 다시 볼 수 있어요", null)
                }) {
                    val next = model.guide.next(step.tab)
                    if (next != null) nav.guideTo(next)
                    else {
                        model.updateGuide(GuideProgress.done)
                        nav.select(Page.HOME)
                    }
                }
                nav.current.page.tab?.takeUnless { typing }?.let { TabBar(nav, it) }
            }
            if (model.saving || model.detection.busy || model.backup.busy) {
                BackHandler { }
                Box(Modifier.matchParentSize().pointerInput(Unit) {
                    awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
                }) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            }
        }
    }
}

internal data class Continuity(
    val scope: SharedTransitionScope,
    val visibility: AnimatedVisibilityScope,
)
internal val LocalMotion = staticCompositionLocalOf<Continuity?> { null }
internal val LocalMarkKey = compositionLocalOf<String?> { null }

@Composable
internal fun Modifier.joinMark(): Modifier {
    val motion = LocalMotion.current ?: return this
    val id = LocalMarkKey.current ?: return this
    return with(motion.scope) {
        this@joinMark.sharedElement(rememberSharedContentState(id), motion.visibility,
            boundsTransform = { _, _ -> tween(200, easing = FastOutSlowInEasing) })
    }
}

/** Keep the selected service name alongside its icon while it changes type size. */
@Composable
internal fun Modifier.joinName(): Modifier {
    val motion = LocalMotion.current ?: return this
    val id = LocalMarkKey.current ?: return this
    return with(motion.scope) {
        this@joinName.sharedBounds(rememberSharedContentState("name-$id"), motion.visibility,
            boundsTransform = { _, _ -> tween(200, easing = FastOutSlowInEasing) })
    }
}

@Composable
private fun Screens(vm: ConceptModel, nav: Navigation, notify: (String, (() -> Unit)?) -> Unit) {
    val holder = rememberSaveableStateHolder()
    val current = nav.current
    val progress = remember { SeekableTransitionState(current) }
    val transition = rememberTransition(progress, label = "Page")
    val scope = rememberCoroutineScope()
    LaunchedEffect(current) { progress.animateTo(current) }
    // System swipe and toolbar back share the same stack. Cancelling a swipe keeps the draft.
    PredictiveBackHandler(enabled = nav.previous != null) { events ->
        val previous = nav.previous ?: return@PredictiveBackHandler
        val origin = nav.current
        try {
            events.collect { event -> progress.seekTo(event.progress.coerceIn(0f, 1f), previous) }
            if (nav.current == origin) nav.pop()
        } catch (e: CancellationException) {
            scope.launch { if (nav.current == origin) progress.animateTo(origin) }
            throw e
        }
    }
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        val shared = this
        transition.AnimatedContent(
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val backwards = targetState.visit < initialState.visit
                val detail = if (backwards) initialState.page else targetState.page
                val duration = 280
                when {
                    targetState.page.isTab && initialState.page.isTab ->
                        // Without a size animation nothing is clipped, so the page keeps painting under the status bar.
                        (fadeIn(tween(160)) togetherWith fadeOut(tween(110))).using(null)
                    detail == Page.CANDIDATE || detail == Page.REVIEW || detail == Page.SUB ||
                        (initialState.page == Page.CANDIDATE && targetState.page == Page.SUBS) -> {
                        // The service mark and name settle before detailed amounts appear beneath them.
                        (fadeIn(tween(140, delayMillis = 135)) togetherWith fadeOut(tween(130))).using(null)
                    }
                    backwards -> {
                        val reveal = slideInHorizontally(tween(duration)) { -it / 5 } +
                            fadeIn(tween(duration), initialAlpha = .7f)
                        (reveal togetherWith slideOutHorizontally(tween(duration)) { it })
                            .apply { targetContentZIndex = -1f }.using(null)
                    }
                    else -> {
                        val cover = slideOutHorizontally(tween(duration)) { -it / 5 } +
                            fadeOut(tween(duration), targetAlpha = .7f)
                        (slideInHorizontally(tween(duration)) { it } togetherWith cover).using(null)
                    }
                }
            },
        ) { route ->
            val motion = remember { Continuity(shared, this) }
            val fromReview = remember(route) { nav.previous?.page == Page.REVIEW }
            val c = Concept(vm, route, nav, fromReview, notify)
            DisposableEffect(route) {
                onDispose {
                    if ((!route.page.isTab || route.visit != 0) && route !in nav.stack) holder.removeState(route.key)
                }
            }
            holder.SaveableStateProvider(route.key) {
                // 화면이 바뀌는 동안 떠나는 화면에는 테두리를 두르지 않는다.
                val guide = LocalGuide.current?.takeIf { it.step.tab == route.page.guide }
                CompositionLocalProvider(LocalMotion provides motion, LocalGuide provides guide) {
                    PageBody(c, route == current)
                }
            }
        }
    }
}

@Composable
private fun Feedback() {
    SnackbarHost(LocalSnackbar.current, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Snackbar(it, containerColor = ink, contentColor = paper, actionColor = paper,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
    }
}

@Composable
private fun PageBody(c: Concept, active: Boolean) {
    val route = c.route
    val slot = remember { ActionSlot() }
    val scroll = rememberScrollState()
    val touch = if (active) Modifier else Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
    val grouped = route.page.tab != null || route.page in setOf(
        Page.PERKS, Page.AI_DEMO, Page.MONEY, Page.COMPARE, Page.RECEIPTS, Page.INSIGHTS, Page.DETECTION_SETTINGS, Page.BANK_SETTINGS,
        Page.GOAL_PICKER, Page.GOAL_REVIEW, Page.TASKS, Page.CUSTOM_SPACE, Page.SAVE_PLAN, Page.PASTE, Page.HELP,
    )
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width > PAGE_WIDTH.roundToPx() }
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val above = bars.getTop(LocalDensity.current)
    // The tab bar fills the space below a tab page.
    val below = if (route.page.tab == null) bars.getBottom(LocalDensity.current) else 0
    val background = if (LocalGlass.current) Modifier.glassBackground(grouped, wide, above, below)
        else Modifier.plainBackground(if (grouped) backdrop else paper, above, below)
    if (route.page == Page.ASSISTANT) {
        val state = c.state
        val ideas = c.vm.ideas()
        Column(Modifier.fillMaxSize().then(background).then(touch)) {
            AssistantScreen(
                onTryDemo = if (LocalContext.current.applicationContext is SyntheticDemo) {
                    { c.open(Page.AI_DEMO) }
                } else null,
                openPlan = route.key.takeIf { route.id == OPEN_PLAN },
                session = c.assistant,
                goals = state.goalViews(state.today),
                advice = ideas.asShown().map { Advice(it.key, it.title, it.reason, it.action) },
                onRecord = c.vm::record,
                onEdit = c::edit,
                onGoal = c::openPlanGoal,
                goalActionLabel = state.planGoalLabel(),
                onSavePlan = { c.open(Page.SAVE_PLAN) },
                records = state.records,
                today = state.today,
                onBack = c::back,
                onOpen = { link ->
                    when (link) {
                        is AssistantLink.Guide -> if (link.channel == null) c.open(Page.SERVICES, link.serviceId)
                            else c.open(Page.GUIDE, link.serviceId, link.channel)
                        is AssistantLink.Review -> c.open(Page.REVIEW, link.recordId)
                        AssistantLink.Services -> c.open(Page.SERVICES)
                        AssistantLink.Subscriptions -> c.showSubscriptions(records = false)
                        AssistantLink.Records -> c.showSubscriptions(records = true)
                        AssistantLink.Fixed -> c.open(Page.FIXED)
                        AssistantLink.BankPlans -> c.open(Page.BANK)
                        AssistantLink.Goals -> c.open(Page.GOALS)
                        AssistantLink.Assets -> c.open(Page.SPACE_DETAIL, Space.ASSET.key)
                        AssistantLink.Compare -> c.open(Page.COMPARE)
                        AssistantLink.Monthly -> c.open(Page.MONEY)
                        AssistantLink.AddExpense -> c.open(Page.EXPENSE)
                        is AssistantLink.Goal -> c.open(Page.GOAL_REVIEW, link.goalId)
                        is AssistantLink.Suggestion -> ideas.find { it.key == link.id }?.let { c.open(it.route, it.id) }
                            ?: c.feedback("이미 처리했거나 숨긴 제안이에요")
                        is AssistantLink.CheckSchedule -> {
                            val goal = state.goals.find { it.id == link.goalId }
                            if (goal != null) c.openGoalCheck(goal) else c.open(Page.TASK_FORM)
                        }
                        AssistantLink.Insights, AssistantLink.RestoreDetection -> c.open(Page.INSIGHTS)
                        is AssistantLink.SignalDetail -> c.open(Page.INSIGHTS, link.signalId)
                        AssistantLink.DetectionSettings -> c.open(Page.DETECTION_SETTINGS)
                        AssistantLink.RetryDetection -> {
                            // A failed stop may require a destructive retry. Keep confirmation in settings.
                            if (!c.vm.detection.stopFailed) c.vm.detection.reload()
                            c.open(Page.DETECTION_SETTINGS)
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                demo = state.demo,
                bankPlans = state.bankPlans,
                receipts = c.vm.payments,
                signals = c.vm.signals,
                access = detectionAccess(c),
                hiddenSignals = c.vm.hiddenSignals,
                samples = state.charges,
                assets = state.balances,
                router = (LocalContext.current.applicationContext as? OutsideAi)?.router,
                // 카드가 말하는 예시에 테두리를 두르고, 가려져 있으면 보이게 민다.
                guided = LocalGuide.current?.let { Modifier.guided(CHARGE_EXAMPLE, 16.dp) },
            )
            if (active) Feedback()
        }
        return
    }
    Column(Modifier.fillMaxSize().then(background).then(touch)) {
        AppBar(c)
        if (route.page == Page.AI_DEMO) {
            val demo = LocalContext.current.applicationContext as? SyntheticDemo
            if (active) demo?.DemoScreen(c::askExample)
            return@Column
        }
        if (route.page == Page.LAB) {
            val lab = LocalContext.current.applicationContext as? CollectionLab
            if (lab != null) MaterialTheme { lab.Screen(LocalResumeCount.current) }
            return@Column
        }
        if (route.page == Page.BANK) {
            BankScreen(c, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp))
        } else if (route.page == Page.INSIGHTS) {
            DetectionFeed(c, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp))
        } else if (route.page == Page.RECEIPTS) {
            ReceiptSearch(c, Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp))
        } else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
            .padding(horizontal = if (grouped) 12.dp else 24.dp)) {
            CompositionLocalProvider(LocalAction provides slot) {
                when (route.page) {
                    Page.HOME -> Home(c)
                    Page.SPACES -> Spaces(c)
                    Page.SPACE_DETAIL -> SpaceDetail(c)
                    Page.GOALS, Page.GOAL_REVIEW -> Goals(c)
                    Page.GOAL_PICKER -> GoalPicker(c)
                    Page.TASKS -> Tasks(c)
                    Page.CUSTOM_SPACE -> CustomSpaceDetail(c)
                    Page.DATA -> DataScreen(c)
                    Page.BACKUP -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) { BackupForm(c) }
                    Page.RESTORE -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) { RestoreScreen(c) }
                    Page.TASK_FORM, Page.SPACE_FORM, Page.SAVE_PLAN ->
                        CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                            when (route.page) {
                                Page.TASK_FORM -> TaskForm(c)
                                Page.SPACE_FORM -> SpaceForm(c)
                                else -> SavePlan(c)
                            }
                        }
                    Page.GOAL_FORM -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) { GoalForm(c) }
                    Page.EXPENSE, Page.DETECTED_EXPENSE -> ExpenseEntry(c)
                    Page.PASTE -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) { PasteScreen(c) }
                    Page.DETECTION_SETTINGS, Page.BANK_SETTINGS -> DetectionSettings(c)
                    Page.CONSENT -> ConsentScreen(c)
                    Page.BANK_FORM -> BankForm(c)
                    Page.ASSET_FORM -> AssetForm(c)
                    Page.SUBS -> Subscriptions(c)
                    Page.MONEY -> Monthly(c)
                    Page.COMPARE -> Compare(c)
                    Page.RECEIPT -> ReceiptDetail(c)
                    Page.ACTIVITY -> ActivityFeed(c)
                    Page.CANDIDATE -> Candidate(c)
                    Page.SUB -> SubscriptionDetail(c)
                    Page.SERVICES -> ServiceScreen(c)
                    Page.GUIDE -> GuideScreen(c)
                    Page.FORM -> FormScreen(c)
                    Page.REVIEW -> ReviewScreen(c)
                    else -> SecondaryScreen(c)
                }
            }
        }
        // Feedback stays above the page action and the tab bar, even with enlarged text.
        if (active) Feedback()
        slot.render?.let { block ->
            Column(Modifier.fillMaxWidth().padding(horizontal = if (grouped) 16.dp else 24.dp, vertical = 10.dp)) { block() }
        }
    }
}

@Composable
private fun AppBar(c: Concept) {
    val page = c.route.page
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (page.tab != null) {
            if (!page.isTab) {
                IconButton(onClick = c::back, modifier = Modifier.semantics { contentDescription = "뒤로" }) { Symbol("back") }
            } else Gap(12)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(painter = androidx.compose.ui.res.painterResource(R.drawable.brand_mark),
                    contentDescription = null, tint = mint, modifier = Modifier.size(26.dp)
                        .graphicsLayer { scaleX = 2.15f; scaleY = 2.15f })
                Gap(7)
                Text("LEAP", color = ink, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-.55).sp, maxLines = 1)
            }
            if (!c.state.demo && page !in setOf(Page.MORE, Page.SPACE_DETAIL, Page.SPACES, Page.GOALS)) {
                TextButton(onClick = { c.open(Page.ASSISTANT) }) {
                    Symbol("chat", 19, blue)
                    Gap(5)
                    Text(if (compact) "AI" else "AI에게 묻기", style = MaterialTheme.typography.bodySmall,
                        color = blue, modifier = if (compact) Modifier.clearAndSetSemantics {
                            contentDescription = "AI에게 묻기"
                        } else Modifier)
                }
            } else if (c.state.demo) TextButton(onClick = { c.open(Page.SCENARIOS) }) {
                Text(if (compact) "예시" else "12.20 · 예시", color = muted, style = MaterialTheme.typography.bodySmall)
                Gap(3)
                Symbol("down", 14, muted)
            }
            val hasDot = c.state.hasReminder || (!c.state.demo && c.state.reminders && c.vm.signals.isNotEmpty())
            IconButton(onClick = { c.open(Page.ACTIVITY) }, modifier = Modifier.semantics {
                contentDescription = "알림"
                if (hasDot) stateDescription = "새 알림 있음"
            }) {
                Box {
                    Symbol("bell", 23)
                    if (hasDot)
                        Box(Modifier.align(Alignment.TopEnd).size(9.dp).background(danger, CircleShape).border(1.dp, backdrop, CircleShape))
                }
            }
        } else {
            IconButton(onClick = c::back, modifier = Modifier.semantics { contentDescription = "뒤로" }) { Symbol("back") }
            Text(if (page == Page.FORM && c.route.channel == null) "일정 수정" else page.label,
                style = MaterialTheme.typography.titleMedium, color = ink, modifier = Modifier.weight(1f))
            if (c.state.demo) Text("예시", color = muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 12.dp))
        }
    }
}

@Composable
private fun TabBar(nav: Navigation, activeTab: Page) {
    val tabs = Page.entries.filter { it.isTab }
    val narrow = compact
    fun weight(tab: Page) = when (tab) {
        Page.ASSISTANT -> 1.32f
        Page.MORE -> 1.2f
        else -> 1f
    }
    val weights = tabs.map(::weight)
    val index = tabs.indexOf(activeTab).coerceAtLeast(0)
    val position by animateFloatAsState(weights.take(index).sum(), tween(240), label = "Selected tab")
    val width by animateFloatAsState(weights[index], tween(240), label = "Selected tab width")
    val glass = LocalGlass.current
    val bar = if (glass) Modifier.glassSurface(CircleShape, dock = true)
        else Modifier.shadow(7.dp, CircleShape).background(paper).border(1.dp, line, CircleShape)
    val selection = if (glass) Modifier.glassSelection(CircleShape) else Modifier.background(sky, CircleShape)
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = if (narrow) 6.dp else 14.dp)
        .padding(top = 6.dp, bottom = 8.dp).then(bar).padding(5.dp)) {
        val cell = maxWidth / weights.sum()
        Box(Modifier.matchParentSize().wrapContentWidth(Alignment.Start)
            .offset { androidx.compose.ui.unit.IntOffset((cell * position).roundToPx(), 0) }
            .width(cell * width).then(selection))
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { tab ->
                val selected = tab == activeTab
                val color by animateColorAsState(if (selected) blue else muted, tween(160), label = "Tab")
                Column(Modifier.weight(weight(tab)).clip(CircleShape)
                    .selectable(selected, role = Role.Tab) { nav.select(tab) }
                    .heightIn(min = 54.dp).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Symbol(tab.icon, 22, color)
                    Text(tab.label, style = MaterialTheme.typography.labelSmall, color = color,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}
