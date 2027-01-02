package io.github.xkg4real.leap.rules

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.confirmed
import io.github.xkg4real.leap.concept.needsCashRefresh
import io.github.xkg4real.leap.concept.on
import io.github.xkg4real.leap.concept.wonTotal
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.LedgerView

class RulePreview(val canAdd: Boolean, val message: String)
class RuleRow(val id: String, val title: String, val detail: String)
class RuleSuggestion(val text: String, val reason: String)
class RuleReport(
    val raw: String, val rules: List<RuleRow>, val history: List<String>, val suggestions: List<RuleSuggestion>, val error: String,
)

/**
 * 양쪽 앱이 같은 규칙을 읽고 같은 순서로 점검한다. 실행 효과는 앱 안에 남기는 알림 하나뿐이다.
 * 원장·은행·외부 AI를 변경하거나 호출하지 않는다. 앱이 규칙과 이력을 한 묶음으로 저장한다.
 */
object MoneyRules {
    val examples = listOf(
        "잔액이 30만 원 미만이면 알려줘", "구독 결제 3일 전에 알려줘", "월급일 2일 전에 알려줘",
        "매월 정기지출이 50만 원을 넘으면 알려줘", "점검일 1일 전에 알려줘",
    )
    private const val DAMAGED = "저장한 규칙을 읽을 수 없어 점검을 멈췄어요. 기존 파일은 그대로 뒀어요."

    fun preview(raw: String, text: String): RulePreview {
        val rules = decodeBook(raw) ?: return RulePreview(false, DAMAGED)
        val condition = readCondition(text)
            ?: return RulePreview(false, "예시처럼 조건 하나와 ‘알려줘’를 함께 적어 주세요. 금액은 원으로, 일정은 1~31일 전으로 설정할 수 있어요.")
        val other = rules.firstOrNull { it.condition.topic == condition.topic }?.condition
        if (other != null) {
            val message = if (other.boundary == condition.boundary) "같은 조건이 이미 있어요."
            else "기존 규칙과 겹쳐요. 이 주제는 한 가지 조건만 쓸 수 있어요."
            return RulePreview(false, "$message 등록된 조건은 ‘${other.title}’예요.")
        }
        val limit = if (condition.topic == Topic.BILLS) "한 달에" else "하루에"
        return RulePreview(true, "${condition.title} · 조건이 맞으면 $limit 한 번 앱에 알림을 남겨요.")
    }

    /** 화면에서 조건을 확인하고 추가를 누른 경우에만 호출한다. 현재 파일 기준으로 충돌을 다시 검사한다. */
    fun approve(raw: String, text: String): String {
        val rules = decodeBook(raw) ?: return raw
        val condition = readCondition(text) ?: return raw
        if (rules.any { it.condition.topic == condition.topic }) return raw
        return (rules + ActiveRule(condition)).sortedBy { it.condition.topic }.encode()
    }

    /** 이 주제의 이력도 함께 지운다. 금액이나 날짜를 바꾼 새 규칙에는 이전 화면의 삭제 요청이 닿지 않는다. */
    fun remove(raw: String, id: String): String =
        decodeBook(raw)?.filterNot { it.condition.id == id }?.encode() ?: raw

    fun evaluate(raw: String, ledger: LedgerView, today: Long): RuleReport {
        fun stopped(message: String) = RuleReport(raw, emptyList(), emptyList(), emptyList(), message)
        val rules = decodeBook(raw) ?: return stopped(DAMAGED)
        return try {
            val date = LocalDate.ofEpochDay(today)
            val updated = mutableListOf<ActiveRule>()
            val rows = rules.map { rule ->
                val condition = rule.condition
                val check = ledger.check(condition, date)
                val next = if (check.matches) rule.record(date) else rule
                updated += next
                val status = when {
                    !check.matches -> check.detail
                    next.days.first() > date -> "기기의 날짜를 확인해 주세요. 이전 실행일보다 이른 날이에요."
                    else -> check.detail + " " + fullDate(next.days.first().toEpochDay()) + "에 알림을 남겼어요."
                }
                RuleRow(condition.id, condition.title, status)
            }
            val history = updated.flatMap { rule ->
                rule.days.map { day -> day to rule.condition.explanation(day) }
            }.sortedByDescending { it.first }.map { it.second }
            val used = rules.map { it.condition.topic }.toSet()
            RuleReport(updated.encode(), rows, history, ledger.suggestions(date, used), "")
        } catch (_: IllegalArgumentException) {
            stopped("기기 날짜와 등록한 일정을 확인해 주세요. 규칙과 실행 기록은 바꾸지 않았어요.")
        }
    }
}

private class Check(val detail: String, val matches: Boolean = false)

private fun LedgerView.check(condition: Condition, date: LocalDate): Check {
    val today = date.toEpochDay()
    val month = YearMonth.from(date)
    when (condition.topic) {
        Topic.CASH -> {
            val cash = holdings.filter { it.kind == AssetKind.CASH }
            if (cash.isEmpty()) return Check("자산에 입출금·현금 잔액을 등록하면 점검해요.")
            if (needsCashRefresh(today) || savingsGuard?.let { it.month == month && it.pendingCash.isNotEmpty() } == true) {
                return Check("오늘 남은 입출금·현금 잔액을 모두 확인해 주세요.")
            }
            val total = cash.sumOf { it.amount }
            return Check("오늘 확인한 잔액은 ${won(total)}이에요.", total < condition.boundary)
        }
        Topic.BILLS -> {
            val scheduled = expenses.filter { it.billedIn(month) }
            if (scheduled.none { it.currency == Currency.KRW }) return Check("이번 달 등록한 원화 정기지출이 없어요.")
            val total = scheduled.wonTotal()
            val excluded = if (scheduled.any { it.currency != Currency.KRW }) " 외화는 제외했어요." else ""
            return Check("이번 달 등록한 원화 청구 예정액은 ${won(total)}이에요.$excluded", total > condition.boundary)
        }
        else -> Unit
    }
    val due = date.plusDays(condition.value)
    val target = YearMonth.from(due)
    val count = when (condition.topic) {
        Topic.SUBSCRIPTION -> expenses.count { !it.fixed && it.nextCharge(due) == due }
        Topic.SALARY -> bankPlans.count {
            it.kind == BankKind.SALARY && it.on(target) == due.dayOfMonth && !it.confirmed(target)
        }
        Topic.REVIEW -> tasks.count { !it.done && it.nextDue(due.toEpochDay()) == due.toEpochDay() }
    }
    val whenDue = fullDate(due.toEpochDay())
    return if (count > 0) Check("${whenDue}에 일정이 ${count}건 있어요.", true)
    else Check("${whenDue}에 해당하는 일정이 없어요.")
}

private fun Condition.explanation(day: LocalDate): String {
    val reason = when (topic) {
        Topic.CASH -> "그날 확인한 잔액이 기준에 해당했어요."
        Topic.BILLS -> "그달 등록한 원화 청구 예정액이 기준에 해당했어요."
        else -> "${fullDate(day.plusDays(value).toEpochDay())}에 예정된 일정이 있었어요."
    }
    return "${fullDate(day.toEpochDay())} · $title · $reason"
}

/** 사용자가 직접 남긴 서로 다른 두 번 이상의 행동만 센다. 제안은 자동 저장하거나 실행하지 않는다. */
private fun LedgerView.suggestions(date: LocalDate, used: Set<Topic>): List<RuleSuggestion> = buildList {
    val today = date.toEpochDay()
    if (Topic.REVIEW !in used) {
        val dates = tasks.flatMap { it.completedDays }.filter { it in today - 89..today }.distinct()
        if (dates.size >= 2 && tasks.any { !it.done }) {
            add(RuleSuggestion("점검일 1일 전에 알려줘", "지난 90일 중 ${dates.size}일에 직접 점검을 마쳤어요. 다음 점검도 미리 확인할 수 있어요."))
        }
    }
    if (Topic.SUBSCRIPTION !in used) {
        val optedIn = expenses.count { it.remind && !it.fixed && it.nextCharge(date) != null }
        if (optedIn >= 2) {
            add(RuleSuggestion("구독 결제 3일 전에 알려줘", "구독 ${optedIn}건에 알림을 켰어요. 앱에서 전체 구독을 결제 전에 모아 볼 수 있어요."))
        }
    }
    if (Topic.CASH !in used) {
        val month = YearMonth.from(date)
        val regular = expenses.filter { it.billedIn(month) }.wonTotal()
        val tracked = holdings.any { item ->
            item.kind == AssetKind.CASH && item.checkedDay <= today && item.history.keys.count { it.monthsUntil(month) in 0..2 } >= 2
        }
        if (tracked && regular > 0) {
            add(RuleSuggestion("잔액이 ${won(regular)} 미만이면 알려줘",
                "최근 세 달 중 두 달 이상 잔액을 기록했어요. 이번 달 원화 정기지출 합계를 고정 기준으로 제안해요."))
        }
    }
}
