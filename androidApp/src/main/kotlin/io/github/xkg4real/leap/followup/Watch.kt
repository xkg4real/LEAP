package io.github.xkg4real.leap.followup

import android.content.Context
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.paymentSources
import io.github.xkg4real.leap.automation.resolved
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** 마지막으로 직접 선택한 비교 순서만 남긴다. 한도나 목표 변경 권한은 없다. */
internal enum class PlanPreference(val label: String) {
    KEEP("기한을 미루고 싶지 않아요"), LOWER("월 납입을 늘리기 부담돼요")
}

/** 별도 승인 없이 허용하는 범위는 이 휴대폰 안의 계산과 알림뿐이다. */
internal data class WatchRules(
    val savings: SavingsRule? = null,
    val transfers: Boolean = false,
    val alerts: Boolean = false,
    val closedMonth: String? = null,
    val attention: Boolean = false,
    val adaptive: Boolean = false,
    val preference: PlanPreference? = null,
    /** null은 동의하지 않음. 빈 목록은 동의했지만 아직 마친 달이 없는 상태다. */
    val learning: SavingsLearning? = null,
) {
    val active get() = savings != null || transfers || attention
    fun sameLearningBasis(other: WatchRules) = savings == other.savings && adaptive == other.adaptive && transfers == other.transfers
    fun validFor(state: ConceptUiState): WatchRules {
        val ids = savings?.orderedIds.orEmpty().filter { id -> state.planGoals.any { it.id == id } }
        if (savings == null || ids.isEmpty()) return WatchRules(
            transfers = transfers, alerts = (transfers || attention) && alerts, attention = attention)
        val remaining = savings.copy(goalId = ids.first(), following = ids.drop(1),
            priorityUntilFull = savings.priorityUntilFull && ids.first() == savings.goalId && ids.size > 1)
        val until = remaining.pauseMonth
        val current = if (until != null && until < state.currentMonth)
            remaining.copy(pauseMonth = null, medicalOnly = false, pauseAbove = null) else remaining
        return copy(savings = current, adaptive = adaptive && !current.priorityUntilFull && ids.size > 1,
            learning = learning?.let { if (ids == savings.orderedIds) it else SavingsLearning() },
            closedMonth = closedMonth?.takeIf { it == state.currentMonth.toString() })
    }
}

/** 한 달 분만 유지한다. 제안액은 다음 계산과 비교할 때만 쓰고 화면은 항상 최신 입력으로 계산한다. */
internal data class WatchState(
    val rules: WatchRules = WatchRules(),
    val month: String = "",
    val lastExtra: Long? = null,
    val change: SavingsChange? = null,
    val delivered: Set<String> = emptySet(),
    val lastPaid: Long = 0L,
    /** 첫 추가 납입이 확인되기 전 마지막 유효 제안. 지난달로 넘어가면 폐기한다. */
    val offer: Long? = null,
)

internal enum class SavingsChange { LOWER, WITHDRAWN }

internal data class WatchResult(
    val review: SavingsReview?,
    val exceptions: Map<String, PlanReview>,
    val next: WatchState,
    val pending: Set<String>,
)

internal fun ConceptUiState.currentReview(
    id: String, rule: SavingsRule?, journal: DetectionState, missedEvent: Boolean,
): SavingsReview? {
    val ready = journal.enabled && journal.includeShops && journal.sources.isNotEmpty()
    val sources = if (ready) journal.sources.mapNotNull(paymentSources::get).toSet() else emptySet()
    val payments = if (ready) journal.payments.resolved(contracts) else emptyList()
    val months = setOf(currentMonth.toString(), currentMonth.minusMonths(1).toString())
    val missed = missedEvent || journal.misses.any { it.source in journal.sources && it.month in months && it.count > 0 }
    return savingsReview(id, today, payments, sources, missed, rule)
}

/** 원장을 수정하지 않는다. 이전 달, 권한 철회, 목표 삭제 후에는 이전 추정액과 비교하지 않는다. */
internal fun ConceptUiState.evaluateWatch(old: WatchState, journal: DetectionState, missedEvent: Boolean): WatchResult {
    val valid = old.rules.validFor(this)
    val ids = valid.savings?.orderedIds.orEmpty()
    val sameTargets = old.rules.savings?.orderedIds == ids
    val prior = old.month.takeIf { sameTargets && old.offer != null }?.let { YearMonth.parse(it) }
    fun confirmedIn(period: YearMonth) = goals.filter { it.id in ids }.sumOf { it.additional[period] ?: 0L }
    val learning = valid.learning?.advance(currentMonth, prior, old.offer, prior?.let(::confirmedIn) ?: 0L)
    val rules = valid.copy(learning = learning)
    val month = currentMonth.toString()
    val date = LocalDate.ofEpochDay(today)
    val issues = if (rules.transfers && journal.enabled && journal.bankApps.isNotEmpty() && !missedEvent) {
        val rows = bankHistory(journal.bankEvents, bankPlans, journal.dismissed).filter { it.event.source in journal.bankApps }
        transferReviews(rows, bankPlans, date, tasks).filterValues { it.needsAttention }
    } else emptyMap()
    val rule = rules.savings?.takeIf { rules.closedMonth != month }
    val review = rule?.let { currentReview(it.goalId, it, journal, missedEvent) }?.let { result ->
        if (issues.isNotEmpty() && result.estimate != null) {
            result.copy(note = "출금 내역을 먼저 확인해 주세요. 확인하기 전까지 추가 저축 제안을 보류해요.",
                estimate = null, shares = result.shares.map { it.copy(amount = 0L) })
        } else {
            val limited = learning?.adjust(result) ?: result
            if (rules.adaptive) limited.deadlineFirst(requireNotNull(rule), planGoals) else limited
        }
    }
    val amount = review?.estimate?.extra
    val compare = old.month == month && rule != null && journal.enabled && journal.includeShops && journal.sources.isNotEmpty()
    val paid = review?.paid ?: 0L
    val newlyPaid = (paid - old.lastPaid).coerceAtLeast(0L)
    val last = ((old.lastExtra ?: 0L) - newlyPaid).coerceAtLeast(0L)
    val change = when {
        !compare || review == null -> null
        (amount ?: 0) < last -> if ((amount ?: 0) == 0L) SavingsChange.WITHDRAWN else SavingsChange.LOWER
        (amount ?: 0) > last || newlyPaid > 0L -> null
        else -> old.change
    }
    val pending = buildSet {
        for ((id, issue) in issues) add("plan:$id:${issue.dueDay}:${issue.status}")
        if (rule != null && review != null) {
            if (change != null) add("savings:${rule.goalId}:$month:$change:${amount ?: 0L}")
            if (date.dayOfMonth == date.lengthOfMonth() && (amount ?: 0) > 0)
                add("final:${rule.goalId}:$month")
        }
    }
    val delivered = old.delivered.intersect(pending)
    val offer = when {
        learning == null || savingsGuard?.let { it.month == currentMonth && it.deleted } == true -> null
        // 납입 후 현금 재확인 대기나 이번 달 점검 닫기는 납입 직전의 제안을 지우지 않는다.
        confirmedIn(currentMonth) > 0L -> old.offer.takeIf { sameTargets && old.month == month }
        else -> amount?.takeIf { it > 0L && paid == 0L }
    }
    return WatchResult(review, issues, WatchState(rules, month, amount, change, delivered, paid, offer), pending)
}

/** 이 기기에서만 유효하다. 백업에 넣지 않고 원장을 교체할 때 폐기한다. */
internal object WatchStore {
    private val file = PrivateFile("watch.v1", "leap.watch.v1")
    val changes = MutableStateFlow(0L)

    @Synchronized
    fun read(context: Context): WatchState {
        val entry = JSONObject(file.read(context) ?: return WatchState())
        val rule = if (entry.has("goal")) {
            val ids = if (entry.has("following")) entry.getJSONArray("following") else JSONArray()
            SavingsRule(entry.getString("goal"), entry.getLong("reserve"), entry.getLong("limit"),
                List(ids.length()) { ids.getString(it) }, if (entry.has("floor")) entry.getLong("floor") else 0L,
                if (entry.has("pause")) entry.getLong("pause") else null,
                entry.has("medical") && entry.getBoolean("medical"), entry.has("priority") && entry.getBoolean("priority"),
                if (entry.has("pauseMonth")) YearMonth.parse(entry.getString("pauseMonth")) else null)
        } else null
        val learning = if (rule == null || !entry.has("learning")) null else {
            val rows = entry.getJSONArray("learning")
            SavingsLearning(List(rows.length()) { index ->
                val row = rows.getJSONArray(index)
                SavingsOutcome(YearMonth.parse(row.getString(0)), row.getLong(1), row.getLong(2))
            })
        }
        val rules = WatchRules(rule, entry.getBoolean("transfers"), entry.getBoolean("alerts"),
            if (entry.has("closed")) entry.getString("closed") else null, entry.optBoolean("attention"),
            entry.optBoolean("adaptive"), PlanPreference.entries.find { it.name == entry.optString("preference") }, learning)
        val keys = entry.getJSONArray("delivered")
        return WatchState(rules, entry.getString("month"),
            if (entry.has("last")) entry.getLong("last") else null,
            if (entry.has("change")) SavingsChange.valueOf(entry.getString("change")) else null,
            (0 until keys.length()).map { keys.getString(it) }.toSet(),
            if (entry.has("paid")) entry.getLong("paid") else 0L,
            if (learning != null && entry.has("offer")) entry.getLong("offer") else null)
    }

    @Synchronized
    fun save(context: Context, state: WatchState) {
        val rules = state.rules
        if (!rules.active) return clear(context)
        val entry = JSONObject().put("transfers", rules.transfers).put("alerts", rules.alerts)
            .put("preference", rules.preference?.name).put("adaptive", rules.adaptive)
            .put("attention", rules.attention).put("closed", rules.closedMonth).put("month", state.month).put("last", state.lastExtra).put("paid", state.lastPaid)
            .put("change", state.change?.name).put("delivered", JSONArray(state.delivered))
        rules.savings?.let {
            entry.put("goal", it.goalId).put("reserve", it.reserve).put("limit", it.monthlyLimit)
                .put("following", JSONArray(it.following)).put("floor", it.livingFloor).put("pause", it.pauseAbove)
                .put("medical", it.medicalOnly).put("priority", it.priorityUntilFull).put("pauseMonth", it.pauseMonth?.toString())
        }
        rules.learning?.let { saved ->
            val rows = JSONArray()
            for (row in saved.outcomes) rows.put(JSONArray().put(row.month.toString()).put(row.offer).put(row.paid))
            entry.put("learning", rows).put("offer", state.offer)
        }
        file.write(context, entry.toString())
        check(read(context) == state)
        changes.value++
    }

    @Synchronized
    fun clear(context: Context) {
        file.delete(context)
        changes.value++
    }
}
