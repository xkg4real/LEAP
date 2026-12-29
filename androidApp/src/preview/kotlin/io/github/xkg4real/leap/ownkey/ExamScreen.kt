package io.github.xkg4real.leap.ownkey

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.ExamMark
import io.github.xkg4real.leap.assistant.ExamResult
import io.github.xkg4real.leap.concept.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

private const val BATCH = 20
private enum class Part { RECORDS, QUESTIONS }

/** 앱에 든 가상 문장으로 두 모델을 채점한다. 내 기록은 쓰지 않는다. */
@Composable
internal fun ExamPage(exam: Exam, connection: OwnKeyConnection) {
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    /** The panel that started the running job, or the last one, so its progress and error show up there. */
    var part by remember { mutableStateOf(Part.RECORDS) }
    val busy = job != null
    fun run(from: Part, work: suspend () -> Unit) {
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
    Gap(8)
    Note("앱에 든 가상 문장만 보내고 정답과 비교해요. 내 기록은 쓰지 않아요. 결과는 앱을 끄면 사라져요.", Modifier.padding(horizontal = 14.dp))
    Gap(16)
    val model = connection.model
    if (model == null) Panel(bottom = 20) {
        Section("연결된 AI가 없어요")
        Gap(8)
        Note("앞 화면에서 API 키를 연결한 뒤에 채점할 수 있어요.")
    } else {
        GradeRecords(exam, model, busy, busy && part == Part.RECORDS, problem.takeIf { part == Part.RECORDS },
            onStart = { run(Part.RECORDS) { exam.gradeRecords(BATCH) } }, onStop = { job?.cancel() })
        Gap(12)
        GradeQuestions(exam, model, busy, busy && part == Part.QUESTIONS, problem.takeIf { part == Part.QUESTIONS },
            onStart = { run(Part.QUESTIONS) { exam.grade(BATCH) } }, onStop = { job?.cancel() })
        Gap(12)
        Note("앱을 켠 뒤 ${connection.requests}번 보냈고 요금은 약 ${dollars(connection.cost)}예요. 공개된 정가로 계산했으니 실제 요금은 회사 사이트에서 확인해 주세요.", Modifier.padding(horizontal = 14.dp))
    }
    Gap(24)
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
private fun GradeQuestions(exam: Exam, model: VendorModel, busy: Boolean, running: Boolean, problem: String?, onStart: () -> Unit, onStop: () -> Unit) {
    val done = exam.scores[model].orEmpty()
    Grade("질문 해석 채점하기", "앱에 든 가상 질문을 ${BATCH}개씩 보내 정답과 비교해요. 한 번에 $0.01보다 적게 들어요.", "문제",
        done.size, exam.remaining(model), busy, running, problem, onStart, onStop, scores = {
            for ((scored, graded) in exam.scores.entries.sortedBy { it.key != model }) if (graded.isNotEmpty()) {
                val count = graded.groupingBy { it.verdict }.eachCount()
                LineItem(scored.name,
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
private fun GradeRecords(exam: Exam, model: VendorModel, busy: Boolean, running: Boolean, problem: String?, onStart: () -> Unit, onStop: () -> Unit) {
    val done = exam.records[model].orEmpty()
    Grade("말로 기록하기 채점하기", "가상 문장의 금액과 날짜를 가려 ${BATCH}개씩 보내고, 완성된 카드를 정답과 비교해요. 한 번에 $0.02보다 적게 들어요.", "문장",
        done.size, exam.remainingRecords(model), busy, running, problem, onStart, onStop, scores = {
            for ((scored, graded) in exam.records.entries.sortedBy { it.key != model }) if (graded.isNotEmpty()) {
                val sent = graded.filter { it.ai != null }
                LineItem(scored.name, graded.map { it.ai }.summary(), value = "${graded.size}문장")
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
