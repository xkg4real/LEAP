package io.github.xkg4real.leap.concept

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.outside.OutsideAi
import io.github.xkg4real.leap.outside.OwnKeyAi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** [Page.ASSISTANT]에 넘겨, 오늘 살펴본 결과와 제안 카드를 대화에 넣게 한다. [OPEN_PLAN]과 같은 자리다. */
internal const val OPEN_REVIEW = "open-review"

/** 밖으로 보낼 수 있는 앱. 스토어판에는 없다. */
internal val outsideAi: OutsideAi? @Composable get() = LocalContext.current.applicationContext as? OutsideAi
/** 그 가운데 본인 키로 회사에 바로 보내는 앱. */
internal val ownKey: OwnKeyAi? @Composable get() = outsideAi as? OwnKeyAi

/** 비서를 켜고 거두는 화면. 켤 수 없는 앱이면 null이다. */
internal val OutsideAi.secretaryPage: Page? get() = if (this is OwnKeyAi) Page.AI_CONNECT else if (setup != null) Page.SECRETARY else null

/** 비서가 살펴볼 기록의 지금 사본. 감지 중지를 확인하지 못했으면 결제는 조회하지 않고 이름만 가린다. */
internal fun ConceptModel.bookNow(share: Share) = AgentBook(state, LocalDate.ofEpochDay(state.today), readable, signals, bankRows, state.demo, share, veiled,
    kept = if (detection.failed && !state.demo) payments else emptyList())

/**
 * 비서에게 줄 기록. 가게의 이름은 감지 내역을 보고 가리므로 읽는 중이면 다 읽을 때까지 기다린다.
 * 읽지 못했으면 null이다. 이름까지 보내기로 했으면 가릴 것이 없어 읽은 것 없이 묻는다.
 */
internal suspend fun ConceptModel.book(share: Share): AgentBook? {
    snapshotFlow { detection.loading || detection.stopping }.first { !it }
    return if (detection.unread && !share.shops) null else bookNow(share)
}
private suspend fun ConceptModel.book(own: OutsideAi) = book(own.secretary?.share ?: Share())

/**
 * 그날 앱을 처음 열 때 비서가 먼저 살펴보게 한다. 하루에 한 번만 보내는 일과 요청을 이어 가는 일은 [OutsideAi.daily]가 맡으므로
 * 화면을 돌리거나 기록이 바뀔 때마다 다시 불러도 된다.
 */
@Composable
internal fun LookAhead(vm: ConceptModel) {
    val own = outsideAi ?: return
    val daily = own.daily ?: return
    val ready = !vm.loading && !vm.loadFailed && !vm.detection.loading && !vm.detection.stopping && !vm.state.demo && !vm.guide.showing
    LaunchedEffect(daily, own.secretary, vm.state, ready, vm.detection.unread) { if (ready) vm.book(own)?.let { daily.open(it) } }
}

/** 비서가 먼저 살펴본 결과. 제안과 같은 모양의 카드로 그 바로 위에 둔다. */
@Composable
internal fun DailyPanel(c: Concept) {
    val own = outsideAi ?: return
    val daily = own.daily?.takeUnless { c.state.demo } ?: return
    val doing = daily.doing
    val found = daily.today
    val problem = daily.problem
    if (doing == null && found == null && problem == null) return
    val scope = rememberCoroutineScope()
    Panel(bottom = 10) {
        // 살펴보기가 끝나면 화면 읽기가 새 제목을 알린다. 하고 있는 일은 자주 바뀌므로 따로 알리지 않는다.
        Section(when {
            doing != null -> "오늘 할 일을 먼저 살펴보고 있어요"
            found == null -> "오늘은 먼저 살펴보지 못했어요"
            found.items.isEmpty() -> "오늘 급한 일은 없어요"
            else -> "오늘 먼저 살펴봤어요"
        }, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        Gap(4)
        if (doing != null) Note(doing)
        else if (found != null) {
            Note("AI가 만든 답")
            if (found.items.isNotEmpty()) Gap(6)
            val ideas = c.vm.ideas()
            val offered = mutableSetOf<String>()
            for (item in found.items) {
                // 아래 카드에서 뺀 제안은 여기에서라도 열 수 있어야 한다.
                val idea = ideas.find { it.key == item.ideaKey }
                val link = item.link ?: idea?.let { AssistantLink.Suggestion(it.key, it.title) }
                LineItem(item.title, item.reason, icon = idea?.let(c.state::icon) ?: "task",
                    onClick = link?.let { { c.open(it) } })
                if (idea != null && offered.add(idea.key)) IdeaCheckAction(c, idea)
            }
            if (found.cards.isNotEmpty()) TextAction("정리할 것 보기", flush = true) { c.open(Page.ASSISTANT, OPEN_REVIEW) }
        } else {
            Note(problem.orEmpty())
            if (!daily.over) TextAction("다시 살펴보기", flush = true) {
                scope.launch { c.vm.book(own)?.let { daily.again(it) } ?: c.feedback("감지 내역을 읽지 못해 가게 이름을 가릴 수 없어요. 감지 설정에서 다시 읽어 주세요.") }
            }
        }
        if (doing != null || found?.cards?.isEmpty() == true || found == null && daily.over) Gap(10)
    }
    Gap(12)
}
