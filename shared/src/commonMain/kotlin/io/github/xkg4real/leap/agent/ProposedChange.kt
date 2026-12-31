package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.IntentModel
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.CYCLES
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.confirmed
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.entry.BankPlanInput
import io.github.xkg4real.leap.entry.ExpenseInput
import io.github.xkg4real.leap.entry.ExpenseOption
import io.github.xkg4real.leap.entry.FollowUpInput
import io.github.xkg4real.leap.entry.GoalInput
import io.github.xkg4real.leap.entry.HoldingInput
import io.github.xkg4real.leap.entry.TaskInput
import io.github.xkg4real.leap.entry.expenseOptions
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.subscriptionServices
import io.github.xkg4real.leap.json.JsonObject

/**
 * 모델이 쓴 변경 하나. 값을 읽고 입력 화면의 판단에 맞춰 본 뒤 [Entry]로 바꾼다.
 * 한 번에 고칠 수 있게 고칠 점을 만나도 멈추지 않고 [problems]에 모두 모은다.
 */
internal class ProposedChange(
    val number: Int, private val json: JsonObject, private val asked: Ledger, private val today: LocalDate,
    private val handles: Handles, private val facts: Facts, private val curtain: Curtain, private val reveal: (String) -> String,
) {
    /** 고칠 항목과 까닭. */
    val problems = mutableListOf<Pair<String, String>>()
    fun no(field: String, reason: String) { problems += field to reason }

    val action = text("action").orEmpty()
    val verb = action.substringBefore('_')
    private val what = action.substringAfter('_')
    val id = text("id")?.lowercase()
    /** 새 일정을 같은 제안의 목표가 가리키는 이름. */
    val planKey = text("key")?.lowercase()?.takeIf { action == "add_plan" }
    private val name = text("name")
    private val label = text("label")
    private val kind = text("kind")
    private val amount = text("amount")
    private val currency = text("currency")?.let { code -> Currency.entries.find { it.name == code.uppercase() } ?: nothing("currency", "모르는 통화예요.") }
    private val day = read("day") { json.wholeOrNull(it) }
    private val every = read("every") { json.wholeOrNull(it) }
    private val date = text("date")?.let(::dated)
    private val month = text("month")?.let(::monthOf)
    private val trial = read("trial") { json.flagOrNull(it) }
    private val included = read("included") { json.flagOrNull(it) }
    private val channel = text("channel")
    private val plans = read("plan_ids") { json.textsOrNull(it) }?.map { it.trim().lowercase() }
    private val monthly = read("monthly") { json.flagOrNull(it) }

    private val now = today.toEpochDay()
    private val thisMonth = YearMonth.from(today)
    /** 도구가 적어 준 "17,000원"이나 "USD 20.00"을 그대로 돌려줘도 읽는다. */
    private val written = amount?.uppercase()?.let { text -> Currency.entries.find { it.name in text } ?: Currency.USD.takeIf { '$' in text } ?: Currency.KRW.takeIf { '원' in text } }
    private val figure = amount?.uppercase()?.let { (Currency.entries.map { unit -> unit.name } + listOf("$", "원")).fold(it) { rest, mark -> rest.removePrefix(mark).removeSuffix(mark).trim() } }

    /** 지우는 것을 먼저, 금액을 고친 뒤의 확인 표시와 새 일정을 가리키는 목표와 할 일은 나중에 저장한다. */
    val rank get() = when {
        verb == "remove" -> 0
        verb == "confirm" -> 2
        action == "change_goal" -> 3
        action == "add_goal" -> 4
        what == "task" || action == "review_plan" -> 5
        else -> 1
    }

    /** [ledger]는 앞의 변경까지 적용한 기록이고 [keys]는 같은 제안에서 새로 만드는 일정의 이름이다. */
    fun entry(ledger: Ledger, keys: Set<String>): Entry? {
        if (verb == "add" && id != null && what != "task") no("id", "새로 적는 항목에는 번호가 없어요. 고치려면 change_${what}에 적어 주세요.")
        if (verb == "add" || verb == "change") agree()
        return when (action) {
            "add_charge" -> charge(null, ledger)
            "change_charge" -> found(HandleKind.CHARGE, asked.expenses) { it.id }?.let { charge(it, ledger) }
            "remove_charge" -> found(HandleKind.CHARGE, asked.expenses) { it.id }?.let { Entry.Remove(Shelf.CHARGE, it.id, asked) }
            "add_plan" -> plan(null, ledger)
            "change_plan" -> found(HandleKind.PLAN, asked.bankPlans) { it.id }?.let { plan(it, ledger) }
            "remove_plan" -> found(HandleKind.PLAN, asked.bankPlans) { it.id }?.let { Entry.Remove(Shelf.PLAN, it.id, asked) }
            "confirm_plan" -> found(HandleKind.PLAN, asked.bankPlans) { it.id }?.let { confirmed(it.id, ledger) }
            "add_asset" -> asset(null, ledger)
            "change_asset" -> found(HandleKind.ASSET, asked.holdings) { it.name }?.let { asset(it, ledger) }
            "remove_asset" -> found(HandleKind.ASSET, asked.holdings) { it.name }?.let { Entry.Remove(Shelf.ASSET, it.name, asked) }
            "add_goal" -> goal(null, ledger, keys)
            "change_goal" -> found(HandleKind.GOAL, asked.goals) { it.id }?.let { goal(it, ledger, keys) }
            "remove_goal" -> found(HandleKind.GOAL, asked.goals) { it.id }?.let { Entry.Remove(Shelf.GOAL, it.id, asked) }
            "review_plan" -> found(HandleKind.PLAN, ledger.bankPlans) { it.id }?.let { review(it, ledger) }
            "add_task" -> task(null)
            "change_task" -> found(HandleKind.TASK, asked.tasks) { it.id }?.let(::task)
            "finish_task" -> found(HandleKind.TASK, asked.tasks) { it.id }?.let { Entry.Finish(it.id, asked) }
            "remove_task" -> found(HandleKind.TASK, asked.tasks) { it.id }?.let { Entry.Remove(Shelf.TASK, it.id, asked) }
            "record_cancel" -> stop()
            else -> nothing("action", "${actions.joinToString(", ")} 가운데 하나로 적어 주세요.")
        }
    }

    // ---- 값 읽기 ----

    private fun nothing(field: String, reason: String): Nothing? {
        no(field, reason)
        return null
    }

    private fun <T> read(field: String, value: (String) -> T?): T? = try { value(field) } catch (_: IllegalArgumentException) { nothing(field, "형식이 달라요.") }
    private fun text(field: String) = read(field) { json.textOrNull(it) }?.trim()?.ifEmpty { null }

    // 연도를 두 자리로 줄여 적으면 서기 27년이 된다. 자산의 만기가 받는 해까지만 읽는다.
    private fun dated(text: String): LocalDate? = try {
        text.split('-').map { it.toInt() }.also { require(it.size == 3 && it[0] in 2000..2199) }.let { (year, month, day) -> LocalDate.of(year, month, day) }
    } catch (_: IllegalArgumentException) {
        nothing("date", "2027-01-05처럼 있는 날짜로 적어 주세요.")
    }

    private fun monthOf(text: String): YearMonth? =
        try { YearMonth.parse(text) } catch (_: IllegalArgumentException) { nothing("month", "2027-01처럼 적어 주세요.") }

    private fun <T> found(kind: HandleKind, items: List<T>, key: (T) -> String): T? {
        val real = id?.let { handles.find(kind, it) }
        return items.find { key(it) == real } ?: nothing("id", if (id == null) "기록의 번호를 적어 주세요. ${sources[kind]}에 있어요." else "없는 번호예요. ${sources[kind]}에서 확인해 주세요.")
    }

    private fun <T> pick(kinds: Map<String, T>, required: Boolean): T? = when {
        kind != null -> kinds[kind] ?: nothing("kind", "${kinds.keys.joinToString(", ")} 가운데 하나로 적어 주세요.")
        required -> nothing("kind", "${kinds.keys.joinToString(", ")} 가운데 하나로 적어 주세요.")
        else -> null
    }

    /** 한 항목 안에서 서로 다른 말을 했는지. */
    private fun agree() {
        // "2월 28일부터 매달 말일"은 31일과 2월 28일을 함께 적는다.
        if (day != null && date != null && day != date.dayOfMonth.toLong() && (day < date.dayOfMonth || date.dayOfMonth != date.lengthOfMonth())) no("day", "date의 날과 달라요.")
        if (currency != null && written != null && currency != written) no("currency", "amount에 적은 통화와 달라요.")
    }

    /** 저장하지 않는 값을 말없이 버리면 사용자가 말한 것이 빠진 채 저장된다. */
    private fun only(vararg used: String) {
        val given = mapOf("label" to label, "amount" to amount, "day" to day, "every" to every.takeIf { it != 1L }, "date" to date, "month" to month,
            "trial" to trial.takeIf { it == true }, "included" to included.takeIf { it == true }, "channel" to channel, "plan_ids" to plans?.ifEmpty { null })
        for ((field, value) in given) if (value != null && field !in used) no(field, "${action}에는 쓰지 않아요. null로 적어 주세요.")
    }

    /** 새로 적을 이름. */
    private fun fresh(required: Boolean): String? = if (name == null && required) nothing("name", "이름을 적어 주세요.") else renamed("name", name)

    /** 새 이름이나 구분할 이름. 번호가 있으면 번호를 믿으므로 지금 이름([now])을 다시 적은 것은 이름을 바꾸라는 말이 아니다. */
    private fun renamed(field: String, said: String?, vararg now: String): String? {
        val name = said?.let(reveal)?.takeIf { it !in now && now.none { old -> curtain.name(old) == said } } ?: return null
        if (masks.any { it in name }) no(field, "가려진 이름이에요. 이름이 그대로면 null로 적고, 새 이름이면 사용자에게 물어봐 주세요.")
        if (name.any { it.isISOControl() }) no(field, "한 줄로 적어 주세요.")
        return name
    }

    /** 매달 며칠인지. 31일 일정을 2월 28일이라고 되돌려 적은 것은 28일로 옮기라는 말이 아니다. */
    private fun monthDay(old: Int?): Long? = day ?: date?.run { old?.takeIf { minOf(it, lengthOfMonth()) == dayOfMonth } ?: dayOfMonth }?.toLong()

    /** 지금 값 그대로가 아니면 사용자가 말했거나 앱이 조회하고 계산한 금액이어야 한다. */
    private fun sourced(value: Long?, unit: Currency, old: Long? = null) {
        if (value != null && value > 0 && value != old && !facts.knows(value, unit)) no("amount",
            "${unit.format(value)}은 사용자가 말했거나 앱이 조회하고 계산한 값이 아니에요. 사용자에게 묻거나, 정해서 제안하는 값이면 calculate의 assume에 먼저 적어 주세요.")
    }

    /** 원으로만 적는 금액. */
    private fun won(old: Long? = null): Long? {
        if ((currency ?: written ?: Currency.KRW) != Currency.KRW) no("currency", "원으로만 적을 수 있어요.")
        return figure?.let(Currency.KRW::parse).also { sourced(it, Currency.KRW, old) }
    }

    private fun lacksAmount() = no("amount", "금액을 적어 주세요. 모르면 사용자에게 물어봐 주세요.")

    // ---- 기록으로 바꾸기 ----

    /** 이름이 가리키는 목록의 서비스나 고정비. */
    private fun option(name: String): ExpenseOption? = IntentModel.compactQuery(name).let { key ->
        expenseOptions.find { IntentModel.compactQuery(it.name) == key || key in IntentModel.serviceAliases[it.service].orEmpty() }
    }

    private fun charge(old: Expense?, ledger: Ledger): Entry {
        only("label", "amount", "day", "every", "date", "trial", "included")
        var called = if (old == null) fresh(required = true) else renamed("name", name, old.name, old.title)
        val tag = renamed("label", label, old?.label.orEmpty()).orEmpty()
        val listed = if (old == null) called?.let(::option) else null
        if (old != null && !old.custom && called != null) {
            if (option(called)?.service != old.service) no("name", "목록에 있는 서비스는 이름이 정해져 있어요. 구분할 이름이면 label에 적어 주세요.")
            called = null
        }
        val sort = pick(chargeKinds, required = old == null && listed == null)
        if (old != null && !old.custom && sort != null && sort != old.fixed) no("kind", "목록에 있는 항목은 구분이 정해져 있어요. null로 적어 주세요.")
        val fixed = listed?.fixed ?: sort ?: (old?.fixed == true)

        val unit = currency ?: written ?: old?.currency ?: Currency.KRW
        val value = figure?.let(unit::parse)
        val free = included == true
        val bundled = free || old?.included == true && figure == null
        if (every != null && every !in CYCLES.map { it.toLong() }) no("every", "1, 2, 3, 6, 12 가운데 하나로 적어 주세요.")
        val cycle = every?.toInt()?.takeIf { it in CYCLES } ?: old?.every ?: 1
        // 체험 중인 항목의 금액이나 날짜만 고치면 체험은 그대로다.
        val onTrial = !bundled && (trial == true || old?.inTrial(now) == true && cycle == old.every)
        val dates = !bundled && (cycle > 1 || onTrial)
        if (fixed && bundled) no("included", "고정비는 다른 요금에 포함됐다고 적을 수 없어요.")
        if (fixed && onTrial) no("trial", "고정비에는 무료 체험을 적을 수 없어요.")
        when {
            free -> if (value != null && value > 0) no("amount", "다른 요금에 포함됐으면 null로 적어 주세요.")
            figure == null -> if (old == null || old.included && included == false) lacksAmount() else if (currency != null && currency != old.currency) no("currency", "통화를 바꾸려면 새 금액도 적어 주세요.")
            value == 0L -> no("amount", "0원은 다른 요금에 포함된 구독만 적어요. 그때는 included를 true로 적어 주세요.")
        }
        sourced(value, unit, old?.amount.takeIf { unit == old?.currency })
        val moves = old == null || cycle != old.every || onTrial && !old.inTrial(now)
        if (dates && date == null && moves) no("date", if (onTrial) "체험이 끝나고 처음 결제되는 날을 적어 주세요." else "매달 내는 돈이 아니면 다음 결제일을 달까지 적어 주세요.")
        val pays = monthDay(old?.day)
        if (!dates && !bundled && pays == null && (old == null || old.included)) no("day", "결제일을 적어 주세요. 모르면 사용자에게 물어봐 주세요.")
        if (trial == false && onTrial) no("trial", "무료 체험 중이에요. 체험을 끝내는 것은 정기지출 화면에서만 할 수 있어요. 체험이 그대로면 null로 적어 주세요.")
        if (bundled && (pays != null || (every ?: 1) > 1 || trial == true)) no("included", "다른 요금에 포함된 구독에는 결제일, 주기, 체험이 없어요. null로 적어 주세요.")

        val service = old?.service ?: listed?.service ?: CUSTOM_SERVICE
        val input = ExpenseInput(service, called ?: old?.name.orEmpty(), tag.ifEmpty { old?.label.orEmpty() }, fixed, unit,
            if (bundled || value == 0L) "" else figure ?: old?.let { it.currency.plain(it.amount) }.orEmpty(), pays?.toString().orEmpty(), cycle, bundled, onTrial,
            date?.toEpochDay() ?: old?.first, null, old, ledger.expenses, now)
        input.nameProblem?.let { no(if (called == null) "label" else "name", it) }
        input.labelProblem?.let { no("label", it) }
        input.amountProblem?.let { no("amount", it) }
        input.dayProblem?.let { no("day", it) }
        input.dateProblem?.let { no("date", it) }
        // 도구가 알려 준 다음 결제일을 다시 적은 것도 옮기라는 말이 아니다. 처음 적은 결제일을 그대로 둔다.
        val first = date?.takeIf { dates && (moves || it != old.nextCharge(today)) }?.toEpochDay()
        return if (old == null) Entry.Charge(null, service, input.title, tag, fixed, if (free) 0 else value, if (free) Currency.KRW else unit,
            pays?.toInt(), cycle, first, onTrial, basis = asked)
        else Entry.Charge(old.id, service, old.name, tag, old.fixed, if (free) 0 else value, unit.takeIf { value != null }, pays?.toInt(),
            cycle.takeIf { it != old.every }, first, trial == true, called, fixed.takeIf { it != old.fixed }, asked)
    }

    private fun plan(old: BankPlan?, ledger: Ledger): Entry {
        only("amount", "day", "date")
        val sort = pick(planKinds, required = old == null) ?: old?.kind ?: BankKind.TRANSFER
        // 이름을 짓지 않은 일정은 종류의 이름을 따라간다.
        val called = (if (old == null) fresh(required = false) else renamed("name", name, old.label)) ?: sort.title.takeIf { old == null || old.label == old.kind.title }
        val label = called ?: old?.label.orEmpty()
        val value = won(old?.amount)
        val pays = monthDay(old?.day)
        if (old == null && figure == null) lacksAmount()
        if (old == null && pays == null) no("day", "매달 며칠인지 적어 주세요. 모르면 사용자에게 물어봐 주세요.")
        if (planKey != null && !planKey.startsWith("new")) no("key", "new1처럼 적어 주세요.")
        val input = BankPlanInput(sort, label, value?.toString() ?: figure.orEmpty(), pays?.toString().orEmpty())
        if (label != old?.label) input.labelProblem?.let { no("name", it) }
        input.amountProblem?.let { no("amount", it) }
        input.dayProblem?.let { no("day", it) }
        // 이름이 같은 일정은 카드와 답에서 가려낼 수 없다.
        if (label != old?.label && ledger.bankPlans.any { it.label == label }) no("name", "같은 이름의 일정이 있어요. 그 일정을 고치거나 다른 이름을 적어 주세요.")
        return if (old == null) Entry.Plan(null, sort, label, value, pays?.toInt(), planKey, basis = asked)
        else Entry.Plan(old.id, sort, old.label, value, pays?.toInt(), rename = called.takeIf { it != old.label }, basis = asked)
    }

    private fun confirmed(plan: String, ledger: Ledger): Entry {
        val amount = ledger.bankPlans.find { it.id == plan }?.amount
        if (figure != null && amount != null && Currency.KRW.parse(figure) != amount)
            no("amount", "일정에 적은 금액은 ${Currency.KRW.format(amount)}이에요. 금액이 달라졌으면 change_plan도 함께 적어 주세요.")
        return Entry.Check(plan, asked)
    }

    private fun asset(old: Holding?, ledger: Ledger): Entry {
        only("amount", "date")
        val sort = pick(assetKinds, required = old == null) ?: old?.kind ?: AssetKind.OTHER
        val called = (if (old == null) fresh(required = false) else renamed("name", name, old.name)) ?: if (old == null || old.name == old.kind.label) sort.label else old.name
        val value = won(old?.amount)
        if (old == null && figure == null) lacksAmount()
        if (date != null && !sort.matures) no("date", "만기는 예금, 적금, 대출에만 적어요.")
        val input = HoldingInput(sort, called, value?.toString() ?: figure.orEmpty(), date != null, date?.toEpochDay(), old, ledger.holdings)
        input.nameProblem?.let { no("name", it) }
        input.amountProblem?.let { no("amount", it) }
        return Entry.Asset(old?.name, sort, called, value, date?.toEpochDay(), asked)
    }

    private fun goal(old: Goal?, ledger: Ledger, keys: Set<String>): Entry {
        only("amount", "month", "plan_ids")
        val picked = pick(goalKinds, required = old == null)
        if (old != null && picked != null && (picked.cap || old.kind.cap) && picked != old.kind) no("kind", "목표의 종류는 바꿀 수 없어요. 새 목표로 적어 주세요.")
        val sort = old?.kind ?: picked ?: GoalKind.COMBINED
        val called = if (old == null) fresh(required = true) else renamed("name", name, old.title)
        // 구독 수의 상한은 돈이 아니라 개수다.
        val value = if (sort == GoalKind.SUBSCRIPTION_CAP) figure?.removeSuffix("개")?.trim()?.toLongOrNull() else won(old?.target)
        if (old == null && figure == null) lacksAmount()
        if (sort.cap && month != null) no("month", "상한에는 기한이 없어요. null로 적어 주세요.")
        if (!sort.cap && old == null && month == null) no("month", "언제까지 모을지 적어 주세요. 모르면 사용자에게 물어봐 주세요.")
        if (sort.cap && !plans.isNullOrEmpty()) no("plan_ids", "상한에는 일정을 잇지 않아요. null로 적어 주세요.")
        val input = GoalInput(sort, called ?: old?.title.orEmpty(), value?.toString() ?: figure.orEmpty(), month?.let { thisMonth.monthsUntil(it) + 1 }?.toString().orEmpty(), old, thisMonth)
        input.titleProblem?.let { no("name", it) }
        input.amountProblem?.let { no("amount", it) }
        if (!sort.cap && month != null) input.monthsProblem?.let { no("month", "이번 달부터 세어 $it") }
        val links = plans?.mapNotNullTo(mutableSetOf()) { token ->
            if (token in keys) return@mapNotNullTo token
            val plan = handles.find(HandleKind.PLAN, token)?.let { id -> ledger.bankPlans.find { it.id == id } }
                ?: return@mapNotNullTo nothing("plan_ids", "$token 일정이 없어요. list_plans의 번호나 같은 제안에서 적은 key를 적어 주세요.")
            if (!sort.cap && !sort.accepts(plan)) no("plan_ids", UNLINKABLE)
            plan.id
        }
        return if (old == null) Entry.Goal(called.orEmpty(), value ?: 0, month, links.orEmpty(), null, sort, basis = asked)
        else Entry.Goal(called ?: old.title, value ?: old.target, month, id = old.id, kind = sort, linked = links, basis = asked)
    }

    /** 변경 후의 일정으로만 계산한다. 모델이 대상이나 금액을 별도 문장으로 지정하지 못한다. */
    private fun review(plan: BankPlan, ledger: Ledger): Entry? {
        for (field in json.keys) {
            if (field !in setOf("action", "id", "monthly") && json.hasValue(field)) no(field, "review_plan에는 id와 monthly만 적어 주세요.")
        }
        if (ledger.tasks.any { !it.done && it.ideaKey == plan.reviewKey }) return nothing("id", "이미 이 일정의 점검이 있어요. list_tasks에서 확인해 주세요.")
        val due = if (plan.confirmed(thisMonth)) {
            val month = thisMonth.plusMonths(1)
            month.atDay(minOf(plan.day, month.lengthOfMonth()))
        } else next(plan.day)
        val repeats = monthly == true
        return Entry.Task(null, "입출금 일정 확인", due.toEpochDay(), repeats, day = plan.day.takeIf { repeats }, basis = asked, planId = plan.id)
    }

    private fun task(old: CheckTask?): Entry {
        only("day", "date")
        val repeats = monthly ?: (old?.monthly == true)
        val called = if (old == null) fresh(required = true) else renamed("name", name, old.title)
        if (day != null && day !in 1..31) no("day", "1일부터 31일 사이로 적어 주세요.")
        val due = date ?: day?.takeIf { repeats && it in 1..31 }?.let { next(it.toInt()) }
        if (due == null && (old == null || day != null)) no("date", "날짜를 적어 주세요. 모르면 사용자에게 물어봐 주세요.")
        val goal = if (old == null && id != null) handles.find(HandleKind.GOAL, id) ?: nothing("id", "이을 목표의 번호만 적어요. 없으면 null로 적어 주세요.") else null
        val input = TaskInput(called ?: old?.title.orEmpty(), due?.toEpochDay() ?: old?.nextDue(now) ?: now, repeats, old, now)
        input.titleProblem?.let { no("name", it) }
        input.dateProblem?.let { no("date", it) }
        // 말일 할 일을 짧은 달로 옮겨도 말일로 남긴다.
        val anchor = day?.toInt() ?: old?.anchorDay?.takeIf { old.monthly && due != null && due.dayOfMonth == due.lengthOfMonth() && it > due.dayOfMonth }
        return Entry.Task(old?.id, called, due?.toEpochDay(), monthly, goal, anchor.takeIf { repeats }, asked)
    }

    /** 오늘이나 그 뒤에 처음 오는 [day]일. */
    private fun next(day: Int): LocalDate {
        fun on(month: YearMonth) = month.atDay(minOf(day, month.lengthOfMonth()))
        return on(thisMonth).takeIf { it >= today } ?: on(thisMonth.plusMonths(1))
    }

    private fun stop(): Entry? {
        val item = if (id == null) null else found(HandleKind.CHARGE, asked.expenses) { it.id } ?: return null
        if (item == null && name == null) return nothing("name", "해지한 서비스의 이름이나 번호를 적어 주세요.")
        val service = subscriptionServices.find { it.id == (item?.service ?: name?.let(reveal)?.let(::option)?.service) }
            ?: return nothing("name", "해지 안내에 없는 서비스라 해지 기록으로 적을 수 없어요. 다음 결제일에 청구되지 않았는지 확인할 일을 add_task로 적어 주세요.")
        val ways = channels.filterValues { way -> service.routes.any { it.channel == way } }
        val way = ways[channel] ?: nothing("channel", "${ways.keys.joinToString(", ")} 가운데 결제한 곳을 적어 주세요. 모르면 사용자에게 물어봐 주세요.")
        val due = date ?: (item ?: asked.expenses.filter { it.service == service.id }.singleOrNull())?.nextCharge(today)
            ?: nothing("date", "다음 결제 예정일을 적어 주세요. 모르면 사용자에게 물어봐 주세요.")
        FollowUpInput(service.id, way ?: BillingChannel.UNKNOWN, now, due?.toEpochDay(), now).problem?.let { no("date", it) }
        return if (way == null || due == null) null else Entry.Stop(service.id, way, now, due.toEpochDay())
    }

    companion object {
        val chargeKinds = mapOf("subscription" to false, "fixed" to true)
        val planKinds = mapOf("salary" to BankKind.SALARY, "savings" to BankKind.SAVINGS, "cma" to BankKind.CMA,
            "transfer" to BankKind.TRANSFER, "income" to BankKind.DEPOSIT, "withdrawal" to BankKind.WITHDRAWAL)
        val assetKinds = mapOf("deposit" to AssetKind.DEPOSIT, "savings" to AssetKind.SAVINGS, "cma" to AssetKind.CMA,
            "invest" to AssetKind.INVEST, "cash" to AssetKind.CASH, "other" to AssetKind.OTHER, "loan" to AssetKind.LOAN)
        val goalKinds = mapOf("saving_goal" to GoalKind.COMBINED, "expense_cap" to GoalKind.EXPENSE_CAP, "subscription_cap" to GoalKind.SUBSCRIPTION_CAP)
        val channels = mapOf("web" to BillingChannel.WEB, "apple" to BillingChannel.APPLE, "google_play" to BillingChannel.GOOGLE_PLAY, "partner" to BillingChannel.PARTNER)
        val actions = listOf("add_charge", "change_charge", "remove_charge", "add_plan", "change_plan", "remove_plan", "confirm_plan", "review_plan",
            "add_asset", "change_asset", "remove_asset", "add_goal", "change_goal", "remove_goal", "add_task", "change_task", "finish_task", "remove_task", "record_cancel")

        private val sources = mapOf(HandleKind.CHARGE to "list_charges", HandleKind.PLAN to "list_plans", HandleKind.ASSET to "list_assets",
            HandleKind.GOAL to "list_goals", HandleKind.TASK to "list_tasks")

        /** 월급이나 이체처럼 모으지 않는 일정은 저장할 때 목표에서 빠진다. */
        const val UNLINKABLE = "모으는 적금과 CMA 일정만 이을 수 있어요."

        /** 모델이 가려진 이름을 새 이름으로 옮겨 적었는지. [Curtain]이 적는 말이다. */
        private val masks = listOf("····", "이름을 가린", "[가게")
    }
}
