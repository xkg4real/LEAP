package io.github.xkg4real.leap.concept

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.assistant.Advice
import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.AssistantSession
import io.github.xkg4real.leap.assistant.CHARGE_EXAMPLE
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.UNDO_TOO_LATE
import io.github.xkg4real.leap.assistant.ui.AssistantScreen
import io.github.xkg4real.leap.assistant.ui.Feel
import io.github.xkg4real.leap.assistant.ui.PressIcon
import io.github.xkg4real.leap.assistant.ui.PressRipple
import io.github.xkg4real.leap.assistant.ui.PressText
import io.github.xkg4real.leap.assistant.ui.Pressed
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Backup
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.CollectionLab
import io.github.xkg4real.leap.followup.Stage
import io.github.xkg4real.leap.followup.goalViews
import io.github.xkg4real.leap.guide.GuideProgress
import io.github.xkg4real.leap.guide.GuideTab
import io.github.xkg4real.leap.outside.KeyLinks
import io.github.xkg4real.leap.outside.OwnKeyAi
import io.github.xkg4real.leap.outside.SetupLinks
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val LocalResumeCount = staticCompositionLocalOf { 0 }

private val PAGE_WIDTH = 600.dp

internal enum class Page(val label: String, val icon: String = "") {
    HOME("오늘", "home"), SPACES("공간", "subs"), ASSISTANT("LEAP AI", "chat"),
    GOALS("목표", "goal"), MORE("내 정보", "more"),
    SPACE_DETAIL("공간 상세"), GOAL_FORM("목표 설정"), GOAL_REVIEW("목표 검토"), GOAL_PICKER("검토할 목표"),
    RULES("자동화 규칙"), WATCH("자동 점검"), FORECAST("재정 시뮬레이션"), PURCHASE("구매 시점 비교"), STATEMENT("명세서 분석"), TASKS("점검 일정"), TASK_FORM("점검 설정"),
    CUSTOM_SPACE("맞춤 공간"), SPACE_FORM("공간 설정"), SAVE_PLAN("자금 계획 보관"),
    SUBS("구독"), FIXED("고정비"), BANK("입출금"), PERKS("혜택"),
    BANK_FORM("입출금 일정"), ASSET_FORM("자산 금액"), BANK_SETTINGS("입출금 감지 설정"),
    MONEY("정기지출"), CANDIDATE("새로 발견한 결제"), SERVICES("해지 안내"),
    GUIDE("해지 방법"), CANCEL_CONSENT("해지 버튼까지 맡기기"), BROWSER_CONSENT("비서에게 해지 맡기기"), FORM("해지 신청 기록"), REVIEW("결제 확인"), BILL("고정비 상세"),
    PERKS_INFO("혜택"), BENEFIT("혜택 상세"), SCENARIOS("체험 시나리오"), PREFS("결제 알림"),
    COMPARE("지난달과 비교"), RECEIPTS("결제 내역 찾기"), RECEIPT("결제 상세"), INSIGHTS("결제 자동 감지"), DETECTION_SETTINGS("감지 설정"), DETECTED_EXPENSE("정기지출 확인"),
    SOURCES("감지 범위"), LOG("활동 기록"), PRIVACY("개인정보 보호"),
    DATA("데이터 관리"), BACKUP("백업 만들기"), RESTORE("백업에서 되살리기"),
    CONSENT("알림 읽기 동의"), POLICY("개인정보 처리방침"), LICENSES("오픈소스 라이선스"), SENT(SENT_TITLE),
    EXPENSE("정기지출"), PASTE("결제 문구 붙여 넣기"), HELP("사용법"), LAB("수집 시험"), AI_CONNECT("실제 AI 연결"), SECRETARY("비서"), ACTIVITY("알림"), SUB("구독 상세");

    val isTab get() = icon.isNotEmpty()
    /** 한 번에 하나씩 묻는 화면. 적던 것이 남아 있고, 화면 읽기는 질문부터 읽는다. */
    val asks get() = this in setOf(FORM, EXPENSE, DETECTED_EXPENSE, BANK_FORM, ASSET_FORM, GOAL_FORM, SPACE_FORM, SAVE_PLAN, TASK_FORM, BACKUP)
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
    val title get() = if (page == Page.FORM && channel == null) "일정 수정" else page.label
    /** 나중에 연 화면이 위에 놓인다. 아래 메뉴의 화면은 메뉴 차례대로 놓아, 빠르게 오가도 위아래가 바뀌지 않는다. */
    val layer get() = visit + page.ordinal / 100f
}

internal sealed interface ReminderTarget {
    data object Watch : ReminderTarget
    data object Today : ReminderTarget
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
    val assistant = AssistantSession(viewModelScope)
    val current get() = stack.last()
    val previous get() = stack.dropLast(1).lastOrNull()
    /** 지금 화면이 뒤로 와서 다시 보이는 것인지. 아래 메뉴에서 고른 화면과 달리 보던 그대로 있다. */
    var returned = false
        private set

    /** 비서에게 맡긴 해지. 있는 동안 해지 전용 브라우저가 앱 위를 덮는다. */
    var browsing by mutableStateOf<Pair<CancelOffer, CancelSite>?>(null)
    /** 방금 닫은 브라우저의 결과. 해지 카드가 읽고 비운다. */
    var browsed by mutableStateOf<Pair<CancelOffer, BrowseEnd>?>(null)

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
        // Keep an unfinished form reachable with Back when a notification interrupts it.
        val keepForm = current.page.asks || current.page == Page.PASTE
        if (target is ReminderTarget.Today) {
            if (keepForm) stack = stack + Route(Page.HOME, visit = ++visit) else select(Page.HOME)
            return
        }
        if (target is ReminderTarget.Watch) {
            if (current.page != Page.WATCH) push(Page.WATCH, "", null)
            return
        }
        if (target is ReminderTarget.Activity) {
            if (current.page != Page.ACTIVITY) push(Page.ACTIVITY, "", null)
            return
        }
        val state = model.state
        val recordId = (target as ReminderTarget.FollowUps).recordId
        val item = state.records.find {
            it.id == recordId && it.remind && state.reminders &&
                (it.stage(state.today) == Stage.DUE || (it.inquiryDueDay ?: Long.MAX_VALUE) <= state.today ||
                    (it.outcome == io.github.xkg4real.leap.followup.Outcome.CHARGED && it.refund != null && it.inquiryDueDay != null))
        }
        if (!keepForm) focusSubscription("records")
        if (item != null) push(Page.REVIEW, item.id, null)
        else if (keepForm) push(Page.ACTIVITY, "", null)
    }

    fun select(page: Page) {
        returned = false
        editingSpaces = false
        stack = if (page == Page.HOME) listOf(Route(page)) else listOf(Route(Page.HOME), Route(page))
    }
    fun push(page: Page, id: String, channel: BillingChannel?, fill: FormDraft.() -> Unit = {}) {
        // An AI shortcut keeps its originating space or form on the back stack.
        if (page.isTab && page != Page.ASSISTANT && id.isEmpty()) return select(page)
        returned = false
        stack = stack + Route(page, id, channel, ++visit).also { it.draft.fill() }
    }
    fun pop() {
        if (stack.size == 1) return
        returned = true
        stack = stack.dropLast(1)
    }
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
        assistant.clear()
        browsed = null
        epoch++
    }
}

/** Each outgoing screen keeps its own route until the transition completes. */
internal class Concept(
    val vm: ConceptModel, val route: Route, val nav: Navigation,
    val fromReview: Boolean, private val seen: ConceptUiState?, private val notify: (Told) -> Unit,
) {
    /** 떠나는 화면에서는 마지막으로 맨 위에 있을 때의 기록이다. */
    val state get() = seen?.takeUnless { showing } ?: vm.state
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
    /** 이 화면이 맨 위에 있다. 나가는 움직임이 이어지는 동안에는 아니다. */
    val showing get() = nav.current == route
    fun back() { if (showing) nav.pop() }
    fun saved(id: String) = nav.saved(id)
    fun savedExpense() { if (showing) nav.savedExpense() }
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
    fun resumeLive() { nav.restart(); vm.load() }
    fun restore(backup: Backup) = vm.restore(backup) { nav.restart() }
    /** 부탁한 것을 저장하거나 마쳤다. 초록 체크가 함께 나온다. */
    fun done(message: String, undo: (() -> Unit)? = null) = notify(Told(message, undo, done = true))
    /** 지웠거나, 못 했거나, 알려만 준다. 잘됐다는 체크를 붙이지 않는다. */
    fun feedback(message: String, undo: (() -> Unit)? = null) = notify(Told(message, undo, done = false))
    /** 저장하거나 지운 뒤 돌아간다. 대화의 카드에서 연 화면이면 그 카드가 [card]와 되돌리기를 이어받고, 아니면 아래에 알린다. */
    fun finish(message: String, undo: Undo, card: Card, leave: () -> Unit = ::back) {
        val told = route.draft.chat
        leave()
        if (told != null) return told(card, undo)
        val takeBack = { undo { if (!it && vm.error == null) vm.error = UNDO_TOO_LATE } }
        if (card.entry is Entry.Remove) feedback(message, takeBack) else done(message, takeBack)
    }
}

/** 답이 가리키는 화면을 연다. 대화와 오늘 화면이 함께 쓴다. */
internal fun Concept.open(link: AssistantLink) {
    when (link) {
        is AssistantLink.Guide -> if (link.channel == null) open(Page.SERVICES, link.serviceId)
            else open(Page.GUIDE, link.serviceId, link.channel)
        is AssistantLink.Review -> open(Page.REVIEW, link.recordId)
        AssistantLink.Services -> open(Page.SERVICES)
        AssistantLink.Subscriptions -> showSubscriptions(records = false)
        AssistantLink.Records -> showSubscriptions(records = true)
        AssistantLink.Fixed -> open(Page.FIXED)
        AssistantLink.BankPlans -> open(Page.BANK)
        AssistantLink.Goals -> open(Page.GOALS)
        AssistantLink.Tasks -> open(Page.TASKS)
        AssistantLink.Assets -> open(Page.SPACE_DETAIL, Space.ASSET.key)
        AssistantLink.Compare -> open(Page.COMPARE)
        AssistantLink.Monthly -> open(Page.MONEY)
        AssistantLink.AddExpense -> open(Page.EXPENSE)
        is AssistantLink.Goal -> open(Page.GOAL_REVIEW, link.goalId)
        is AssistantLink.Suggestion -> vm.ideas().find { it.key == link.id }?.let { open(it.route, it.id) }
            ?: feedback("이미 처리했거나 숨긴 제안이에요")
        is AssistantLink.CheckSchedule -> {
            val goal = state.goals.find { it.id == link.goalId }
            if (goal != null) openGoalCheck(goal) else open(Page.TASK_FORM)
        }
        AssistantLink.Insights, AssistantLink.RestoreDetection -> open(Page.INSIGHTS)
        is AssistantLink.SignalDetail -> open(Page.INSIGHTS, link.signalId)
        AssistantLink.DetectionSettings -> open(Page.DETECTION_SETTINGS)
        AssistantLink.RetryDetection -> {
            // A failed stop may require a destructive retry. Keep confirmation in settings.
            if (!vm.detection.stopFailed) vm.detection.reload()
            open(Page.DETECTION_SETTINGS)
        }
    }
}

/** 떠나는 화면에서는 [now]가 달라져도 마지막으로 보이던 값을 쓴다. 알림에서 찾은 결제처럼 저장하면 목록에서 빠지는 값에 쓴다. */
@Composable
internal fun <T> Concept.kept(now: T): T {
    val last = remember { mutableListOf(now) }
    if (showing) last[0] = now
    return last[0]
}

// The form owns its action and validation. The page lays the action out below the scroll area.
private class ActionSlot {
    var render by mutableStateOf<(@Composable () -> Unit)?>(null)
    var height by mutableIntStateOf(0)
    /** 대화 아래에 있는 추천 질문과 입력란의 높이. */
    var chat by mutableIntStateOf(0)
    /** 대화 화면에서 머리글과 추천 질문, 입력란이 모두 들어가는 데 드는 높이. */
    var needs by mutableIntStateOf(0)
    val foot get() = if (render != null) height else chat
}
/** 맨 위에 있는 화면의 고정 단추. 알림이 그 위에 선다. */
private class Footing { var slot by mutableStateOf<ActionSlot?>(null) }
private val LocalFooting = staticCompositionLocalOf<Footing> { error("Missing footing") }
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

@OptIn(ExperimentalLayoutApi::class)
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
                PressText({ model.error = null }) { Text("확인") }
            })
    }
    // 대화 화면을 떠나 있는 동안 연결이나 동의가 바뀌어도 하던 요청을 멈춘다.
    val secretary = outsideAi?.secretary
    LaunchedEffect(secretary) { nav.assistant.serve(secretary) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    var feedbackRoute by remember { mutableStateOf<Route?>(null) }
    val notify: (Told) -> Unit = { told ->
        feedbackRoute = nav.current
        haptic.performHapticFeedback(HapticFeedbackType.Confirm)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            if (snackbar.showSnackbar(told) == SnackbarResult.ActionPerformed) told.undo?.invoke()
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
            val tab = nav.current.page.tab
            val dock = remember { Animatable(if (tab == null) 0f else 1f) }
            LaunchedEffect(tab != null, typing) {
                // 글자판이 다 내려간 뒤에 아래에서 올라온다.
                if (typing) dock.snapTo(0f)
                else if (tab == null) dock.animateTo(0f, tween(140)) else dock.animateTo(1f, tween(220))
            }
            val leaving by remember { derivedStateOf { dock.value > 0f } }
            // 메뉴가 없는 화면으로 넘어가는 동안에는 떠나온 화면의 카드가 막대와 함께 내려간다.
            val under = if (tab != null) nav.current else nav.stack.lastOrNull { it.page.tab != null }
            val card = under?.let { model.guideStep(nav, it) }.takeUnless { typing }
            val hidden = nav.hiddenSpaces.takeIf { card?.tab == GuideTab.SPACES }.orEmpty()
            val step = remember(card, hidden) { card?.without(hidden) }
            val told = step?.tab.takeIf { tab != null }
            LaunchedEffect(told) {
                val seen = model.guide.visited(told ?: return@LaunchedEffect)
                if (seen != model.guide) nav.revealing = told
                model.updateGuide(seen)
            }
            // 대화가 있으면 그 탭에는 카드가 나오지 않는다. 본 것으로 세지 않으면 `다음`이 그 탭으로만 돌아가 끝나지 않는다.
            // 예시에서 나눈 대화는 세지 않는다. 예시를 나가면 대화도 지워져 카드가 나온다.
            val talking = nav.assistant.started && !model.state.demo
            LaunchedEffect(model.guide, talking) {
                if (talking) model.updateGuide(model.guide.visited(GuideTab.ASSISTANT))
            }
            // 막대가 설 자리는 메뉴가 있는 화면마다 스스로 비운다. 막대가 드나들어도 떠나거나 돌아오는 화면의
            // 높이가 그대로여서, 맨 아래까지 내려 본 자리를 잃거나 아래의 단추가 튀지 않는다.
            val barHeight = remember { mutableIntStateOf(0) }
            // 안내 카드의 높이는 탭마다 다르다. 탭을 옮기는 동안 떠나는 화면이 제 카드의 높이를 그대로 비우게 따로 기억한다.
            val cardHeights = remember { mutableStateMapOf<GuideTab, Int>() }
            val docking = Modifier.graphicsLayer {
                translationY = (barHeight.intValue + (step?.tab?.let(cardHeights::get) ?: 0)) * (1 - dock.value)
                alpha = dock.value
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            // 글자판이 가린 만큼은 이미 비어 있다. 막대의 자리와 더하지 않고 모자란 만큼만 비우면, 글자판이 오르내리는 동안
            // 화면이 원래보다 길어지지 않아 맨 아래까지 내려 본 자리가 밀리지 않는다. 글자판의 높이는 바깥과 다른 때에 읽을 수 있어,
            // 화면이 받은 높이로 모자란 만큼을 센다.
            val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            val window = LocalWindowInfo.current
            val rising = WindowInsets.imeAnimationTarget
            val room = { route: Route, given: Int ->
                val whole = window.containerSize.height - bars.getTop(density) - bars.getBottom(density)
                // 카드의 자리는 글자판이 떠도 남긴다. 떠나거나 돌아오는 화면이 그만큼 길어지면 보던 자리를 잃는다.
                val told = model.guideStep(nav, route)?.tab
                val full = barHeight.intValue + (told?.let(cardHeights::get) ?: 0)
                // 막대와 카드가 글자판보다 높으면 LEAP AI의 입력란 아래에 빈 띠가 생긴다. 글자판이 다 올라올 높이까지만 비운다.
                // 올라오는 동안에 화면이 길어졌다가 줄지 않아, 캐릭터와 인사가 내려오다 말고 돌아가지 않는다.
                val coming = rising.getBottom(density)
                val kept = if (typing && coming > 0 && route == nav.current && told == GuideTab.ASSISTANT) minOf(full, maxOf(coming, barHeight.intValue)) else full
                (kept - (whole - given)).coerceIn(0, kept)
            }
            // 화면을 바꾼 누르기에 이어 급하게 한 번 더 누른 것이 막 놓인 화면이나 메뉴를 누르지 않게 한다.
            val tap = remember { LastTap() }
            val footing = remember { Footing() }
            val floor = remember { mutableIntStateOf(0) }
            Layout({
                Box {
                    CompositionLocalProvider(LocalFooting provides footing,
                        LocalGuide provides remember(step) { step?.let { GuideTarget(it, nav) } }) {
                        key(nav.epoch) { Screens(model, nav, dock, room, notify) }
                    }
                }
                Toast(snackbar)
                if (!typing && (tab != null || leaving)) {
                    val last = tab ?: nav.stack.lastOrNull { it.page.tab != null }?.page?.tab ?: Page.HOME
                    val place = if (tab == null) passing.then(docking) else docking
                    TabBar(nav, last, place)
                    if (step != null) GuideCard(step, model.guide, with(density) { window.containerSize.height.toDp() }, place, skip = {
                        model.updateGuide(GuideProgress.done)
                        notify(Told("‘내 정보 → 사용법’에서 다시 볼 수 있어요", undo = null, done = false))
                    }) {
                        val next = model.guide.next(step.tab)
                        if (next != null) nav.guideTo(next)
                        else {
                            model.updateGuide(GuideProgress.done)
                            nav.select(Page.HOME)
                        }
                    }
                }
            }, Modifier.widthIn(max = PAGE_WIDTH).fillMaxSize().ignoreSecondTap(tap, nav.current.key)) { parts, limits ->
                val bar = parts.getOrNull(2)?.measure(limits.copy(minHeight = 0))
                // LEAP AI에서는 카드가 가리키는 예시와 입력란이 눌리지 않게 그만큼을 남긴다. 카드의 글은 안에서 밀어 읽는다.
                val most = if (step?.tab == GuideTab.ASSISTANT) maxOf(limits.maxHeight - (bar?.height ?: 0) - (footing.slot?.needs ?: 0), 150.dp.roundToPx()) else limits.maxHeight
                val guide = parts.getOrNull(3)?.measure(limits.copy(minHeight = 0, maxHeight = minOf(most, limits.maxHeight)))
                if (bar != null) barHeight.intValue = bar.height
                if (guide != null && step != null) cardHeights[step.tab] = guide.height
                val screens = parts[0].measure(limits)
                val toast = parts[1].measure(limits.copy(minWidth = 0, minHeight = 0))
                // 알림은 화면 위에 떠서 내용의 높이를 바꾸지 않고, 메뉴와 안내 카드, 고정된 단추와 입력란을 가리지 않게 그 위에 선다. 다른 화면으로 떠나면 있던 자리에서 사라진다.
                if (nav.current == feedbackRoute) floor.intValue =
                    (if (tab == null) 0 else (bar?.height ?: 0) + (guide?.height ?: 0)) + (footing.slot?.foot ?: 0)
                layout(limits.maxWidth, limits.maxHeight) {
                    screens.place(0, 0)
                    val top = limits.maxHeight - (bar?.height ?: 0)
                    toast.place((limits.maxWidth - toast.width) / 2, limits.maxHeight - floor.intValue - toast.height)
                    guide?.place(0, top - guide.height)
                    bar?.place(0, top)
                }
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
private fun Screens(
    vm: ConceptModel, nav: Navigation, dock: Animatable<Float, AnimationVector1D>, room: (Route, Int) -> Int,
    notify: (Told) -> Unit,
) {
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
        // 메뉴가 없는 화면에서 돌아갈 때는 막대도 손가락을 따라 올라온다.
        val docking = origin.page.tab == null && previous.page.tab != null
        try {
            events.collect { event ->
                val pulled = event.progress.coerceIn(0f, 1f)
                if (docking) dock.snapTo(FastOutSlowInEasing.transform(pulled))
                progress.seekTo(pulled, previous)
            }
            if (nav.current == origin) nav.pop()
        } catch (e: CancellationException) {
            scope.launch { if (docking && nav.current == origin) dock.animateTo(0f, tween(140)) }
            scope.launch { if (nav.current == origin) progress.animateTo(origin) }
            throw e
        }
    }
    SharedTransitionLayout(Modifier.fillMaxSize()) {
        val shared = this
        transition.AnimatedContent(
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val backwards = targetState.layer < initialState.layer
                val detail = if (backwards) initialState.page else targetState.page
                val duration = 280
                // Without a size animation nothing is clipped, so the page keeps painting under the status bar.
                when {
                    // 두 화면의 바탕이 같아서 위에 놓인 쪽만 옅어지거나 짙어지고, 새 내용은 [sidling]이 옆에서 들여온다.
                    backwards && targetState.page.isTab && initialState.page.isTab ->
                        (EnterTransition.None togetherWith fadeOut(tween(100))).using(null)
                    targetState.page.isTab && initialState.page.isTab ->
                        (fadeIn(tween(100)) togetherWith ExitTransition.KeepUntilTransitionsFinished).using(null)
                    detail in JOINED ||
                        (initialState.page == Page.CANDIDATE && targetState.page == Page.SUBS) -> {
                        // The service mark and name settle before detailed amounts appear beneath them.
                        (fadeIn(tween(140, delayMillis = 135)) togetherWith fadeOut(tween(130))).using(null)
                    }
                    backwards -> {
                        val reveal = slideInHorizontally(tween(duration)) { -it / 12 } +
                            scaleIn(tween(duration), initialScale = STEP_BACK) + fadeIn(tween(duration), initialAlpha = .7f)
                        (reveal togetherWith slideOutHorizontally(tween(duration)) { it }).using(null)
                    }
                    else -> {
                        val cover = slideOutHorizontally(tween(320, easing = settle)) { -it / 12 } +
                            scaleOut(tween(320, easing = settle), targetScale = STEP_BACK) + fadeOut(tween(320), targetAlpha = .7f)
                        (slideInHorizontally(tween(320, easing = settle)) { it } togetherWith cover).using(null)
                    }
                }.apply { targetContentZIndex = targetState.layer }
            },
        ) { route ->
            val motion = remember { Continuity(shared, this) }
            val fromReview = remember(route) { nav.previous?.page == Page.REVIEW }
            // 저장하거나 지우면 기록이 바뀌면서 화면이 떠난다. 떠나는 동안 바뀐 기록으로 다시 그리면 방금 저장한 것을 두고
            // "같은 이름의 자산이 있어요"라고 묻거나 "이 자산은 삭제됐어요"가 비친다.
            val seen = remember { arrayOfNulls<ConceptUiState>(1) }
            if (nav.current == route) seen[0] = vm.state
            val c = Concept(vm, route, nav, fromReview, seen[0], notify)
            DisposableEffect(route) {
                onDispose {
                    if ((!route.page.isTab || route.visit != 0) && route !in nav.stack) holder.removeState(route.key)
                }
            }
            val from = transition.currentState.page
            val to = transition.targetState.page
            // 아래 메뉴에서 고른 화면만 옆에서 밀려 들어오고 카드가 다시 떠오른다. 뒤로 돌아온 화면은 보던 그대로 있다.
            val step = remember { if (route == nav.current && !nav.returned && from.isTab && to.isTab) to.compareTo(from).coerceIn(-1, 1) else 0 }
            // 이어지는 그림이 있는 화면은 그림이 먼저 자리를 잡으므로 카드가 따로 떠오르지 않는다.
            val plain = route.page in JOINED || from == Page.CANDIDATE
            holder.SaveableStateProvider(route.key) {
                // 화면이 바뀌는 동안 떠나는 화면에는 테두리를 두르지 않는다.
                val guide = LocalGuide.current?.takeIf { route == current && it.step.tab == route.page.guide }
                CompositionLocalProvider(LocalMotion provides motion, LocalEntrance provides rememberEntrance(plain, again = step != 0), LocalGuide provides guide) {
                    PageBody(c, route == current, { room(route, it) }, Modifier.sidling(step))
                }
            }
        }
    }
}

/** 목록의 그림과 이름이 그대로 이어지는 화면. */
private val JOINED = setOf(Page.CANDIDATE, Page.REVIEW, Page.SUB)
/** 새 화면에 자리를 내준 화면이 뒤로 물러난 크기. */
private const val STEP_BACK = .95f

/** 떠나는 중인 것은 보이기만 하고 누르거나 읽을 수 없다. */
internal val passing = Modifier.clearAndSetSemantics {}.pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
    }
}

/** 받은 높이에서 [room]만큼 아래를 비운다. 높이를 놓을 때 읽으므로 막대의 높이를 안 그 장면에서 바로 맞는다. */
private fun Modifier.bottomRoom(room: (Int) -> Int) = layout { measurable, limits ->
    val kept = room(limits.maxHeight)
    val page = measurable.measure(limits.offset(vertical = -kept))
    layout(page.width, page.height + kept) { page.place(0, 0) }
}

/** [room]은 메뉴가 있는 화면이 비울 높이다. [modifier]는 바탕과 머리글을 뺀 내용만 움직인다. */
@Composable
private fun PageBody(c: Concept, active: Boolean, room: (Int) -> Int, modifier: Modifier) {
    val route = c.route
    val slot = remember { ActionSlot() }
    val footing = LocalFooting.current
    if (active) SideEffect { footing.slot = slot }
    val scroll = rememberScrollState()
    val focus = LocalFocusManager.current
    val keys = LocalSoftwareKeyboardController.current
    var writing by remember { mutableStateOf(false) }
    // 글자판은 화면이 떠나기 시작할 때 함께 내린다. 다 떠날 때까지 두면 돌아온 화면의 아래를 한참 가린다.
    LaunchedEffect(active) {
        if (!active && writing) {
            focus.clearFocus()
            keys?.hide()
        }
    }
    val touch = (if (!active) passing else if (route.page.asks) Modifier else Modifier.semantics { paneTitle = route.title })
        .onFocusChanged { writing = it.hasFocus }
    val grouped = route.page.tab != null || route.page in setOf(
        Page.PERKS, Page.AI_CONNECT, Page.SECRETARY, Page.MONEY, Page.COMPARE, Page.RECEIPTS, Page.INSIGHTS, Page.DETECTION_SETTINGS, Page.BANK_SETTINGS,
        Page.CANCEL_CONSENT, Page.BROWSER_CONSENT, Page.GOAL_PICKER, Page.GOAL_REVIEW, Page.RULES, Page.WATCH, Page.FORECAST, Page.PURCHASE, Page.STATEMENT, Page.TASKS, Page.CUSTOM_SPACE, Page.SAVE_PLAN, Page.PASTE, Page.HELP,
    )
    // 한 번에 하나씩 묻는 화면은 바탕이 달라도 글의 왼쪽 끝이 같다.
    val narrow = grouped && route.page != Page.SAVE_PLAN
    val wide = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width > PAGE_WIDTH.roundToPx() }
    val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout)
    val above = bars.getTop(LocalDensity.current)
    val bottom = bars.getBottom(LocalDensity.current)
    val below = if (route.page.tab == null) bottom else 0
    // 막대 뒤도 스스로 칠한다. 그러지 않으면 이 화면이 덮은 화면의 글자가 막대 뒤로 비친다.
    val frame = if (route.page.tab == null) Modifier else Modifier.plainBackground(backdrop, 0, bottom).bottomRoom(room)
    val background = if (LocalGlass.current) Modifier.glassBackground(grouped, wide, above, below)
        else Modifier.plainBackground(if (grouped) backdrop else paper, above, below)
    if (route.page == Page.ASSISTANT) {
        val state = c.state
        val ideas = c.vm.ideas()
        val outside = outsideAi
        val turnOn = outside?.secretaryPage.takeIf { outside?.secretary == null }
        // 먼저 살펴본 것은 내 기록에 관한 말이라 예시 내역에는 섞지 않는다.
        val daily = outside?.daily.takeUnless { state.demo }
        AssistantScreen(
            onConnect = turnOn?.let { page -> { c.open(page) } },
            connectLabel = if (turnOn == Page.SECRETARY) "비서 켜기" else null,
            lapsed = outside?.lapsed == true,
            secretary = outside?.secretary,
            book = c.vm::book,
            noticed = c.vm.noticed,
            unread = c.vm.detection.unread,
            daily = daily?.today,
            dailyNoticed = daily?.noticed,
            openPlan = route.key.takeIf { route.id == OPEN_PLAN },
            openReview = route.key.takeIf { route.id == OPEN_REVIEW },
            session = c.assistant,
            goals = state.goalViews(state.today),
            tasks = state.tasks,
            advice = ideas.asShown().map { Advice(it.key, it.title, it.reason, it.action) },
            onRecord = c.vm::record,
            onEdit = c::edit,
            cancel = c.cancelHost(),
            onGoal = c::openPlanGoal,
            goalActionLabel = state.planGoalLabel(),
            onSavePlan = { c.open(Page.SAVE_PLAN) },
            onPurchaseDraft = { price -> c.open(Page.PURCHASE) { purchaseAmount = price } },
            onBudget = { request, view ->
                when (view) {
                    io.github.xkg4real.leap.agent.BudgetView.FORECAST -> c.open(Page.FORECAST) { budget = request }
                    io.github.xkg4real.leap.agent.BudgetView.PURCHASE -> c.open(Page.PURCHASE) {
                        budget = request
                        purchaseAmount = request.price
                        purchaseLiving = request.living
                        purchaseExtra = request.extra
                    }
                    io.github.xkg4real.leap.agent.BudgetView.WATCH -> c.open(Page.WATCH) {
                        flexibleDraft = io.github.xkg4real.leap.assistant.ui.FlexibleWatchDraft(request.reserve, request.limit, request.living)
                    }
                }
            },
            onRuleDraft = { request -> c.open(Page.RULES) { ruleInput.value = RuleInput(request) } },
            onFlexibleWatchDraft = { request -> c.open(Page.WATCH) { flexibleDraft = request } },
            onCompoundWatchDraft = { request -> c.open(Page.WATCH) { compoundDraft = request } },
            onWatchDraft = { reserve, cap -> c.open(Page.WATCH) { watchDraft = reserve to cap } },
            records = state.records,
            today = state.today,
            onBack = c::back,
            onOpen = c::open,
            modifier = frame.then(background).then(touch).then(modifier),
            demo = state.demo,
            bankPlans = state.bankPlans,
            receipts = c.vm.payments,
            signals = c.vm.signals,
            access = detectionAccess(c),
            hiddenSignals = c.vm.hiddenSignals,
            samples = state.charges,
            assets = state.balances,
            router = outside?.router,
            otherNames = c.vm.names,
            // 카드가 말하는 예시에 테두리를 두르고, 가려져 있으면 보이게 민다. 옆으로 미는 줄이라 바깥에 그리면 잘린다.
            guided = LocalGuide.current?.let { Modifier.guided(CHARGE_EXAMPLE, 20.dp, across = (-1).dp, along = (-1).dp) },
            footed = { slot.chat = it },
            needed = { slot.needs = it },
        )
        return
    }
    Column(frame.fillMaxSize().then(background).then(touch)) {
        // 머리글은 메뉴마다 같은 자리에 있으므로 그대로 두고 아래의 내용만 움직인다.
        AppBar(c)
        val body = modifier.weight(1f).fillMaxWidth()
        if (route.page == Page.LAB) {
            val lab = LocalContext.current.applicationContext as? CollectionLab
            if (lab != null) MaterialTheme { lab.Screen(LocalResumeCount.current) }
            return@Column
        }
        if (route.page == Page.BANK) {
            BankScreen(c, body.padding(horizontal = 12.dp))
        } else if (route.page == Page.INSIGHTS) {
            DetectionFeed(c, body.padding(horizontal = 12.dp))
        } else if (route.page == Page.RECEIPTS) {
            ReceiptSearch(c, body.padding(horizontal = 12.dp))
        } else Column(body.verticalScroll(scroll)
            // 하나씩 묻는 화면은 질문이 스스로 튀어나온다.
            .then(if (route.page.asks) Modifier else Modifier.risingWhole())
            .padding(horizontal = if (narrow) 12.dp else 24.dp)) {
            CompositionLocalProvider(LocalAction provides slot, LocalGround provides if (grouped) backdrop else paper) {
                when (route.page) {
                    Page.HOME -> Home(c)
                    Page.SPACES -> Spaces(c)
                    Page.SPACE_DETAIL -> SpaceDetail(c)
                    Page.GOALS, Page.GOAL_REVIEW -> Goals(c)
                    Page.GOAL_PICKER -> GoalPicker(c)
                    Page.RULES -> RulesScreen(c)
                    Page.WATCH -> WatchScreen(c)
                    Page.FORECAST -> ForecastScreen(c)
                    Page.PURCHASE -> PurchaseScreen(c)
                    Page.STATEMENT -> StatementScreen(c)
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
                    Page.CANCEL_CONSENT -> cancelPilot?.ConsentScreen(c::back)
                    Page.BROWSER_CONSENT -> cancelBrowser?.ConsentScreen(c::back)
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
                    // 입력란의 키가 화면 상태에 섞여 저장되지 않게 한다.
                    Page.AI_CONNECT -> CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                        (LocalContext.current.applicationContext as? OwnKeyAi)?.ConnectScreen(KeyLinks({ c.open(Page.ASSISTANT) }, { c.open(Page.SENT) }) { c.showing })
                    }
                    Page.SECRETARY -> outsideAi?.setup?.Screen(SetupLinks({ c.open(Page.ASSISTANT) }, { c.open(Page.SENT) }, { c.open(Page.POLICY) }, c::back) { c.showing })
                    else -> SecondaryScreen(c)
                }
            }
        }
        slot.render?.let { block ->
            Column(Modifier.fillMaxWidth().onSizeChanged { slot.height = it.height }
                .padding(horizontal = if (narrow) 16.dp else 24.dp, vertical = 10.dp)) { block() }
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
                PressIcon(onClick = c::back, modifier = Modifier.semantics { contentDescription = "뒤로" }) { Symbol("back") }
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
                SoftAction({ c.open(Page.ASSISTANT) }, Modifier, if (LocalGlass.current) Modifier.glassButton(softShape) else Modifier.background(sky, softShape)) {
                    Symbol("chat", 19, blue)
                    Gap(5)
                    Text(if (compact) "AI" else "AI에게 묻기", style = MaterialTheme.typography.bodySmall,
                        color = blue, modifier = if (compact) Modifier.clearAndSetSemantics {
                            contentDescription = "AI에게 묻기"
                        } else Modifier)
                }
            } else if (c.state.demo) PressText(onClick = { c.open(Page.SCENARIOS) }) {
                Text(if (compact) "예시" else "12.20 · 예시", color = muted, style = MaterialTheme.typography.bodySmall)
                Gap(3)
                Symbol("down", 14, muted)
            }
            val hasDot = c.state.hasReminder || (!c.state.demo && c.state.reminders && c.vm.signals.isNotEmpty())
            PressIcon(onClick = { c.open(Page.ACTIVITY) }, modifier = Modifier.semantics {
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
            // 한 번에 하나씩 묻는 화면에서는 휴대폰의 뒤로 가기와 똑같이 앞 질문으로 간다.
            val back = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            PressIcon(onClick = { back?.onBackPressed() ?: c.back() }, modifier = Modifier.semantics { contentDescription = "뒤로" }) { Symbol("back") }
            Text(c.route.title,
                style = MaterialTheme.typography.titleMedium, color = ink, modifier = Modifier.weight(1f))
            if (c.state.demo) Text("예시", color = muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 12.dp))
        }
    }
}

@Composable
private fun TabBar(nav: Navigation, activeTab: Page, modifier: Modifier = Modifier) {
    val tabs = Page.entries.filter { it.isTab }
    val narrow = compact
    fun weight(tab: Page) = when (tab) {
        Page.ASSISTANT -> 1.32f
        Page.MORE -> 1.2f
        else -> 1f
    }
    val weights = tabs.map(::weight)
    val index = tabs.indexOf(activeTab).coerceAtLeast(0)
    // 가는 쪽의 끝이 먼저 닿고 반대쪽이 따라와, 알약이 조금 늘어났다가 돌아온다.
    val move = updateTransition(index, label = "Selected tab")
    val start = move.animateFloat({ tween(if (targetState > initialState) 300 else 200, easing = settle) }, label = "Start") { weights.take(it).sum() }
    val end = move.animateFloat({ tween(if (targetState > initialState) 200 else 300, easing = settle) }, label = "End") { weights.take(it + 1).sum() }
    val glass = LocalGlass.current
    val bar = if (glass) Modifier.glassSurface(CircleShape, dock = true)
        else Modifier.shadow(9.dp, CircleShape, spotColor = Color(0x40203A5C), ambientColor = Color(0x30203A5C)).background(paper)
    val selection = if (glass) Modifier.glassSelection(CircleShape) else Modifier.background(sky, CircleShape)
    Box(modifier.fillMaxWidth().padding(horizontal = if (narrow) 6.dp else 14.dp)
        .padding(top = 6.dp, bottom = 8.dp).then(bar).padding(5.dp)) {
        Box(Modifier.matchParentSize().layout { measurable, constraints ->
            val cell = constraints.maxWidth / weights.sum()
            val left = (cell * start.value).roundToInt()
            val pill = measurable.measure(Constraints.fixed((cell * end.value).roundToInt() - left, constraints.maxHeight))
            layout(constraints.maxWidth, constraints.maxHeight) { pill.place(left, 0) }
        }.then(selection))
        Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { tab ->
                val selected = tab == activeTab
                val color by animateColorAsState(if (selected) blue else muted, tween(160), label = "Tab")
                Column(Modifier.weight(weight(tab)).clip(CircleShape)
                    .selectable(selected, null, PressRipple(Pressed.ICON), role = Role.Tab) { nav.select(tab) }
                    .heightIn(min = 54.dp).padding(vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Box(Modifier.nudging(selected) { !nav.returned }) { Symbol(tab.icon, 22, color) }
                    Text(tab.label, style = MaterialTheme.typography.labelSmall, color = color,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        }
    }
}

/** 메뉴를 고른 순간 그림만 살짝 커졌다가 돌아온다. 뒤로 와서 표시가 옮겨 온 것이면 커지지 않는다. */
@Composable
private fun Modifier.nudging(selected: Boolean, chosen: () -> Boolean): Modifier {
    val size = remember { Animatable(1f) }
    val before = remember { booleanArrayOf(selected) }
    LaunchedEffect(selected) {
        val now = selected && !before[0] && chosen()
        before[0] = selected
        // 눌려 줄어든 것이 돌아오는 사이에 커지면 서로 지워진다. 눌림이 끝나 갈 때 커진다.
        if (now) delay(100)
        size.animateTo(1f, Feel.medium(), initialVelocity = if (now) NUDGE else size.velocity)
    }
    return graphicsLayer {
        scaleX = size.value
        scaleY = size.value
    }
}

/** 이 빠르기로 떠밀면 [Feel.medium]에서 1.12배까지 커진다. */
internal const val NUDGE = 4.5f
