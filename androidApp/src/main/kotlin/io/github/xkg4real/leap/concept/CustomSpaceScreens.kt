package io.github.xkg4real.leap.concept

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.PrivateInput
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.abs

@Composable
internal fun CustomSpaces(c: Concept) {
    val state = c.state
    Panel {
        Section("맞춤 공간")
        if (state.spaces.isEmpty()) {
            Gap(8)
            Note("일정과 목표, 자금 계획을 한곳에 모아 보세요. 목표 없이 시작해도 돼요.")
        }
        for (space in state.spaces) {
            LineItem(space.title, "목표 ${space.goalIds.size}개 · 일정 ${space.planIds.size}건 · 계획 ${space.snapshots.size}개",
                icon = "folder") { c.open(Page.CUSTOM_SPACE, space.id) }
        }
        TextAction("새로운 공간 만들기") { c.open(Page.SPACE_FORM) }
    }
    // Goals created before independent spaces existed keep their previous shortcut.
    val linked = state.spaces.flatMapTo(mutableSetOf()) { it.goalIds }
    val other = state.goals.filterNot { it.id in linked }
    if (other.isNotEmpty()) {
        Gap(12)
        Panel(bottom = 18) {
            Section("공간에 담지 않은 목표")
            for (goal in other) {
                LineItem(goal.title, goal.kind.label, icon = "goal") { c.open(Page.GOALS, goal.id) }
                GoalBar(goal, state.goalProgress(goal))
                Gap(8)
            }
        }
    }
}

@Composable
private fun spaceNameField(c: Concept, name: String, exclude: String?, change: (String) -> Unit): Boolean {
    val warning = when {
        PrivateInput.mayContainSecret(name) -> "번호나 이메일을 빼고 입력하세요."
        c.state.spaces.any { it.id != exclude && it.title == name.trim() } -> "이미 사용 중인 공간 이름이에요."
        else -> null
    }
    OutlinedTextField(name, { if (it.length <= 24 && it.none { ch -> ch.isISOControl() }) change(it) },
        modifier = Modifier.fillMaxWidth().testTag("spaceTitle"), label = { Text("공간 이름") },
        placeholder = { Text("가족 여행") }, shape = RoundedCornerShape(16.dp),
        singleLine = true, enabled = !c.vm.saving, isError = warning != null)
    Gap(6)
    if (warning != null) Note(warning, color = danger) else Note("24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요.")
    return name.isNotBlank() && warning == null
}

@Composable
private fun Unavailable(c: Concept) {
    Gap(16)
    Note("연결한 항목이 사라졌어요. 이전 화면에서 다시 선택해 주세요.")
    Gap(12)
    Secondary("돌아가기", onClick = c::back)
}

@Composable
internal fun SpaceForm(c: Concept) {
    val s = c.state
    val old = s.spaces.find { it.id == c.route.id }
    if (old == null && c.route.id.isNotEmpty()) return Unavailable(c)
    var title by remember(old) { mutableStateOf(old?.title.orEmpty()) }
    var goals by remember(old) { mutableStateOf(old?.goalIds.orEmpty()) }
    var plans by remember(old) { mutableStateOf(old?.planIds.orEmpty()) }
    val focus = LocalFocusManager.current
    Gap(12)
    Title(if (old == null) "새로운 공간 만들기" else "공간 편집")
    Gap(12)
    val valid = spaceNameField(c, title, old?.id) { title = it }
    Gap(20)
    Section("연결할 항목")
    Gap(6)
    Note("같은 항목을 여러 공간에 표시할 수 있어요. 연결을 바꿔도 원래 금액과 기록은 유지돼요.")
    if (s.goals.isNotEmpty()) {
        Gap(14)
        Panel {
            Section("목표")
            for (goal in s.goals) {
                ToggleRow(goal.title, goal.kind.label, goal.id in goals) {
                    goals = if (it) goals + goal.id else goals - goal.id
                }
            }
        }
    }
    if (s.bankPlans.isNotEmpty()) {
        Gap(12)
        Panel {
            Section("입출금 일정")
            for (plan in s.bankPlans) {
                ToggleRow(plan.label, "${plan.kind.title} · 매월 ${plan.day}일 · ${bankWon(plan.amount)}", plan.id in plans) {
                    plans = if (it) plans + plan.id else plans - plan.id
                }
            }
        }
    }
    if (s.goals.isEmpty() && s.bankPlans.isEmpty()) Note("목표와 입출금 일정을 등록하면 여기서 연결할 수 있어요.")
    if (s.demo) Note("예시 내역에만 반영돼요.", color = blue)
    Gap(18)
    FixedAction {
        Primary(if (old == null) "공간 만들기" else "공간 수정 저장", enabled = valid && !c.vm.saving) {
            focus.clearFocus()
            val value = CustomSpace(old?.id ?: UUID.randomUUID().toString(), title.trim(), goals, plans,
                old?.snapshots.orEmpty())
            c.vm.saveSpace(value) {
                if (old == null) c.replace(Page.CUSTOM_SPACE, value.id) else c.back()
                c.feedback(if (old == null) "공간을 만들었어요." else "공간을 수정했어요.")
            }
        }
    }
}

@Composable
private fun SnapshotValues(plan: PlanSnapshot) {
    fun amount(value: Long?) = value?.let(::bankWon) ?: "미등록"
    for ((name, value) in listOf("월급" to plan.salary, "정기지출" to plan.expenses,
        "적금 납입" to plan.savings, "CMA 이체" to plan.cma)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Note(name, Modifier.weight(1f))
            Text(amount(value), style = MaterialTheme.typography.titleSmall, color = ink)
        }
    }
    Rule()
    Gap(10)
    val over = plan.unallocated < 0
    Note(if (over) "월급을 초과한 금액" else "생활비 차감 전 남은 금액")
    Text(bankWon(abs(plan.unallocated)), color = if (over) danger else blue, style = MaterialTheme.typography.titleLarge)
    Gap(6)
    Note("생활비, 변동지출, 기타 이체는 빠져 있어요. 실제 잔액이나 저축 가능액과 달라요.")
}

private val snapshotDate = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.KOREA)
private val PlanSnapshot.dateLabel get() = LocalDate.ofEpochDay(day).format(snapshotDate)

@Composable
private fun SavedCalculation(c: Concept, space: CustomSpace, snapshot: PlanSnapshot, current: PlanSnapshot?) {
    var expanded by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    val status = when {
        snapshot.month != c.state.currentMonth -> "다른 달의 계산이에요"
        current == null -> "월급과 정기지출이 있어야 비교할 수 있어요"
        !snapshot.matches(current) -> "현재 등록액과 달라요"
        else -> "현재 등록액과 같아요"
    }
    LineItem("${snapshot.dateLabel} · 전체 재정", status, if (expanded) "접기" else "보기", "history", true) {
        expanded = !expanded
    }
    if (expanded) {
        SnapshotValues(snapshot)
        TextAction("저장한 계산 삭제", danger = true) { deleting = true }
        if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("저장한 계산을 삭제할까요?") },
            text = { Text("이 공간의 ${snapshot.dateLabel} 계산만 지워져요. 원래 일정과 목표는 유지돼요.") },
            confirmButton = { TextAction("삭제", danger = true) {
                deleting = false
                c.vm.saveSpace(space.copy(snapshots = space.snapshots - snapshot)) { c.feedback("저장한 계산을 삭제했어요.") }
            } }, dismissButton = { TextAction("취소") { deleting = false } })
    }
}

@Composable
internal fun CustomSpaceDetail(c: Concept) {
    val s = c.state
    val space = s.spaces.singleOrNull { it.id == c.route.id } ?: return Unavailable(c)
    val goals = s.goals.filter { it.id in space.goalIds }
    val plans = s.bankPlans.filter { it.id in space.planIds }
    val linked = s.tasks.filter { it.goalId in space.goalIds }
    val tasks = linked.filterNot { it.done }.sortedBy { it.nextDue(s.today) }
    val recent = linked.filter { it.completedDays.isNotEmpty() }.maxByOrNull { it.completedDays.first() }
    val current = remember(s.today, s.thisMonth, s.bankPlans) { s.planSnapshot() }
    var deleting by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Title(space.title, Modifier.weight(1f))
        TextAction("공간 편집") { c.open(Page.SPACE_FORM, space.id) }
    }
    if (goals.isEmpty() && plans.isEmpty() && space.snapshots.isEmpty()) {
        Panel {
            Section("어떤 항목을 모아 볼까요?")
            Note("이 공간에 목표나 입출금 일정을 연결해 보세요.")
            TextAction("항목 연결하기") { c.open(Page.SPACE_FORM, space.id) }
        }
        Gap(12)
    }
    for (goal in goals) {
        Panel {
            LineItem(goal.title, goal.kind.label, icon = "goal") { c.open(Page.GOALS, goal.id) }
            GoalBar(goal, s.goalProgress(goal))
            if (tasks.none { it.goalId == goal.id }) {
                TextAction("점검 예약", accessibilityLabel = "${goal.title} 점검 예약") {
                    c.open(Page.TASK_FORM, "goal:${goal.id}")
                }
            }
        }
        Gap(12)
    }
    if (tasks.isNotEmpty() || recent != null) {
        Panel {
            Section("목표 점검")
            for (task in tasks) {
                val due = task.nextDue(s.today)
                LineItem(task.title, date(due, c.state.today) + if (task.monthly) " · 매월" else " · 한 번",
                    if (due <= s.today) "확인" else "예정", "calendar", true) { c.open(Page.TASKS, task.id) }
            }
            if (recent != null) {
                LineItem(recent.title, "${date(recent.completedDays.first(), c.state.today)} · 최근 점검 완료", icon = "check") {
                    c.open(Page.TASK_FORM, recent.id)
                }
            }
        }
        Gap(12)
    }
    if (plans.isNotEmpty()) {
        Panel {
            Section("연결한 입출금 일정")
            for (plan in plans.sortedBy { it.on(s.currentMonth) }) {
                LineItem(plan.label, "${plan.kind.title} · ${plan.on(s.currentMonth)}일", bankWon(plan.amount),
                    icon = plan.kind.icon) { c.open(Page.BANK_FORM, "plan:${plan.id}") }
            }
        }
        Gap(12)
    }
    Panel {
        Section("저장한 계획")
        if (space.snapshots.isEmpty()) {
            Gap(8)
            Note("전체 자금 계획을 저장하면 당시 계산을 다시 볼 수 있어요.")
        }
        for (snapshot in space.snapshots) key(snapshot.day) {
            SavedCalculation(c, space, snapshot, current)
        }
        if (current != null) {
            TextAction("이번 달 전체 자금 계획 검토") { c.open(Page.SAVE_PLAN, "space:${space.id}") }
        } else {
            Note("월급과 정기지출을 등록한 뒤 계산을 저장할 수 있어요.")
        }
    }
    Gap(12)
    TextAction("공간 삭제", danger = true) { deleting = true }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false }, title = { Text("공간을 삭제할까요?") },
        text = { Text("이 공간과 저장한 계산이 지워져요. 연결한 목표와 일정, 점검 예약은 유지돼요.") },
        confirmButton = { TextAction("삭제", danger = true) {
            deleting = false
            c.vm.deleteSpace(space.id) {
                c.back()
                c.feedback("공간을 삭제했어요.")
            }
        } }, dismissButton = { TextAction("취소") { deleting = false } })
    Gap(18)
}

@Composable
internal fun SavePlan(c: Concept) {
    val s = c.state
    val snapshot = s.planSnapshot() ?: return Unavailable(c)
    val source = c.route.id
    val goal = s.goals.singleOrNull { "goal:${it.id}" == source }
    val fixed = s.spaces.singleOrNull { "space:${it.id}" == source }
    if (source.isNotEmpty() && goal == null && fixed == null) return Unavailable(c)
    val suggested = if (goal == null) s.spaces.singleOrNull() else s.spaces.singleOrNull { goal.id in it.goalIds }
    var selected by remember { mutableStateOf((fixed ?: suggested)?.id.orEmpty()) }
    var title by remember { mutableStateOf(goal?.title.orEmpty()) }
    val existing = s.spaces.find { it.id == selected }
    if (selected.isNotEmpty() && existing == null) return Unavailable(c)
    val focus = LocalFocusManager.current
    Gap(12)
    Title("이번 달 전체 자금 계획")
    Gap(6)
    Note("${snapshot.dateLabel} 기준 · 공간에 연결하지 않은 일정도 포함해요.")
    Gap(12)
    Panel(bottom = 18) { SnapshotValues(snapshot) }
    Gap(16)
    Section("저장할 공간")
    if (fixed != null) {
        LineItem(fixed.title, icon = "folder")
    } else {
        Column(Modifier.selectableGroup()) {
            for ((id, name) in s.spaces.map { it.id to it.title } + ("" to "새 공간에 저장")) {
                val chosen = selected == id
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(chosen, role = Role.RadioButton) { selected = id },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(chosen, null)
                    Gap(8)
                    Text(name, color = if (chosen) blue else ink, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
    val valid = if (existing != null) true else spaceNameField(c, title, null) { title = it }
    val replace = existing?.snapshots?.any { it.day == snapshot.day } == true
    if (goal != null && goal.id !in existing?.goalIds.orEmpty()) {
        Note("저장하면 ‘${goal.title}’ 목표도 이 공간에 연결돼요.", color = blue)
    }
    Gap(8)
    Note(if (s.demo) "예시 공간에만 저장해요." else "계산 결과는 기준일과 항목별 합계만 이 기기에 보관해요. 대화 원문은 남기지 않아요.")
    if (replace) Note("같은 날짜에 저장한 계산을 교체해요.", color = danger)
    Gap(18)
    FixedAction {
        Primary(if (replace) "오늘 계산 교체" else "이 공간에 계획 저장", enabled = valid && !c.vm.saving) {
            focus.clearFocus()
            val space = existing ?: CustomSpace(UUID.randomUUID().toString(), title.trim())
            val linked = if (goal == null) space else space.copy(goalIds = space.goalIds + goal.id)
            c.vm.saveSpace(linked.withSnapshot(snapshot)) {
                if (fixed == null) c.replace(Page.CUSTOM_SPACE, space.id) else c.back()
                c.feedback("자금 계획을 저장했어요.")
            }
        }
    }
}
