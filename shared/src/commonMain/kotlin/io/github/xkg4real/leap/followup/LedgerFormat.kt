package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.PlanSnapshot
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.json.JsonList
import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson

/**
 * 기록 파일과 백업이 함께 쓰는 형식. 파일을 잠그고 저장하는 일은 각 앱이 맡는다.
 * AI와 나눈 대화, 알림 원문, 은행 접속 정보는 들어가지 않는다.
 *
 * 이전 원장은 읽을 때 다시 쓰지 않는다. v3에서 입출금 일정, v4에서 목표, v5에서 점검·공간·제안 보류를 추가했다.
 * v6은 v5에 계정별 구독, 직접 추가한 항목, 외화를 더한 형식이다. 이 가운데 하나라도 있을 때만 v6으로 쓴다.
 * v7은 v6에 결제 주기, 무료 체험, 다른 요금에 포함된 구독, 연결한 상점 이름, 자산 금액을 더한 형식이다. 쓸 때만 v7이 된다.
 * v8은 실제 추가 납입·환불 또는 잔액 재확인에만 쓴다. 구버전이 이 금액을 빠뜨리고 덮어쓰지 못하게 한다.
 * v9는 사용자가 은행의 기존 예약 대조를 시작한 경우에만 쓴다.
 */
object LedgerFormat {
    /** 읽지 못하면 예외를 던진다. 부르는 쪽은 그 파일을 빈 기록으로 덮지 않는다. */
    @Throws(Exception::class)
    fun decode(raw: String): Ledger {
        val file = parseJson(raw)
        if (file is JsonList) return Ledger(file.objects().map(::record), emptyList())
        val data = requireNotNull(file as? JsonObject) { "기록 파일의 형식이 달라요" }
        val version = data.int("version")
        require(version in 2..9) { "이 버전에서 읽을 수 없는 기록이에요" }
        val base = Ledger(
            records = data.list("records").objects().map(::record),
            expenses = data.list("expenses").objects().map(::expense),
            bankPlans = if (version >= 3) data.list("bankPlans").objects().map(::bankPlan) else emptyList(),
            goals = if (version >= 4) data.list("goals").objects().map(::goal) else emptyList(),
        )
        require((version == 9) == base.bankPlans.any { it.reservation != null }) { "은행 예약 점검 기록을 확인할 수 없어요." }
        if (version < 5) return base
        val pauses = data.child("ideaPauses")
        val ledger = base.copy(
            tasks = data.list("tasks").objects().map(::task),
            spaces = data.list("spaces").objects().map(::space),
            ideaPauses = pauses.keys.associateWith(pauses::long),
            holdings = if (data.has("assets")) data.list("assets").objects().map(::holding) else emptyList(),
            savingsGuard = if (!data.has("savingsGuard")) null else data.child("savingsGuard").let {
                SavingsGuard(YearMonth.parse(it.string("month")), it.boolean("deleted"), it.ids("pendingCash"))
            },
        )
        require(version != 8 || ledger.hasResults()) { "납입 또는 환불 내역을 확인할 수 없어요." }
        return ledger
    }

    private fun Ledger.hasResults() = savingsGuard != null || goals.any { it.additional.isNotEmpty() } ||
        records.any { it.refund != null }

    fun encode(ledger: Ledger): String {
        val records = list(ledger.records, ::json)
        val extended = ledger.expenses.any { it.service != it.id || it.label.isNotEmpty() || it.currency != Currency.KRW }
        val scheduled = ledger.expenses.any { it.every != 1 || it.first != null || it.included || it.aliases.isNotEmpty() } ||
            ledger.holdings.isNotEmpty()
        val version = when {
            ledger.bankPlans.any { it.reservation != null } -> 9
            ledger.hasResults() -> 8
            scheduled -> 7
            extended -> 6
            ledger.tasks.isNotEmpty() || ledger.spaces.isNotEmpty() || ledger.ideaPauses.isNotEmpty() -> 5
            ledger.goals.isNotEmpty() -> 4
            ledger.bankPlans.isNotEmpty() -> 3
            ledger.expenses.isNotEmpty() -> 2
            else -> return records.toString()
        }
        val data = JsonObject().put("version", version).put("records", records).put("expenses", list(ledger.expenses, ::json))
        if (version >= 3) data.put("bankPlans", list(ledger.bankPlans, ::json))
        if (version >= 4) data.put("goals", list(ledger.goals, ::json))
        if (version >= 5) {
            data.put("tasks", list(ledger.tasks, ::json)).put("spaces", list(ledger.spaces, ::json))
                .put("ideaPauses", amounts(ledger.ideaPauses))
            if (ledger.holdings.isNotEmpty()) data.put("assets", list(ledger.holdings, ::json))
            ledger.savingsGuard?.let { guard ->
                data.put("savingsGuard", JsonObject().put("month", guard.month.toString())
                    .put("deleted", guard.deleted).put("pendingCash", JsonList(guard.pendingCash.toList())))
            }
        }
        return data.toString()
    }
}

private fun <T> list(items: List<T>, json: (T) -> JsonObject) = JsonList(items.map(json))
private fun amounts(values: Map<String, Long>) = JsonObject().apply { values.forEach { (name, value) -> put(name, value) } }
private fun months(history: Map<YearMonth, Long>) = amounts(history.entries.associate { it.key.toString() to it.value })
private fun JsonObject.months(name: String) = child(name).let { it.keys.associate { month -> YearMonth.parse(month) to it.long(month) } }
private fun JsonObject.ids(name: String): Set<String> {
    val ids = list(name).strings()
    return ids.toSet().also { require(it.size == ids.size) { "같은 항목이 두 번 연결돼 있어요" } }
}

private fun json(record: FollowUp) = JsonObject().put("id", record.id).put("service", record.serviceId)
    .put("channel", record.channel.name).put("requested", record.requestedDay).put("due", record.dueDay)
    .put("remind", record.remind).put("outcome", record.outcome.name)
    .put("checked", record.checkedDay).put("checkedAt", record.checkedAtMillis)
    .put("inquiryDueDay", record.inquiryDueDay)
    .put("refund", record.refund?.let {
        JsonObject().put("expected", it.expected).put("currency", it.currency.name).put("due", it.dueDay)
            .put("recorded", it.recordedDay).put("recordedAt", it.recordedAtMillis)
            .put("confirmed", it.confirmed).put("confirmedAt", it.confirmedAtMillis)
    })

private fun record(entry: JsonObject) = FollowUp(
    id = entry.string("id"), serviceId = entry.string("service"), channel = BillingChannel.valueOf(entry.string("channel")),
    requestedDay = entry.long("requested"), dueDay = entry.long("due"),
    remind = entry.boolean("remind"), outcome = Outcome.valueOf(entry.string("outcome")),
    checkedDay = entry.longOrNull("checked"), checkedAtMillis = entry.longOrNull("checkedAt"),
    inquiryDueDay = entry.longOrNull("inquiryDueDay"),
    refund = if (entry.has("refund")) entry.child("refund").let {
        RefundPromise(
            expected = it.long("expected"), currency = Currency.valueOf(it.string("currency")), dueDay = it.long("due"),
            recordedDay = it.long("recorded"), recordedAtMillis = it.long("recordedAt"),
            confirmed = it.long("confirmed"), confirmedAtMillis = it.longOrNull("confirmedAt"),
        )
    } else null,
)

private fun json(item: Expense) = JsonObject().put("id", item.id).put("name", item.name).put("amount", item.amount)
    .put("day", item.day).put("fixed", item.fixed).put("remind", item.remind)
    .put("excludedFrom", item.excludedFrom?.toString())
    .put("service", item.service.takeIf { it != item.id })
    .put("label", item.label.ifEmpty { null }).put("merchant", item.merchant.ifEmpty { null })
    .put("currency", item.currency.name.takeIf { item.currency != Currency.KRW })
    .put("every", item.every.takeIf { it != 1 }).put("first", item.first).put("trial", true.takeIf { item.trial })
    .put("aliases", item.aliases.takeIf { it.isNotEmpty() }?.let { JsonList(it.toList()) })

private fun expense(entry: JsonObject): Expense {
    val id = entry.string("id")
    return Expense(
        id = id, name = entry.string("name"), amount = entry.long("amount"), day = entry.int("day"),
        fixed = entry.boolean("fixed"), remind = entry.has("remind") && entry.boolean("remind"),
        excludedFrom = entry.stringOrNull("excludedFrom")?.let(YearMonth::parse),
        service = entry.stringOrNull("service") ?: id, label = entry.stringOrNull("label").orEmpty(),
        currency = entry.stringOrNull("currency")?.let(Currency::valueOf) ?: Currency.KRW,
        merchant = entry.stringOrNull("merchant").orEmpty(),
        every = if (entry.has("every")) entry.int("every") else 1, first = entry.longOrNull("first"),
        trial = entry.has("trial") && entry.boolean("trial"),
        aliases = if (entry.has("aliases")) entry.list("aliases").strings().toSet() else emptySet(),
    )
}

private fun json(plan: BankPlan) = JsonObject().put("id", plan.id).put("kind", plan.kind.name).put("label", plan.label)
    .put("amount", plan.amount).put("day", plan.day).put("remind", plan.remind)
    .put("eventId", plan.eventId).put("checkedMonth", plan.checkedMonth)
    .put("reservation", plan.reservation?.let {
        JsonObject().put("amount", it.amount).put("first", it.firstDay).put("started", it.startedDay)
            .put("status", it.status.name).put("reviewed", it.reviewedDay)
    })

private fun bankPlan(entry: JsonObject) = BankPlan(
    id = entry.string("id"), kind = BankKind.valueOf(entry.string("kind")), label = entry.string("label"),
    amount = entry.long("amount"), day = entry.int("day"), remind = entry.boolean("remind"),
    eventId = entry.stringOrNull("eventId"), checkedMonth = entry.stringOrNull("checkedMonth"),
    reservation = if (entry.has("reservation")) entry.child("reservation").let {
        BankReservation(it.long("amount"), it.long("first"), it.long("started"),
            ReservationStatus.valueOf(it.string("status")), it.longOrNull("reviewed"))
    } else null,
)

private fun json(goal: Goal) = JsonObject().put("id", goal.id).put("title", goal.title).put("kind", goal.kind.name)
    .put("target", goal.target).put("start", goal.start.toString()).put("deadline", goal.deadline.toString())
    .put("planIds", JsonList(goal.planIds.toList())).put("history", months(goal.history))
    .also { if (goal.additional.isNotEmpty()) it.put("additional", months(goal.additional)) }

private fun goal(entry: JsonObject) = Goal(
    id = entry.string("id"), title = entry.string("title"), kind = GoalKind.valueOf(entry.string("kind")),
    target = entry.long("target"), start = YearMonth.parse(entry.string("start")),
    deadline = YearMonth.parse(entry.string("deadline")), planIds = entry.ids("planIds"), history = entry.months("history"),
    additional = if (entry.has("additional")) entry.months("additional") else emptyMap(),
)

private fun json(task: CheckTask) = JsonObject().put("id", task.id).put("title", task.title)
    .put("dueDay", task.dueDay).put("monthly", task.monthly).put("remind", task.remind).put("goalId", task.goalId)
    .put("anchorDay", task.anchorDay).put("completedDays", JsonList(task.completedDays)).put("ideaKey", task.ideaKey)
    // 구버전은 부가 정보를 무시하고 일반 확인할 일로만 읽는다. 어떤 버전도 이 표식으로 해지를 실행하지 않는다.
    .put("cancelCheck", task.cancelCheck?.let { JsonObject().put("charge", it.chargeId).put("service", it.serviceId)
        .put("channel", it.channel.name).put("next", it.nextBill) })

private fun task(entry: JsonObject) = CheckTask(
    id = entry.string("id"), title = entry.string("title"), dueDay = entry.long("dueDay"),
    monthly = entry.boolean("monthly"), remind = entry.boolean("remind"), goalId = entry.stringOrNull("goalId"),
    anchorDay = entry.int("anchorDay"), completedDays = entry.list("completedDays").longs(), ideaKey = entry.stringOrNull("ideaKey"),
    cancelCheck = if (!entry.has("cancelCheck")) null else entry.child("cancelCheck").let {
        CancelCheck(it.string("charge"), it.string("service"), BillingChannel.valueOf(it.string("channel")), it.long("next"))
    },
)

private fun json(space: CustomSpace) = JsonObject().put("id", space.id).put("title", space.title)
    .put("goalIds", JsonList(space.goalIds.toList())).put("planIds", JsonList(space.planIds.toList()))
    .put("snapshots", list(space.snapshots) { plan ->
        JsonObject().put("day", plan.day).put("salary", plan.salary).put("expenses", plan.expenses)
            .put("savings", plan.savings).put("cma", plan.cma)
    })

private fun space(entry: JsonObject) = CustomSpace(
    id = entry.string("id"), title = entry.string("title"), goalIds = entry.ids("goalIds"), planIds = entry.ids("planIds"),
    snapshots = entry.list("snapshots").objects().map { plan ->
        PlanSnapshot(day = plan.long("day"), salary = plan.long("salary"), expenses = plan.long("expenses"),
            savings = plan.longOrNull("savings"), cma = plan.longOrNull("cma"))
    },
)

private fun json(item: Holding) = JsonObject().put("id", item.id).put("kind", item.kind.name).put("name", item.name)
    .put("history", months(item.history)).put("checkedDay", item.checkedDay)
    .put("maturity", item.maturity).put("remind", item.remind)

private fun holding(entry: JsonObject) = Holding(
    id = entry.string("id"), kind = AssetKind.valueOf(entry.string("kind")), name = entry.string("name"),
    history = entry.months("history"), checkedDay = entry.long("checkedDay"),
    maturity = entry.longOrNull("maturity"), remind = entry.boolean("remind"),
)
