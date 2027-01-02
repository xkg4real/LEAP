package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.xkg4real.leap.device.DeviceAi
import io.github.xkg4real.leap.device.DeviceExplanation
import io.github.xkg4real.leap.rules.MoneyRules
import io.github.xkg4real.leap.rules.RuleRow
import kotlinx.coroutines.launch

@Composable
internal fun RulesScreen(c: Concept) {
    val controller = c.vm.automation ?: return
    val state = c.state
    if (state.demo) return
    val report = controller.report
    val live = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    Gap(12)
    if (report == null || report.error.isNotEmpty()) {
        Panel {
            Note(controller.message.ifEmpty { "규칙을 읽고 있어요." }, live)
            if (controller.message.isNotEmpty()) TextAction("다시 읽기") { controller.retry() }
        }
        return
    }
    val raw = report.raw
    val ready = !controller.busy && !c.vm.loading && !c.vm.saving && !c.vm.loadFailed && c.showing
    var input by c.route.draft.ruleInput
    val editor = remember { BringIntoViewRequester() }
    val editorScope = rememberCoroutineScope()
    var examples by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var deleting by remember(report) { mutableStateOf<RuleRow?>(null) }
    fun updateInput(next: String) {
        status = ""
        input = RuleInput(next, input.text)
    }
    val reviewed = input
    val preview = remember(reviewed, raw) { MoneyRules.preview(raw, reviewed.text.trim()) }
    Panel {
        Section("조건을 정해 주세요")
        Gap(8)
        Note("앱을 열거나 기록이 바뀔 때 기기에서 점검해요. 결과는 이 화면에만 남고 돈은 이동하지 않아요.")
        Gap(12)
        // 예시를 고를 때 큰 글자에서도 제목이 입력 문장 위를 지나가지 않게 한다.
        val label = "알림 조건"
        Note(label, Modifier.clearAndSetSemantics {}, ink)
        Gap(4)
        OutlinedTextField(reviewed.text, { if (it != input.text) updateInput(it) },
            Modifier.fillMaxWidth().bringIntoViewRequester(editor).testTag("rule-input")
                .semantics { contentDescription = label },
            enabled = ready, isError = reviewed.tooLong,
            placeholder = { Text(MoneyRules.examples.first()) }, maxLines = 4)
        if (reviewed.tooLong) {
            Gap(8)
            Note("긴 문장은 반영되지 않았어요. 160자 이내로 다시 적어 주세요.", live, MaterialTheme.colorScheme.error)
        } else if (reviewed.text.isNotBlank()) {
            Gap(8)
            Note(preview.message, live, if (preview.canAdd) ink else MaterialTheme.colorScheme.error)
        }
        if (status.isNotBlank()) Note(status, live, ink)
        TextAction(if (examples) "예시 접기" else "예시 5개 보기", flush = true) { examples = !examples }
        if (examples) for (sample in MoneyRules.examples) {
            LineItem(sample, icon = "task") { updateInput(sample); examples = false }
        }
        Gap(8)
        Primary("조건 확인하고 추가", ready && !reviewed.tooLong && preview.canAdd) {
            if (input !== reviewed) return@Primary
            controller.edit(raw, { MoneyRules.approve(it, reviewed.text.trim()) }) {
                if (input === reviewed) {
                    input = RuleInput()
                    status = "추가했어요. 아래에서 조건별 결과를 확인하세요."
                } else {
                    status = "앞서 확인한 규칙을 추가했어요. 지금 입력한 조건은 그대로 남겨 뒀어요."
                }
            }
        }
    }
    if (report.rules.isNotEmpty()) {
        Gap(12)
        Panel {
            Section("점검 중인 규칙 ${report.rules.size}개")
            for ((i, row) in report.rules.withIndex()) {
                if (i > 0) Rule()
                Gap(12)
                Text(row.title, style = MaterialTheme.typography.titleMedium, color = ink)
                Note(row.detail)
                TextAction("삭제", danger = true, accessibilityLabel = "${row.title} 규칙 삭제") { deleting = row }
            }
        }
        Gap(12)
        Panel {
            Section("실행 기록")
            Gap(8)
            if (report.history.isEmpty()) Note("아직 조건에 맞는 기록이 없어요.")
            else {
                Note("규칙마다 최근 6회까지 이 기기에 보관해요.")
                report.history.forEach { Gap(8); Note(it, color = ink) }
            }
        }
    }
    if (report.suggestions.isNotEmpty()) {
        Gap(12)
        Panel {
            Section("내 기록을 바탕으로 추천해요")
            Note("눌러서 내용을 확인한 뒤 직접 추가해 주세요.")
            for (item in report.suggestions) {
                LineItem(item.text, item.reason) {
                    updateInput(item.text)
                    editorScope.launch { editor.bringIntoView() }
                    examples = false
                }
            }
        }
    }
    Gap(12)
    Panel {
        Section("다음 급여일까지")
        Gap(8)
        val review = remember(state) { runCatching { PaydayPlanner.review(state, state.today) }.getOrNull() }
        Note(review?.summary ?: "기기 날짜와 입출금 일정을 확인해 주세요.", color = ink)
        TextAction("입출금 일정 보기", flush = true) { c.open(Page.BANK) }
    }
    if (DeviceAi.enabled) {
        Gap(12)
        RuleExplanationPanel(DeviceAi::explainRule)
    }
    deleting?.let { row ->
        AlertDialog(onDismissRequest = { deleting = null }, title = { Text("규칙을 삭제할까요?") },
            text = { Text("‘${row.title}’ 조건과 실행 기록도 함께 지워져요. 금전 기록은 그대로 남아요.") },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("취소") } },
            confirmButton = { TextButton(enabled = ready, onClick = {
                deleting = null
                controller.edit(raw, { MoneyRules.remove(it, row.id) }) { status = "규칙과 실행 기록을 삭제했어요." }
            }) { Text("삭제", color = MaterialTheme.colorScheme.error) } })
    }
}

@Composable
internal fun RuleExplanationPanel(explain: suspend () -> DeviceExplanation) {
    Panel {
        Section("기기 내 AI 시험")
        Note("‘잔액이 30만 원 미만’ 예시만 사용해요. 내 기록과 입력한 문장은 보내지 않아요.")
        val scope = rememberCoroutineScope()
        var running by remember { mutableStateOf(false) }
        var result by remember { mutableStateOf("") }
        if (result.isNotEmpty()) Note(result, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, ink)
        Gap(8)
        Primary(if (running) "기기 확인 중" else "예시 설명 확인", !running) {
            if (running) return@Primary
            result = ""
            running = true
            scope.launch {
                try {
                    val answer = explain()
                    result = (if (answer.generated) "기기 내 AI가 고른 설명\n" else "기본 설명\n") + answer.message
                } finally { running = false }
            }
        }
    }
}
