package io.github.xkg4real.leap.concept

import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.xkg4real.leap.followup.WatchState

/** 원장을 고치지 않고 개인화에 쓰는 월별 사본만 관리한다. */
@Composable
internal fun LearningPanel(c: Concept, watch: WatchState) {
    val rules = watch.rules
    val history = rules.learning ?: return
    val rows = history.outcomes
    val cap = history.ceiling
    var expanded by remember { mutableStateOf(false) }
    var selected by remember(history) { mutableStateOf<SavingsOutcome?>(null) }
    var confirm by remember(history) { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }
    fun save(next: SavingsLearning?, message: String) {
        if (!c.showing || c.vm.saving || c.state.currentMonth != c.vm.state.currentMonth) return
        c.vm.saveWatch(rules, rules.copy(learning = next)) {
            selected = null
            // 다음 동작을 가리지 않게 월별 수정 결과는 기록 목록에 표시한다.
            if (next == null) c.feedback(message) else status = message
        }
    }
    Panel(bottom = 16) {
        Section("납입 결과로 제안 조정", if (expanded) "닫기" else "근거 보기") { expanded = !expanded }
        Gap(8)
        if (cap == null) {
            Note("확인한 달 ${rows.size}개 · ${3 - rows.size}개월분을 더 확인하면 다음 달 제안에 반영해요.", color = ink)
        } else {
            Note("확인한 ${rows.size}개월의 중앙값 ${bankWon(cap)}", color = ink)
            Note("월 한도와 중앙값 중 작은 금액에서 이달 추가 납입을 빼요. 여유가 부족하면 더 줄이거나 제안을 쉬어요.")
        }
        if (expanded) {
            Gap(10)
            Note("지난 1년 중 최근 6개월분만 써요. 첫 추가 납입 전 마지막 제안과 직접 기록한 월 누계가 모두 있을 때만 다음 달에 반영해요.")
            if (rows.isNotEmpty()) {
                Gap(6)
                Note("여기서 수정하거나 삭제해도 목표의 실제 납입 기록은 그대로예요. 다음 점검부터 다시 계산해요.")
            }
            status?.let {
                Gap(6)
                Note(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, ink)
            }
            for (row in rows.asReversed()) {
                val month = "${row.month.year}년 ${row.month.monthValue}월"
                LineItem(month, "제안 ${bankWon(row.offer)} · 납입 ${bankWon(row.paid)}", "수정", icon = "savings") {
                    status = null
                    selected = if (selected == row) null else row
                }
                if (selected == row) key(row) {
                    var value by remember { mutableStateOf(row.paid.toString()) }
                    WatchAmount("조정에 쓸 납입액", "learningPaid", value, 1L) { value = it }
                    val amount = value.toLongOrNull()
                    Gap(8)
                    Secondary("조정 금액 저장", enabled = !c.vm.saving && amount != null &&
                        amount != row.paid && amount in 1L..SavingsRule.MAX_AMOUNT) {
                        if (amount != null) save(history.revise(row, amount), "조정에 쓸 납입액을 바꿨어요.")
                    }
                    TextAction("이 달의 조정 기록 삭제", danger = true, flush = true) {
                        save(history.revise(row, null), "해당 월의 조정 기록을 지웠어요.")
                    }
                }
            }
            Gap(8)
            Note("조정 기록은 이 기기에만 암호화해 보관해요. 자동 점검을 끄거나 원장을 복원하면 삭제돼요.")
            TextAction("조정 끄고 기록 삭제", danger = true, flush = true) { confirm = true }
        }
    }
    Gap(12)
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        title = { Section("납입 결과에 따른 조정을 끌까요?") },
        text = { Note("조정 기록을 모두 지워요. 자동 점검은 원래 설정한 조건으로 계속해요.") },
        confirmButton = { TextAction("끄고 삭제", danger = true) { save(null, "조정을 끄고 기록을 지웠어요.") } },
        dismissButton = { TextAction("취소") { confirm = false } },
    )
}
