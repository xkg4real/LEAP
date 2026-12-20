package io.github.xkg4real.leap.assistant.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xkg4real.leap.assistant.*
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Each turn owns its draft and rewrite job, even if the same question is repeated.
private class Turn(val question: String, val reply: Reply)

private fun AssistantLink.label() = when (this) {
    is AssistantLink.Guide -> "해지 방법 보기"
    is AssistantLink.Review -> "기록 확인하기"
    AssistantLink.Services -> "서비스 선택하기"
    AssistantLink.Records -> "내 기록 보기"
    AssistantLink.Monthly -> "정기지출 보기"
    AssistantLink.Subscriptions -> "구독 보기"
    AssistantLink.Fixed -> "고정비 보기"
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
) {
    val colors = MaterialTheme.colorScheme
    val demo = samples != null
    val engine = remember(records, today, samples) { Assistant(records, today, samples) }
    var generation by remember { mutableIntStateOf(0) }
    // Changing the source or clearing the conversation also cancels work on old messages.
    key(engine, generation) {
        var input by remember { mutableStateOf("") }
        var pending by remember { mutableStateOf(false) }
        val history = remember { mutableStateListOf<Turn>() }
        val scope = rememberCoroutineScope()
        val focus = LocalFocusManager.current
        val scroll = rememberScrollState()
        fun send(raw: String) {
            val question = raw.trim()
            if (question.isEmpty() || pending || raw.length > IntentModel.MAX_LENGTH) return
            input = ""
            focus.clearFocus()
            pending = true
            scope.launch {
                try {
                    val answer = withContext(Dispatchers.Default) { engine.answer(question) }
                    if (history.size >= 20) history.removeAt(0)
                    history.add(Turn(question, answer))
                } finally {
                    pending = false
                }
            }
        }
        val last = history.lastOrNull()
        val charged = records.any { it.outcome == Outcome.CHARGED }
        LaunchedEffect(last, scroll.maxValue) {
            if (last != null) scroll.scrollTo(scroll.maxValue)
        }
        Column(modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, modifier = Modifier.semantics { contentDescription = "뒤로" }) {
                    Arrow(back = true)
                }
                Text("LEAP AI", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, color = colors.onSurface)
                if (history.isNotEmpty() || pending || input.isNotEmpty()) {
                    TextButton(onClick = { generation++ }, modifier = Modifier.semantics {
                        contentDescription = "대화 지우기"
                    }) { Text("지우기") }
                }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll)
                .padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (demo) "예시 내역 · 기기에서만 처리" else "내 해지 기록 · 기기에서만 처리",
                    style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant)
                if (history.isEmpty()) {
                    Welcome(demo, charged, ::send)
                }
                history.forEachIndexed { index, turn ->
                    key(turn) {
                        Text(turn.question, modifier = Modifier.align(Alignment.End)
                            .padding(start = 20.dp)
                            .background(colors.primary, RoundedCornerShape(21.dp, 21.dp, 5.dp, 21.dp))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                            style = MaterialTheme.typography.bodyLarge, color = colors.onPrimary)
                        Answer(turn.reply, index == history.lastIndex, onOpen)
                    }
                }
                if (pending) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (last != null && last.reply.draft == null && input.isEmpty()) {
                    val suggestions = when {
                        last.reply.link == AssistantLink.Monthly -> listOf("다음 결제는 언제야?", "고정비가 왜 늘었어?", "구독료는 얼마야?")
                        demo -> listOf("이번 달 정기지출 얼마야?", "오늘 확인할 구독은?", "구독료는 얼마야?")
                        else -> listOf("오늘 확인할 구독은?", if (charged) "재결제 문의 문구 써줘" else "해지 방법 알려줘", "내 해지 기록 보여줘")
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.filterNot { it == last.question }.take(2).forEach { prompt ->
                            TextButton(onClick = { send(prompt) }, colors = ButtonDefaults.textButtonColors(
                                containerColor = colors.primaryContainer.copy(alpha = .55f),
                                contentColor = colors.onPrimaryContainer,
                            )) { Text(prompt) }
                        }
                    }
                }
            }
            val tooLong = input.length > IntentModel.MAX_LENGTH
            if (tooLong) Text("질문은 ${IntentModel.MAX_LENGTH}자까지 입력할 수 있어요.",
                modifier = Modifier.padding(horizontal = 20.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall, color = colors.error)
            Composer(input, { input = it }, !pending && !tooLong) { send(input) }
        }
    }
}

@Composable
private fun Welcome(demo: Boolean, charged: Boolean, send: (String) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val prompts = buildList {
        if (charged) add("재결제 문의 문구 써줘")
        if (demo) {
            add("이번 달 정기지출 얼마야?")
            add("다음 결제는 언제야?")
            add("고정비가 왜 늘었어?")
        }
        add("오늘 확인할 구독은?")
        add("넷플릭스 해지 방법 알려줘")
        if (!demo && !charged) add("해지했는데 또 결제됐어")
    }
    Text(if (demo) "이번 달 지출,\n뭐가 궁금하세요?" else "구독 해지 후,\n무엇을 확인할까요?",
        fontWeight = FontWeight.Bold, color = colors.onSurface,
        style = MaterialTheme.typography.headlineMedium, lineHeight = 36.sp)
    Text(if (demo) "구독료와 고정비, 결제 일정을 예시 내역에서 찾아드려요."
        else "직접 남긴 기록에서 확인할 날짜를 찾고, 결제처별 해지 방법을 안내해요.",
        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(colors.surface.copy(alpha = .86f))) {
        prompts.forEachIndexed { index, prompt ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 17.dp), color = colors.outlineVariant)
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { send(prompt) }
                .heightIn(min = 58.dp).padding(horizontal = 17.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(prompt, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                Arrow()
            }
        }
    }
    Text("화면을 나가면 대화가 사라져요.\n계좌번호나 카드번호는 입력하지 마세요.",
        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
}

@Composable
private fun Answer(reply: Reply, latest: Boolean, onOpen: (AssistantLink) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(end = 12.dp)
        .background(colors.surface.copy(alpha = .9f), RoundedCornerShape(6.dp, 22.dp, 22.dp, 22.dp))
        .padding(18.dp).semantics { if (latest) liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(reply.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold,
            color = colors.onSurface)
        Text(reply.detail, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodyLarge,
            lineHeight = 24.sp)
        reply.draft?.let { Draft(it) }
        reply.link?.let { link ->
            Row(Modifier.clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button) { onOpen(link) }
                .heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(link.label(), color = colors.primary, fontWeight = FontWeight.Bold)
                Arrow()
            }
        }
    }
}

@Composable
private fun Draft(original: String) {
    var draft by remember(original) { mutableStateOf(original) }
    var busy by remember { mutableStateOf(false) }
    var unavailable by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    Text(draft, Modifier.background(colors.background, RoundedCornerShape(14.dp)).padding(14.dp),
        style = MaterialTheme.typography.bodyMedium, color = colors.onSurface)
    Text(when {
        busy -> "기기에서 문장을 다듬고 있어요."
        unavailable -> "기기 모델을 사용할 수 없거나 결과를 확인하지 못해 기본 초안을 유지했어요."
        draft != original -> "기기 AI가 다듬은 문장이에요. 보내기 전에 확인하세요."
        else -> "지원 기기에서는 Gemini Nano로 요청 문장만 다듬을 수 있어요."
    }, color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    FlowRow {
        TextButton(enabled = !busy, onClick = {
            if (draft != original) {
                draft = original
            } else {
                busy = true
                unavailable = false
                scope.launch {
                    try {
                        val result = rephraseOnDevice(original)
                        unavailable = result == null
                        draft = result ?: original
                    } finally { busy = false }
                }
            }
        }) { Text(if (draft == original) "문장 다듬기" else "원문 보기") }
        TextButton(enabled = !busy, onClick = {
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
private fun Composer(value: String, change: (String) -> Unit, enabled: Boolean, submit: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ready = enabled && value.isNotBlank()
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)
        .background(colors.surface, RoundedCornerShape(26.dp)).padding(start = 18.dp, end = 5.dp, top = 5.dp, bottom = 5.dp),
        verticalAlignment = Alignment.CenterVertically) {
        BasicTextField(value, change, modifier = Modifier.weight(1f).testTag("assistant-input")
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
