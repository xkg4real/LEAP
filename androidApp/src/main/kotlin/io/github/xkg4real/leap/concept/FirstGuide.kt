package io.github.xkg4real.leap.concept

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import io.github.xkg4real.leap.assistant.ui.PressButton
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.guide.Guide
import io.github.xkg4real.leap.guide.GuideProgress
import io.github.xkg4real.leap.guide.GuideStep
import io.github.xkg4real.leap.guide.GuideTab
import io.github.xkg4real.leap.guide.ManualPlace

/** 어디까지 봤는지는 이 휴대폰에만 남긴다. 기록도 백업도 아니므로 원장에 넣지 않는다. */
internal object GuideStore {
    private const val KEY = "seen"
    private fun preferences(context: Context) = context.getSharedPreferences("guide", Context.MODE_PRIVATE)
    fun saved(context: Context) = preferences(context).getString(KEY, null)
    fun save(context: Context, progress: GuideProgress) = preferences(context).edit { putString(KEY, progress.saved) }
}

internal val Page.guide get() = when (this) {
    Page.HOME -> GuideTab.TODAY
    Page.SPACES -> GuideTab.SPACES
    Page.ASSISTANT -> GuideTab.ASSISTANT
    Page.GOALS -> GuideTab.GOALS
    Page.MORE -> GuideTab.MORE
    else -> null
}

private val GuideTab.page get() = Page.entries.first { it.guide == this }

/** 지금 화면에 띄울 카드. 특정 목표처럼 하위 화면으로 연 탭과 예시, 대화를 시작한 뒤와 공간의 순서를 바꾸는 동안에는 띄우지 않는다. */
internal fun ConceptModel.guideStep(nav: Navigation, route: Route) = route.takeIf { it.id.isEmpty() }?.page?.guide
    ?.takeIf { guide.showing && !state.demo && !(it == GuideTab.ASSISTANT && nav.assistant.run { started || waiting }) && !(it == GuideTab.SPACES && nav.editingSpaces) }
    ?.let { Guide.step(it, recorded = it == GuideTab.TODAY && state.fillsToday) }

/**
 * 적은 내용이 오늘 화면의 첫 단추보다 먼저 나오는지. 정기지출이 없어도 달력과 목표, 점검, 제안이 [Home]의 맨 위에 와서 단추를 아래로 민다.
 * 결제 알림에서만 찾은 내용은 직접 적은 것이 아니라서 세지 않는다.
 */
private val ConceptUiState.fillsToday get() = expenses.isNotEmpty() || records.isNotEmpty() || goals.isNotEmpty() ||
    pendingTasks().isNotEmpty() || hasCalendar(LocalDate.ofEpochDay(today)) ||
    ideas(emptyList(), emptyList(), includePaused = true).isNotEmpty()

/** 카드가 말하는 단추의 이름과, 그 카드가 막 나온 화면인지. */
internal class GuideTarget(val step: GuideStep, private val nav: Navigation) {
    val waiting get() = nav.revealing == step.tab
    /** 한 번만 화면을 옮긴다. 저장하고 돌아왔을 때 보던 자리를 바꾸지 않는다. */
    suspend fun reveal(name: String, action: suspend () -> Unit) {
        if (!waiting || name != step.tips.firstOrNull()?.press) return
        action()
        nav.revealing = null
    }
}
internal val LocalGuide = compositionLocalOf<GuideTarget?> { null }

/**
 * 처음 안내가 말하는 단추에 파란 테두리를 두른다. 공통 단추와 줄은 제 이름으로 스스로 찾으므로 화면마다 적지 않아도 된다.
 * 단추 바깥에 그려서 파란 단추에서도 보인다. 움직이지 않는다.
 */
@Composable
internal fun Modifier.guided(name: String, corner: Dp, across: Dp = 4.dp, along: Dp = 4.dp): Modifier {
    val guide = LocalGuide.current ?: return this
    if (name !in guide.step.presses) return this
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(guide, guide.waiting) { guide.reveal(name, requester::bringIntoView) }
    val color = blue
    return bringIntoViewRequester(requester).drawWithContent {
        drawContent()
        val (x, y) = across.toPx() to along.toPx()
        drawRoundRect(color, Offset(-x, -y), Size(size.width + 2 * x, size.height + 2 * y),
            CornerRadius((corner + across).toPx()), style = Stroke(2.dp.toPx()))
    }
}

/** 탭 화면 아래에 붙는 안내 한 장. 설명은 누를 수 없는 글이고, 누를 수 있는 것은 두 단추뿐이다. */
@Composable
internal fun GuideCard(step: GuideStep, progress: GuideProgress, room: Dp, modifier: Modifier = Modifier, skip: () -> Unit, advance: () -> Unit) {
    val last = progress.next(step.tab) == null
    val total = GuideTab.entries.size
    val count = "탭 ${total}개 가운데 ${progress.count(step.tab)}개를 봤어요"
    // 가로 화면에서는 제목과 단추만 한 줄로 남긴다. 누를 곳은 테두리로 보이고, 화면 읽기에는 설명을 그대로 들려준다.
    val short = room < 480.dp
    val shape = RoundedCornerShape(24.dp)
    val surface = if (LocalGlass.current) Modifier.background(paper, shape).glassSurface(shape, dock = true)
        else Modifier.shadow(7.dp, shape).background(paper).border(1.dp, line, shape)
    Column(modifier.fillMaxWidth().padding(horizontal = if (compact) 6.dp else 14.dp).padding(top = 8.dp)
        // 설명하는 화면이 항상 보이게 자리를 남긴다.
        .heightIn(max = maxOf(room - 270.dp, 150.dp)).then(surface).testTag("first-guide")
        .semantics { paneTitle = "처음 안내" }
        .padding(start = 18.dp, end = 10.dp, top = if (short) 4.dp else 14.dp, bottom = if (short) 4.dp else 8.dp)) {
        val title = @Composable { modifier: Modifier ->
            Text(step.title, modifier.semantics {
                heading()
                liveRegion = LiveRegionMode.Polite
                if (short) contentDescription = (listOf(step.title) + step.tips.map { it.sentence } + listOfNotNull(step.note, count)).joinToString(" ")
            },
                color = ink, style = MaterialTheme.typography.titleMedium)
        }
        val buttons = @Composable {
            if (!last) TextAction("건너뛰기", onClick = skip)
            PressButton(advance, Modifier.heightIn(min = 48.dp), shape = RoundedCornerShape(16.dp)) {
                Text(if (last) "시작하기" else "다음", style = MaterialTheme.typography.titleSmall)
            }
        }
        if (short) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                title(Modifier.weight(1f))
                buttons()
            }
            return@Column
        }
        // 글자를 크게 써서 넘칠 때만 밀린다. 단추는 늘 보인다.
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(end = 8.dp)) {
            title(Modifier)
            for (tip in step.tips) {
                Gap(6)
                Text(buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(tip.press) }
                    append(tip.result)
                }, color = ink, style = MaterialTheme.typography.bodyMedium)
            }
            step.note?.let {
                Gap(6)
                Note(it)
            }
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, itemVerticalAlignment = Alignment.CenterVertically) {
            Text("${progress.count(step.tab)}/$total", Modifier.weight(1f).semantics { contentDescription = count }, color = muted, style = MaterialTheme.typography.labelMedium)
            buttons()
        }
    }
}

/** 안내를 시작하거나 다음 탭으로 옮긴다. 옮긴 화면에서 첫 단추가 보이게 한 번 밀어 준다. */
internal fun Navigation.guideTo(tab: GuideTab) {
    revealing = tab
    select(tab.page)
}

@Composable
internal fun Manual(c: Concept) {
    Title("무엇을 하고 싶으세요?", Modifier.padding(horizontal = 14.dp))
    Gap(8)
    Note("줄을 누르면 그 화면이 바로 열려요.", Modifier.padding(horizontal = 14.dp))
    Gap(16)
    Secondary("처음 안내 다시 보기", onClick = c::showGuide)
    for (group in Guide.manual(automatic = true)) {
        Gap(12)
        Panel {
            Section(group.title)
            Gap(6)
            for (item in group.items) LineItem(item.title, item.path, icon = item.place.icon) { c.open(item.place) }
        }
    }
}

private val ManualPlace.icon get() = when (this) {
    ManualPlace.EXPENSE -> "receipt"
    ManualPlace.PASTE -> "paste"
    ManualPlace.DETECTION -> "detect"
    ManualPlace.BANK -> "income"
    ManualPlace.ASSET -> Space.ASSET.picture
    ManualPlace.MONTH -> "calendar"
    ManualPlace.ASSISTANT -> "chat"
    ManualPlace.REMINDERS -> "bell"
    ManualPlace.CANCEL -> "guide"
    ManualPlace.RECORDS -> "check"
    ManualPlace.GOAL -> "goal"
    ManualPlace.DATA -> "storage"
}

private fun Concept.open(place: ManualPlace) = when (place) {
    ManualPlace.EXPENSE -> open(Page.EXPENSE)
    ManualPlace.PASTE -> open(Page.PASTE)
    ManualPlace.DETECTION -> open(Page.INSIGHTS)
    ManualPlace.BANK -> open(Page.BANK)
    ManualPlace.ASSET -> open(Page.SPACE_DETAIL, Space.ASSET.key)
    // 결제일 알림은 항목마다 켠다. 전체 스위치만 있는 화면에서는 어디서 켜는지 알 수 없다.
    ManualPlace.MONTH, ManualPlace.REMINDERS -> open(Page.MONEY)
    ManualPlace.ASSISTANT -> open(Page.ASSISTANT)
    ManualPlace.CANCEL -> open(Page.SERVICES)
    ManualPlace.RECORDS -> open(Page.SUBS, "records")
    ManualPlace.GOAL -> open(Page.GOAL_FORM)
    ManualPlace.DATA -> open(Page.DATA)
}
