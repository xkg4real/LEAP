package io.github.xkg4real.leap.concept

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.Stage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class ConceptActivity : ComponentActivity() {
    private val model by viewModels<ConceptModel>()
    private val navigation by viewModels<Navigation>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val night = when (model.state.mode) {
                DisplayMode.LIGHT -> false
                DisplayMode.DARK -> true
                DisplayMode.SYSTEM -> isSystemInDarkTheme()
            }
            ConceptTheme(night) {
                val bg = paper.toArgb()
                LaunchedEffect(night) {
                    val style = if (night) SystemBarStyle.dark(0) else SystemBarStyle.light(0, bg)
                    enableEdgeToEdge(style, style)
                }
                ConceptApp(model, navigation)
            }
        }
    }
}

internal enum class Page(val label: String, val icon: String = "") {
    HOME("전체", "home"), SUBS("구독", "subs"), FIXED("고정비", "fixed"),
    PERKS("혜택", "gift"), MORE("기타", "more"),
    MONEY("정기지출"), CANDIDATE("새로 발견한 결제"), SERVICES("해지 안내"),
    GUIDE("해지 방법"), FORM("해지 신청 기록"), REVIEW("결제 확인"), BILL("고정비 상세"),
    BENEFIT("혜택 상세"), SCENARIOS("체험 시나리오"), PREFS("결제 알림"),
    SOURCES("감지 범위"), LOG("활동 기록"), PRIVACY("개인정보 보호"),
    ACTIVITY("알림"), SUB("구독 상세");

    val isTab get() = icon.isNotEmpty()
}

internal data class Route(
    val page: Page, val id: String = "", val channel: BillingChannel? = null, val visit: Int = 0,
) {
    val key get() = "${page.name}-${id}-${visit}"
}

internal class Navigation : ViewModel() {
    var stack by mutableStateOf(listOf(Route(Page.HOME)))
        private set
    var epoch by mutableIntStateOf(0)
        private set
    private var visit = 0
    val current get() = stack.last()
    val previous get() = stack.dropLast(1).lastOrNull()

    fun select(page: Page) {
        stack = if (page == Page.HOME) listOf(Route(page)) else listOf(Route(Page.HOME), Route(page))
    }
    fun push(page: Page, id: String, channel: BillingChannel?) {
        if (page.isTab) return select(page)
        stack = stack + Route(page, id, channel, ++visit)
    }
    fun pop() { if (stack.size > 1) stack = stack.dropLast(1) }
    fun saved(id: String) {
        val prior = stack.takeWhile { it.page !in listOf(Page.SERVICES, Page.GUIDE, Page.FORM) }
        stack = if (prior.lastOrNull()?.page == Page.REVIEW) prior
        else prior + Route(Page.REVIEW, id, visit = ++visit)
    }
    fun focusSubscription(id: String) {
        stack = listOf(Route(Page.HOME), Route(Page.SUBS, id, visit = ++visit))
    }
    fun restart() {
        select(Page.HOME)
        epoch++
    }
}

/** Each outgoing screen keeps its own route until the transition completes. */
internal class Concept(
    val vm: ConceptModel, val route: Route, private val nav: Navigation,
    val fromReview: Boolean, private val notify: (String, (() -> Unit)?) -> Unit,
) {
    val state get() = vm.state
    fun open(page: Page, id: String = "", channel: BillingChannel? = null) {
        if (nav.current == route) nav.push(page, id, channel)
    }
    fun back() { if (nav.current == route) nav.pop() }
    fun saved(id: String) = nav.saved(id)
    fun showTracked(id: String) = nav.focusSubscription(id)
    fun reset(scenario: Scenario) { vm.reset(scenario); nav.restart() }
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
private fun ConceptApp(model: ConceptModel, nav: Navigation) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val snackbar = remember { SnackbarHostState() }
    val notify: (String, (() -> Unit)?) -> Unit = { message, undo ->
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
        if (nav.current.page == Page.FORM) snackbar.currentSnackbarData?.dismiss()
    }
    Surface(Modifier.fillMaxSize(), color = paper) {
        Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    CompositionLocalProvider(LocalSnackbar provides snackbar) {
                        key(nav.epoch) { Screens(model, nav, notify) }
                    }
                }
                if (nav.current.page.isTab) TabBar(nav)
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
            boundsTransform = { _, _ -> tween(if (id.startsWith("tracking-")) 320 else 280, easing = FastOutSlowInEasing) })
    }
}

/** Keep the selected service name alongside its icon while it changes type size. */
@Composable
internal fun Modifier.joinName(): Modifier {
    val motion = LocalMotion.current ?: return this
    val id = LocalMarkKey.current ?: return this
    return with(motion.scope) {
        this@joinName.sharedBounds(rememberSharedContentState("name-$id"), motion.visibility,
            boundsTransform = { _, _ -> tween(if (id.startsWith("tracking-")) 320 else 280, easing = FastOutSlowInEasing) })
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
                val dir = if (backwards) -1 else 1
                if (targetState.page.isTab && initialState.page.isTab) {
                    fadeIn(tween(160)) togetherWith fadeOut(tween(110))
                } else {
                    (slideInHorizontally(tween(280, easing = FastOutSlowInEasing)) { dir * it / 7 } +
                        fadeIn(tween(165, delayMillis = 95))) togetherWith
                        (slideOutHorizontally(tween(240)) { -dir * it / 10 } + fadeOut(tween(95)))
                }.using(null)
            },
        ) { route ->
            val motion = remember { Continuity(shared, this) }
            val fromReview = remember(route) { nav.previous?.page == Page.REVIEW }
            val c = Concept(vm, route, nav, fromReview, notify)
            DisposableEffect(route) {
                onDispose {
                    if (!route.page.isTab && route !in nav.stack) holder.removeState(route.key)
                }
            }
            holder.SaveableStateProvider(route.key) {
                CompositionLocalProvider(LocalMotion provides motion) {
                    PageBody(c, route == current)
                }
            }
        }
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
    Column(Modifier.fillMaxSize().then(touch)) {
        AppBar(c)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
            .padding(horizontal = 24.dp)) {
            CompositionLocalProvider(LocalAction provides slot) {
                when (route.page) {
                    Page.HOME -> Home(c)
                    Page.SUBS -> Subscriptions(c)
                    Page.MONEY -> Monthly(c)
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
        if (active) SnackbarHost(LocalSnackbar.current, modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Snackbar(it, containerColor = ink, contentColor = paper, actionColor = paper,
                shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
        }
        slot.render?.let { block ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp)) { block() }
        }
    }
}

@Composable
private fun AppBar(c: Concept) {
    val page = c.route.page
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (page.isTab) {
            Gap(12)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(painter = androidx.compose.ui.res.painterResource(R.drawable.brand_mark),
                    contentDescription = null, tint = teal, modifier = Modifier.size(26.dp)
                        .graphicsLayer { scaleX = 2.15f; scaleY = 2.15f })
                Gap(7)
                Text("LEAP", color = ink, fontSize = 21.sp, fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-.55).sp, maxLines = 1)
            }
            TextButton(onClick = { c.open(Page.SCENARIOS) }) {
                Text(if (compact) "예시" else "12.20 · 예시", color = muted, style = MaterialTheme.typography.bodySmall)
                Gap(3)
                Symbol("down", 14, muted)
            }
            IconButton(onClick = { c.open(Page.ACTIVITY) }, modifier = Modifier.semantics { contentDescription = "알림" }) {
                Box {
                    Symbol("bell", 23)
                    if (c.state.reminders && c.state.records.any { it.remind && it.stage(c.state.today) == Stage.DUE })
                        Box(Modifier.align(Alignment.TopEnd).size(8.dp).background(teal, CircleShape).border(1.dp, paper, CircleShape))
                }
            }
        } else {
            IconButton(onClick = c::back, modifier = Modifier.semantics { contentDescription = "뒤로" }) { Symbol("back") }
            Text(if (page == Page.FORM && c.route.channel == null) "일정 수정" else page.label,
                style = MaterialTheme.typography.titleMedium, color = ink, modifier = Modifier.weight(1f))
            Text("예시", color = muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 12.dp))
        }
    }
}

@Composable
private fun TabBar(nav: Navigation) {
    Rule()
    Row(Modifier.fillMaxWidth().selectableGroup().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.Top) {
        Page.entries.filter { it.isTab }.forEach { tab ->
            val selected = tab == nav.current.page
            val color by animateColorAsState(if (selected) teal else muted, tween(160), label = "Tab")
            Column(Modifier.weight(1f).selectable(selected, role = Role.Tab) { nav.select(tab) }
                .heightIn(min = 65.dp).padding(vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Symbol(tab.icon, 23, color)
                Text(tab.label, style = MaterialTheme.typography.labelSmall, color = color,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}
