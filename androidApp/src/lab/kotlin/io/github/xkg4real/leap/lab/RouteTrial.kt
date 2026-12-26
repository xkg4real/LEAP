package io.github.xkg4real.leap.lab

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.ExamMark
import io.github.xkg4real.leap.assistant.ExamResult
import io.github.xkg4real.leap.assistant.routedQuestion
import io.github.xkg4real.leap.concept.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

private const val BATCH = 20
private const val CONNECT = 0
private const val RECORDS = 1
private const val QUESTIONS = 2

/** Keep a key field out of screenshots and screen sharing while it is on screen. */
@Composable
internal fun SecureWindow() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val restore = window != null && window.attributes.flags and flag == 0
        if (restore) window.addFlags(flag)
        onDispose { if (restore) window.clearFlags(flag) }
    }
}

private fun seconds(millis: Long) = String.format(Locale.KOREA, "%.1f초", millis / 1000.0)
private fun dollars(cost: Double) = String.format(Locale.US, "$%.4f", cost)

/** The 1.0 path with the tester's own key: connect, talk with the examples, or grade built-in questions. */
@Composable
internal fun RouteTrial(ai: LabAi, models: List<VendorModel>, onAsk: () -> Unit, onOld: () -> Unit) {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    /** The panel that started the running job, or the last one, so its progress and error show up there. */
    var part by remember { mutableIntStateOf(0) }
    val busy = job != null
    fun run(from: Int, work: suspend () -> Unit) {
        if (job != null) return
        part = from
        problem = null
        job = scope.launch {
            try {
                work()
            } catch (e: VendorException) {
                problem = e.message
            } finally {
                job = null
            }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        val connected = ai.model
        if (connected == null) Connect(ai, models, busy, problem) { run(CONNECT, it) } else {
            Connected(ai, connected, busy, onAsk)
            GradeRecords(ai, connected, busy, busy && part == RECORDS, problem.takeIf { part == RECORDS },
                onStart = { run(RECORDS) { ai.gradeRecords(BATCH) } }, onStop = { job?.cancel() })
            GradeQuestions(ai, connected, busy, busy && part == QUESTIONS, problem.takeIf { part == QUESTIONS },
                onStart = { run(QUESTIONS) { ai.grade(BATCH) } }, onStop = { job?.cancel() })
        }
        if (ai.requests > 0) Panel(top = 16, bottom = 8) {
            Section("요청 ${ai.requests}번 · 약 ${dollars(ai.cost)}")
            Gap(6)
            Note("공개된 정가로 계산했어요. 실제 요금은 회사 콘솔에서 확인하세요.")
            if (connected != null) TextAction("키 지우기", danger = true) { job?.cancel(); ai.forget() }
        }
        TextAction("이전 시험 방식 열기") { job?.cancel(); onOld() }
        Gap(12)
    }
}

@Composable
private fun Connect(ai: LabAi, models: List<VendorModel>, busy: Boolean, problem: String?, run: (suspend () -> Unit) -> Unit) {
    SecureWindow()
    var picked by remember { mutableIntStateOf(0) }
    var mistake by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    fun connect() {
        val key = cleanKey(ai.draft)
        if (key.isEmpty() || busy) return
        focus.clearFocus()
        mistake = keyProblem(models[picked], key)
        if (mistake == null) run { ai.connect(models[picked], key) }
    }
    Panel(top = 20, bottom = 20) {
        Section("실제 AI로 시험하기")
        Gap(8)
        Note("AI가 말을 읽고, 금액과 날짜는 휴대폰이 맡아요. 예시 내역에서만 쓰고 PC는 필요 없어요.")
        Gap(12)
        Column(Modifier.selectableGroup()) {
            models.forEachIndexed { index, model ->
                Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).selectable(selected = index == picked, enabled = !busy, role = Role.RadioButton) {
                    picked = index
                    mistake = null
                }, verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = index == picked, enabled = !busy, onClick = null)
                    Gap(12)
                    Column {
                        Text(model.name, color = ink, style = MaterialTheme.typography.titleMedium)
                        Note(model.company)
                    }
                }
            }
        }
        Gap(8)
        OutlinedTextField(
            value = ai.draft, onValueChange = { ai.draft = it.take(4_096); mistake = null },
            modifier = Modifier.fillMaxWidth().testTag("vendor-key"),
            label = { Text("${models[picked].company} API 키") },
            enabled = !busy, singleLine = true, shape = RoundedCornerShape(16.dp), isError = mistake != null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { connect() }),
            visualTransformation = PasswordVisualTransformation(),
        )
        (mistake ?: problem)?.let {
            Gap(8)
            Note(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, danger)
        }
        Gap(12)
        Primary(if (busy) "확인하는 중…" else "연결하기", enabled = !busy && ai.draft.isNotBlank()) { connect() }
        Gap(12)
        Note("연결할 때 예시 문장 하나를 보내 키를 확인해요. 요금은 $0.001보다 적어요. 키는 저장하지 않고, 앱을 끄거나 10분 넘게 떠나 있으면 지워요. 사용 한도를 작게 정한 시험용 키를 쓰세요.")
    }
}

@Composable
private fun Connected(ai: LabAi, model: VendorModel, busy: Boolean, onAsk: () -> Unit) {
    Panel(top = 20, bottom = 20) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Symbol("check", 20, mint)
            Gap(8)
            Section("${model.name} 연결됨", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Gap(8)
        ai.check?.let { check ->
            val readAs = check.value?.let(::routedQuestion)
            Note("“$CHECK_QUESTION” → " + (readAs?.let { "“$it”" } ?: "해석하지 못함") + " · ${seconds(check.millis)}")
            Gap(12)
        }
        Primary("예시 내역으로 대화하기", enabled = !busy) { onAsk() }
        Gap(12)
        Note("LEAP이 먼저 답해요. 뜻을 모르거나 잘못 읽은 말은 ‘외부 AI로 읽기’로 맡길 수 있고, 보여 드린 문장만 ${model.company}에 가요.")
        Gap(8)
        Note("금액과 날짜는 번호로 가리지만 항목 이름은 그대로 보내요. 시험할 때는 지어낸 이름을 써 주세요.")
    }
}

/** One set of built-in tests: start, stop, progress and what [content] shows of the results. */
@Composable
private fun Grade(
    title: String, note: String, unit: String, done: Int, left: Int, busy: Boolean, running: Boolean, problem: String?,
    onStart: () -> Unit, onStop: () -> Unit, scores: @Composable () -> Unit, content: @Composable () -> Unit,
) {
    var target by remember { mutableIntStateOf(0) }
    Panel(top = 20, bottom = 20) {
        Section(title)
        Gap(8)
        Note(note)
        scores()
        Gap(12)
        if (running) {
            LinearProgressIndicator(progress = { 1f - (target - done).coerceIn(0, BATCH) / BATCH.toFloat() },
                modifier = Modifier.fillMaxWidth())
            Gap(12)
            Secondary("채점 멈추기") { onStop() }
        } else if (left > 0) Secondary(if (done == 0) "$BATCH$unit 채점하기" else "다음 ${minOf(BATCH, left)}$unit 채점하기", enabled = !busy) {
            target = done + minOf(BATCH, left)
            onStart()
        }
        problem?.let {
            Gap(8)
            Note(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, danger)
        }
        content()
    }
}

@Composable
private fun Item(text: String, vararg notes: Pair<String, Boolean>) {
    Gap(14)
    Rule()
    Gap(14)
    Text("“$text”", color = ink, style = MaterialTheme.typography.bodyLarge)
    Gap(4)
    for ((note, wrong) in notes) Note(note, color = if (wrong) danger else muted)
}

@Composable
private fun GradeQuestions(ai: LabAi, model: VendorModel, busy: Boolean, running: Boolean, problem: String?, onStart: () -> Unit, onStop: () -> Unit) {
    val done = ai.scores[model.id].orEmpty()
    Grade("질문 해석 채점하기", "앱에 든 가상 질문을 ${BATCH}개씩 보내 정답과 비교해요. 한 번에 $0.01보다 적게 들어요.", "문제",
        done.size, ai.remaining(model), busy, running, problem, onStart, onStop, scores = {
            for ((id, graded) in ai.scores.entries.sortedBy { it.key != model.id }) if (graded.isNotEmpty()) {
                val count = graded.groupingBy { it.verdict }.eachCount()
                LineItem(if (id == model.id) model.name else ai.nameOf(id),
                    "맞음 ${count[Verdict.RIGHT] ?: 0} · 답하지 않음 ${count[Verdict.SILENT] ?: 0} · 틀림 ${count[Verdict.WRONG] ?: 0}",
                    value = "${graded.size}문제")
                Note("평균 ${seconds(graded.sumOf { it.millis } / graded.size)}")
            }
        }) {
        for (item in done.filter { it.verdict != Verdict.RIGHT }.asReversed()) Item(item.question.text,
            "정답 · ${item.expected ?: "답하지 않는 질문"}" to false, "AI · ${item.actual ?: "답하지 않음"}" to (item.verdict == Verdict.WRONG))
    }
}

private val ExamMark.label get() = when (this) {
    ExamMark.RIGHT -> "맞음"
    ExamMark.ASKED -> "되물음"
    ExamMark.MISSED -> "안 적음"
    ExamMark.WRONG -> "틀림"
}

private fun List<ExamResult?>.summary() = "맞음 ${count { it?.mark == ExamMark.RIGHT }} · 되묻거나 안 적음 ${count { it == null || it.mark == ExamMark.ASKED || it.mark == ExamMark.MISSED }}" +
    " · 틀림 ${count { it?.mark == ExamMark.WRONG }}"

@Composable
private fun GradeRecords(ai: LabAi, model: VendorModel, busy: Boolean, running: Boolean, problem: String?, onStart: () -> Unit, onStop: () -> Unit) {
    val done = ai.records[model.id].orEmpty()
    Grade("말로 기록하기 채점하기", "가상 문장의 금액과 날짜를 가려 ${BATCH}개씩 보내고, 완성된 카드를 정답과 비교해요. 한 번에 $0.02보다 적게 들어요.", "문장",
        done.size, ai.remainingRecords(model), busy, running, problem, onStart, onStop, scores = {
            for ((id, graded) in ai.records.entries.sortedBy { it.key != model.id }) if (graded.isNotEmpty()) {
                val sent = graded.filter { it.ai != null }
                LineItem(if (id == model.id) model.name else ai.nameOf(id), graded.map { it.ai }.summary(), value = "${graded.size}문장")
                Note("틀린 금액으로 만든 카드 ${sent.count { it.ai!!.wrongAmount }}장 · 기록이 아닌 말에 만든 카드 ${sent.count { it.sentence.want.isEmpty() && it.ai!!.mark == ExamMark.WRONG }}장")
                if (sent.isNotEmpty()) Note("평균 ${seconds(sent.sumOf { it.millis } / sent.size)} · 문장당 약 ${String.format(Locale.US, "$%.5f", sent.sumOf { it.cost } / sent.size)}")
            }
            if (done.isNotEmpty()) {
                Gap(8)
                Note("같은 문장을 AI 없이 휴대폰만으로 읽으면 ${done.map { it.phone }.summary()}")
            }
        }) {
        for (item in done.filter { it.ai?.mark != ExamMark.RIGHT }.asReversed()) Item(item.sentence.text,
            "보낸 문장 · ${item.masked ?: "가리지 못한 내용이 있어 보내지 않음"}" to false,
            *listOfNotNull(item.ai?.let { "AI · ${it.mark.label} · ${it.shown}" to (it.mark == ExamMark.WRONG) }).toTypedArray(),
            "휴대폰 · ${item.phone.mark.label} · ${item.phone.shown}" to (item.phone.mark == ExamMark.WRONG))
    }
}
