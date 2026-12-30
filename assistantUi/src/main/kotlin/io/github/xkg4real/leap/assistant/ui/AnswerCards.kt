package io.github.xkg4real.leap.assistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.agent.Checked
import io.github.xkg4real.leap.assistant.*
import io.github.xkg4real.leap.followup.InquiryDraft
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 보낼 문장을 그대로 보여 주고 한 번씩 허락받는다. 계속 허용하는 선택은 두지 않는다. 처음에는 받는 곳과 조건에 먼저 동의를 받는다. */
@Composable
internal fun RouteOffer(question: String, router: QuestionRouter, problem: RouteResult?, modifier: Modifier = Modifier, record: Boolean = false,
    /** 링크를 눌러 폈을 때만 있다. 보내지 않고 앞의 답으로 돌아간다. */
    onClose: (() -> Unit)? = null, onSend: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    var first by remember { mutableStateOf(router.needsConsent) }
    var details by remember { mutableStateOf(first) }
    // 동의하기 전에는 정상 앱 확인도 시작하지 않는다.
    LaunchedEffect(Unit) { if (!first) router.prepare() }
    Attached(modifier) {
        Text(if (record) "외부 AI에게 맡겨 볼까요?" else "외부 AI에게 뜻을 물어볼까요?", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold, color = colors.onSurface)
        Text((if (router.ownKey) "아래 문장만 본인 API 키로 ${router.provider}에 바로 보내요. API 요금이 들 수 있어요."
            else "아래 문장만 LEAP 서버를 거쳐 ${router.provider}에 보내요.") + if (record) " 금액과 날짜, 직접 지은 이름은 번호로 바꿨어요. 새로 말한 이름은 가려지지 않으니 보내기 전에 확인해 주세요."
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
        if (problem != RouteResult.Limit) PressButton({
            if (first) {
                router.agree()
                first = false
                details = false
            }
            onSend()
        }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
            Text(if (first) "동의하고 보내기" else "이 문장 보내기")
        }
        if (router.terms.isNotEmpty() && !first) PressText({ details = !details }, Modifier.heightIn(min = 48.dp)) {
            Text(if (details) "자세한 내용 접기" else "받는 곳과 보관 기간 보기")
        }
        if (onClose != null) PressText(onClose, Modifier.heightIn(min = 48.dp)) { Text("보내지 않고 닫기") }
    }
}

@Composable
internal fun PlanCard(
    plan: MonthlyPlan, limits: String, goalLabel: String, onGoal: () -> Unit, onSavePlan: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }
    Attached {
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
            PressButton(onGoal, Modifier.heightIn(min = 48.dp), padding = actionPadding) { Text(goalLabel) }
            PressButton({ expanded = !expanded }, Modifier.heightIn(min = 48.dp), look = Look.SOFT, padding = actionPadding) {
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
            PressText(onSavePlan, Modifier.heightIn(min = 48.dp)) { Text("공간에 계산 저장") }
        }
    }
}

@Composable
internal fun Draft(inquiry: InquiryDraft) {
    var polished by remember(inquiry) { mutableStateOf(false) }
    val draft = if (polished) inquiry.polished else inquiry.original
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Attached {
        Text(draft, style = MaterialTheme.typography.bodyLarge, color = colors.onSurface)
        Text(if (polished) "서비스 이름과 날짜는 그대로 두고 요청 문장만 다듬었어요."
            else "요청 문장을 조금 더 정중하게 바꿀 수 있어요.",
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        FlowRow {
            PressText({ polished = !polished }) {
                Text(if (polished) "원문 보기" else "문장 다듬기")
            }
            PressText({
                val clip = ClipData.newPlainText("문의 초안", draft)
                clip.description.extras = PersistableBundle().apply {
                    putBoolean("android.content.extra.IS_SENSITIVE", true)
                }
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
                Toast.makeText(context, "초안을 복사했어요", Toast.LENGTH_SHORT).show()
            }) { Text("초안 복사") }
        }
    }
}

/** 비서가 답을 쓰며 확인한 기록. 앱의 값이라 답이 맞는지 견줘 볼 수 있다. 접혀 있다가 누르면 펴진다. */
@Composable
internal fun CheckedRecords(checked: List<Checked>, open: Boolean, toggle: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val view = remember { BringIntoViewRequester() }
    val scope = rememberCoroutineScope()
    Column(Modifier.widthIn(max = bubbleWidth).then(if (open) Modifier.fillMaxWidth() else Modifier).bringIntoViewRequester(view).clip(cardShape).background(colors.surface)
        .border(1.dp, colors.outlineVariant, cardShape)) {
        Row(Modifier.clickable(null, PressRipple(), role = Role.Button) {
            toggle()
            // 밀리는 움직임이 끝나야 놓인 자리를 안다. 그다음에 펼친 만큼 보이게 올린다.
            scope.launch {
                delay(ANSWER.toLong())
                view.bringIntoView()
            }
        }
            .semantics { stateDescription = if (open) "펼쳐짐" else "접힘" }.then(if (open) Modifier.fillMaxWidth() else Modifier)
            .heightIn(min = 48.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("확인한 기록 ${checked.size}가지", Modifier.weight(1f, fill = open), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium, color = colors.primary)
            Fold(open)
        }
        if (open) Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            checked.forEach { (title, lines) ->
                Column(Modifier.semantics(mergeDescendants = true) {}, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium.copy(lineBreak = words), color = colors.onSurfaceVariant) }
                }
            }
        }
    }
}
