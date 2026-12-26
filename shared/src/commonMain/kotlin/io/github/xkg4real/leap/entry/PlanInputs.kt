package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.validTaskTitle
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 목표 입력 화면의 판단. [monthsText]는 이번 달을 넣은 남은 개월 수이고 상한 목표에서는 쓰지 않는다. */
class GoalInput(private val kind: GoalKind, title: String, amountText: String, monthsText: String, private val existing: Goal?, month: YearMonth) {
    private val name = title.trim()
    private val count = kind == GoalKind.SUBSCRIPTION_CAP
    private val start = existing?.start ?: month
    private val longest = month.monthsUntil(start.plusMonths(120))
    private val target = amountText.toLongOrNull()?.takeIf { it in 1L..(if (count) 99L else 999_999_999_999L) }
    private val deadline = if (kind.cap) start else monthsText.toLongOrNull()?.takeIf { it in 1L..longest }
        ?.let { month.plusMonths(it - 1) }?.takeIf { it >= start }
    val titleProblem = when {
        PrivateInput.mayContainSecret(title) -> "번호와 이메일을 빼고 입력하세요."
        name.length > 24 -> "24자 이내로 입력하세요."
        else -> null
    }
    val amountProblem = when {
        amountText.isEmpty() || target != null -> null
        count -> "1~99개로 입력하세요."
        else -> "1~999,999,999,999원으로 입력하세요."
    }
    val monthsProblem = if (deadline != null) null else "1~${longest}개월로 입력하세요."
    /** "2027년 3월 말까지" */
    val until = deadline?.takeUnless { kind.cap }?.let { "${it.year}년 ${it.monthValue}월 말까지" }
    val ready = name.isNotEmpty() && name.none { it.isISOControl() } && titleProblem == null && target != null && deadline != null

    fun goal(id: String, planIds: Set<String>): Goal? =
        if (!ready || target == null || deadline == null) null
        else Goal(existing?.id ?: id, name, kind, target, start, deadline, if (kind.cap) emptySet() else planIds)

    companion object {
        /** 화면을 열 때 보여 줄 남은 개월 수. [deadline]이 없으면 1년이고, 지난 기한은 0이다. */
        fun shownMonths(deadline: YearMonth?, month: YearMonth): String =
            if (deadline == null) "12" else (month.monthsUntil(deadline) + 1).coerceAtLeast(0).toString()
    }
}

/** 점검 일정 입력 화면의 판단. [due]는 고른 다음 점검일이다. */
class TaskInput(title: String, private val due: Long, private val monthly: Boolean, private val existing: CheckTask?, today: Long) {
    private val name = title.trim()
    private val shown = existing?.nextDue(today)
    private val history = existing?.completedDays.orEmpty()
    // 날짜를 바꾸지 않으면 31일 점검을 짧은 달에 열어 저장해도 31일로 남는다.
    private val anchor = if (existing?.monthly == true && due == shown) existing.anchorDay else LocalDate.ofEpochDay(due).dayOfMonth
    val titleProblem = if (title.isEmpty() || validTaskTitle(name)) null
        else if (name.length > 32) "32자 이내로 입력하세요." else "번호와 이메일을 빼고 이름을 입력해 주세요."
    val dateProblem = if (due < today && (existing == null || due != shown) || history.any { it >= due })
        "오늘 이후, 마지막 점검보다 늦은 날짜를 선택하세요." else null
    val frequency = when {
        !monthly -> "선택한 날짜에 한 번만 확인해요."
        anchor > 28 -> "매월 ${anchor}일에 확인해요. 해당 날짜가 없으면 말일로 조정해요."
        else -> "매월 ${anchor}일에 확인해요."
    }
    val ready = validTaskTitle(name) && dateProblem == null

    fun task(id: String, remind: Boolean, goalId: String?, ideaKey: String?): CheckTask? =
        if (!ready) null else CheckTask(existing?.id ?: id, name, due, monthly, remind, goalId, anchor, history, ideaKey)

    companion object {
        /** 새 점검에 처음 보여 줄 날. 목표는 다음 달 5일, 제안은 내일, 그 밖에는 오늘이다. */
        fun firstDay(forGoal: Boolean, forIdea: Boolean, today: Long): Long = when {
            forGoal -> YearMonth.from(LocalDate.ofEpochDay(today)).plusMonths(1).atDay(5).toEpochDay()
            forIdea -> today + 1
            else -> today
        }
    }
}

/** 맞춤 공간의 이름을 적는 칸의 판단. [exclude]는 지금 고치는 공간이다. */
class SpaceInput(title: String, exclude: String?, book: LedgerView) {
    private val name = title.trim()
    val problem = when {
        PrivateInput.mayContainSecret(title) -> "번호나 이메일을 빼고 입력하세요."
        name.length > 24 -> "24자 이내로 입력하세요."
        book.spaces.any { it.id != exclude && it.title == name } -> "이미 사용 중인 공간 이름이에요."
        else -> null
    }
    val ready = name.isNotEmpty() && name.none { it.isISOControl() } && problem == null

    /** [existing]에 보관한 계산은 그대로 둔다. */
    fun space(id: String, existing: CustomSpace?, goalIds: Set<String>, planIds: Set<String>): CustomSpace? =
        if (!ready) null else CustomSpace(existing?.id ?: id, name, goalIds, planIds, existing?.snapshots.orEmpty())
}
