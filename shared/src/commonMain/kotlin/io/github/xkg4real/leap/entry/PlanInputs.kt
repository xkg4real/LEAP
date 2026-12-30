package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.icon
import io.github.xkg4real.leap.concept.validTaskTitle
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.shortDate
import io.github.xkg4real.leap.followup.LedgerView

/** 입력란이 받는 글자 수. 넘는 글자는 적히지 않는다. */
object EntryLimits {
    const val NAME = 24
    const val TASK = 32
    const val AMOUNT = 12
    const val MONTHS = 3
}

/** 이름 칸은 줄바꿈 같은 제어 문자도 받지 않는다. */
fun acceptsName(text: String, limit: Int) = text.length <= limit && text.none { it.isISOControl() }
fun acceptsDigits(text: String, limit: Int) = text.length <= limit && text.all { it in '0'..'9' }

/** 여럿을 고른 답. "휴가 적금 외 1건" */
fun firstOf(names: List<String>, unit: String): String? = names.firstOrNull()?.let { it + if (names.size > 1) " 외 ${names.size - 1}$unit" else "" }

/** 날짜가 되면 알려 줄지 묻는다. [reminders]는 전체 알림이 켜져 있는지다. */
internal fun alarmQuestion(ask: String, note: String, reminders: Boolean) =
    FormQuestion("askAlarm", ask, "알림", skips = true, action = STEP_ALARM, hint = if (reminders) note else ALARMS_OFF_ASKING, listed = false)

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

    /** 차례로 물을 것. [plans]는 적어 둔 입출금 일정이고 [picked]는 그 가운데 고른 것이다. [fromPlan]은 자금 계획에서 연 화면이다. */
    fun questions(plans: List<BankPlan>, picked: Set<String>, fromPlan: Boolean): List<FormQuestion> = buildList {
        // 목표의 종류는 만들 때 정한다. 지난달까지의 기록이 종류를 따라가기 때문이다.
        if (existing == null) add(FormQuestion("kind", "어떤 목표를 세울까요?", "종류", kind.label, kind.icon))
        val ask = if (count) "구독을 몇 개까지 둘까요?" else if (kind.cap) "한 달에 얼마까지 쓸까요?" else "얼마를 모을까요?"
        add(FormQuestion("amount", ask, if (kind.cap) "매월 상한" else "목표 금액", target?.let(kind::format), ready = target != null,
            action = STEP_NEXT, typing = true, problem = amountProblem, reading = if (count) null else amountReading(target), hint = when {
                kind.cap -> "매달 등록된 ${if (count) "구독 수" else "구독료와 고정비 합계"}를 기준으로 비교해요."
                fromPlan -> GoalQuestions.FROM_PLAN
                else -> "이미 모은 돈까지 더한 전체 금액을 적어 주세요."
            }))
        if (!kind.cap) {
            add(FormQuestion("months", "언제까지 모을까요?", "기간", until, ready = monthsProblem == null, action = STEP_NEXT, typing = true,
                problem = monthsProblem, reading = until))
            val choices = plans.filter(kind::accepts)
            if (choices.isNotEmpty()) add(FormQuestion("plans", "어떤 일정으로 모으나요?", "연결할 일정",
                firstOf(choices.filter { it.id in picked }.map { it.label }, "건"), skips = true, action = STEP_NEXT,
                hint = "직접 확인한 일정만 매월 한 번 반영해요. 같은 이체는 한쪽만 연결하세요. 지난달까지의 확인액은 유지돼요."))
        }
        add(FormQuestion("title", "목표에 이름을 붙여 주세요", "이름", name.ifEmpty { null }, ready = name.isNotEmpty() && titleProblem == null,
            action = STEP_NEXT, typing = true, problem = titleProblem, hint = "24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요.",
            placeholder = if (kind.cap) "이번 달 지출 관리" else "여행 자금"))
    }

    companion object {
        /** 화면을 열 때 보여 줄 남은 개월 수. [deadline]이 없으면 1년이고, 지난 기한은 0이다. */
        fun shownMonths(deadline: YearMonth?, month: YearMonth): String =
            if (deadline == null) "12" else (month.monthsUntil(deadline) + 1).coerceAtLeast(0).toString()
    }
}

/** 목표 입력 화면에서 질문 말고 두 앱이 함께 쓰는 규칙과 말. */
object GoalQuestions {
    /** 금액을 묻는 자리와 확인 화면에 함께 적는다. */
    const val FROM_PLAN = "자금 계획의 적금과 CMA 일정을 미리 선택했어요. 생활비를 빼기 전 금액은 목표로 잡지 않아요."
    const val REMOVED = "목표를 삭제했어요."
    fun saved(fresh: Boolean) = if (fresh) "목표를 만들었어요." else "목표를 수정했어요."

    fun unit(kind: GoalKind) = if (kind == GoalKind.SUBSCRIPTION_CAP) "개" else "원"
    /** 누르면 이름 칸에 그대로 적히는 이름. */
    fun names(kind: GoalKind) = if (kind.cap) listOf("지출 줄이기", "구독 정리") else listOf("여행 자금", "비상금", "내 집 마련")
    /** 목표 금액에 더하는 단추. 개수에는 없다. */
    fun chips(kind: GoalKind): List<AmountChip> = when (kind) {
        GoalKind.SUBSCRIPTION_CAP -> emptyList()
        GoalKind.EXPENSE_CAP -> wonChips(listOf(10_000, 50_000, 100_000))
        else -> wonChips(listOf(100_000, 1_000_000, 10_000_000))
    }
    /** 남은 기간에 더하는 단추. 더하는 크기는 개월 수다. */
    val monthChips = listOf(1L to "1개월", 6L to "6개월", 12L to "1년").map { (size, name) -> AmountChip("+$name", "$name 더하기", size) }
    fun monthsAdded(text: String, size: Long) = ((text.toLongOrNull() ?: 0) + size).coerceAtMost(999).toString()

    /** 금액과 개수는 서로 바꿔 쓸 수 없다. */
    fun keepsAmount(from: GoalKind, to: GoalKind) = unit(from) == unit(to)
    /** 종류를 바꿔도 남길 일정. 새 종류가 받아들이는 것만 남긴다. */
    fun keep(kind: GoalKind, picked: Set<String>, plans: List<BankPlan>) = plans.filter { it.id in picked && kind.accepts(it) }.map { it.id }.toSet()
}

/** 점검 일정 입력 화면의 판단. [due]는 고른 다음 점검일이다. */
class TaskInput(title: String, private val due: Long, private val monthly: Boolean, private val existing: CheckTask?, private val today: Long) {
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

    /**
     * 차례로 물을 것. [alarms]는 알림을 줄 수 있는 때인지, [remind]는 이 점검의 알림, [reminders]는 전체 알림이다.
     * [space]는 자금 계획도 함께 보관할 수 있을 때 그 공간의 이름이다.
     */
    fun questions(alarms: Boolean, remind: Boolean, reminders: Boolean, space: String?): List<FormQuestion> = buildList {
        val note = "점검일 오전 9시 무렵에 알려드려요."
        add(FormQuestion("title", "무엇을 점검할까요?", "이름", name.ifEmpty { null }, ready = name.isNotEmpty() && titleProblem == null,
            action = STEP_NEXT, typing = true, problem = titleProblem, hint = "실명이나 계좌번호를 빼고 32자 이내로 입력하세요.", placeholder = "카드 명세서 확인"))
        add(FormQuestion("due", "언제 확인할까요?", "다음 점검일", shortDate(due, today), ready = dateProblem == null,
            action = STEP_NEXT, problem = dateProblem, hint = TaskQuestions.NOTE))
        add(FormQuestion("monthly", "매월 반복할까요?", "반복", if (monthly) "매월" else "한 번만", listed = false))
        if (alarms) add(alarmQuestion("점검일에 알려드릴까요?", note, reminders))
        add(switchRow("repeat", "매월 반복", frequency))
        if (alarms) add(switchRow("alarm", "점검 알림", if (remind && !reminders) "내 정보에서 결제 알림을 켜세요." else note))
        if (space != null) add(switchRow("plan", "자금 계획도 공간에 보관", "보관할 공간 · $space"))
    }

    companion object {
        /** 새 점검에 처음 보여 줄 날. 목표는 다음 달 5일, 제안은 내일, 그 밖에는 오늘이다. */
        fun firstDay(forGoal: Boolean, forIdea: Boolean, today: Long): Long = when {
            forGoal -> YearMonth.from(LocalDate.ofEpochDay(today)).plusMonths(1).atDay(5).toEpochDay()
            forIdea -> today + 1
            else -> today
        }
    }
}

/** 점검 입력 화면에서 질문 말고 두 앱이 함께 쓰는 말. */
object TaskQuestions {
    /** 날짜를 묻는 자리와 확인 화면에 함께 적는다. */
    const val NOTE = "정한 날에 ‘오늘’에서 확인해요. 결제나 이체는 실행하지 않아요."
    fun saved(due: Long, today: Long, withPlan: Boolean) =
        if (withPlan) "점검 일정을 저장하고 계획을 보관했어요." else "${shortDate(due, today)} 점검을 저장했어요."
    /** [done]은 이미 마친 점검이다. */
    fun removed(done: Boolean) = if (done) "점검 기록을 삭제했어요." else "점검을 취소했어요."
}

/** 맞춤 공간의 이름을 적는 칸의 판단. [exclude]는 지금 고치는 공간이다. */
class SpaceInput(title: String, exclude: String?, private val book: LedgerView) {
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

    /** 공간을 만들거나 고칠 때 차례로 물을 것. [goalIds]와 [planIds]는 고른 항목이다. */
    fun questions(goalIds: Set<String>, planIds: Set<String>): List<FormQuestion> = buildList {
        add(nameQuestion("공간에 이름을 붙여 주세요"))
        if (book.goals.isNotEmpty()) add(linkQuestion("goals", "어떤 목표를 모아 볼까요?", "목표", book.goals.filter { it.id in goalIds }.map { it.title }))
        if (book.bankPlans.isNotEmpty())
            add(linkQuestion("plans", "어떤 일정을 모아 볼까요?", "입출금 일정", book.bankPlans.filter { it.id in planIds }.map { it.label }))
    }

    /** 자금 계획을 담을 곳을 물을 것. [into]는 고른 공간이고 새로 만들면 null이다. [fixed]면 공간에서 연 화면이라 바꾸지 않는다. */
    fun planQuestions(into: CustomSpace?, fixed: Boolean): List<FormQuestion> = buildList {
        if (!fixed && book.spaces.isNotEmpty()) add(FormQuestion("space", "어느 공간에 저장할까요?", "저장할 공간", into?.title ?: "새 공간", "space"))
        if (into == null) add(nameQuestion("새 공간에 이름을 붙여 주세요"))
    }

    private fun nameQuestion(ask: String) = FormQuestion("title", ask, "공간 이름", name.ifEmpty { null }, ready = ready, action = STEP_NEXT, typing = true,
        problem = problem, hint = "24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요.", placeholder = "가족 여행")

    private fun linkQuestion(key: String, ask: String, name: String, chosen: List<String>) = FormQuestion(key, ask, name, firstOf(chosen, "개"),
        skips = true, action = STEP_NEXT, hint = "같은 항목을 여러 공간에 표시할 수 있어요. 연결을 바꿔도 원래 금액과 기록은 유지돼요.")
}

/** 공간과 자금 계획을 저장한 뒤의 말. */
object SpaceQuestions {
    const val PLAN_SAVED = "자금 계획을 저장했어요."
    fun saved(fresh: Boolean) = if (fresh) "공간을 만들었어요." else "공간을 수정했어요."
}
