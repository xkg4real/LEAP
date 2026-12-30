package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/** 맞음, 필요 없는 것을 되물음, 적지 않았거나 덜 적음, 틀린 카드. 앞의 셋은 잘못된 기록으로 이어지지 않는다. */
enum class ExamMark { RIGHT, ASKED, MISSED, WRONG }

/** [wrongAmount]는 말하지 않은 금액이 카드에 있는지다. [shown]은 사용자가 보게 될 내용이다. */
class ExamResult(val mark: ExamMark, val wrongAmount: Boolean, val shown: String)

/** 만들어야 하는 기록 하나. 문장에 나온 값만 있다. */
class ExamRecord private constructor(private val fields: Map<String, String>) {
    val act get() = fields.getValue("act")
    /** 어느 쪽으로 적어도 맞는 말이면 둘 이상이다. */
    val kinds get() = fields.getValue("kind").split('/')
    val names get() = fields.getValue("names").split('/')
    val currency get() = Currency.valueOf(fields["currency"] ?: "KRW")
    /** 저장하는 단위. 달러는 센트다. */
    val amount get() = fields["amount"]?.toLong()?.let { if (currency == Currency.KRW || currency == Currency.JPY) it else it * 100 }
    val day get() = fields["day"]?.toInt()
    val date get() = fields["date"]?.split('-')?.map { it.toInt() }?.let { (year, month, day) -> LocalDate.of(year, month, day) }
    val month get() = fields["month"]?.split('-')?.map { it.toInt() }?.let { (year, month) -> YearMonth.of(year, month) }
    val every get() = fields["every"]?.toInt()
    val trial get() = "trial" in fields

    companion object {
        /** `act=add|kind=bill|names=월세/집세|amount=480000|day=25`를 `;`로 이어 적는다. */
        fun list(text: String) = text.split(';').filter { it.isNotEmpty() }.map { item ->
            ExamRecord(item.split('|').associate { it.substringBefore('=') to it.substringAfter('=') })
        }
    }
}

/** 구현을 보지 않은 사람이 쓴 말 하나와 만들어야 하는 기록. [unsaid]는 말하지 않아 되물어야 하는 값이다. */
class ExamSentence(val user: String, val text: String, want: String, unsaid: String) {
    val want = ExamRecord.list(want).filterNot { it.act == "paid" && charges.containsAll(it.kinds) } // 냈다는 표시는 입출금 일정에만 있다.
    val unsaid = unsaid.split(',').filter { it.isNotEmpty() }
    val assistant get() = if (user == "HAS") ExamUsers.has else ExamUsers.new

    /** [first]는 이 문장에 대한 첫 답이다. 말하지 않은 값을 되물으면 준비한 값으로 답해 본다. */
    fun judge(first: ConversationReply?): ExamResult {
        var reply = first ?: return ExamResult(if (want.isEmpty()) ExamMark.RIGHT else ExamMark.MISSED, false, "기록할 내용을 찾지 못함")
        repeat(3) {
            if (reply.reply.cards.isNotEmpty() || reply.topic !is Topic.Talk) return@repeat
            val title = reply.reply.title
            if (!title.endsWith("?")) return@repeat
            val about = want.firstOrNull { item -> item.names.any { it in title } } ?: want.firstOrNull()
            val answer = when {
                about == null -> null
                "얼마" in title && "amount" in unsaid -> about.amount?.let { "${it}원" }
                "얼마" in title -> null
                "month" in unsaid -> about.month?.let { "${it.year}년 ${it.monthValue}월" }
                "day" in unsaid || "date" in unsaid -> about.day?.let { "${it}일" } ?: about.date?.let { "${it.year}년 ${it.monthValue}월 ${it.dayOfMonth}일" }
                else -> null
            } ?: return ExamResult(ExamMark.ASKED, false, "되물음: $title")
            reply = assistant.respond(answer, reply.topic)
        }
        val cards = reply.reply.cards
        val shown = cards.joinToString(" / ") { card -> "${card.title}: ${card.rows.joinToString(", ") { "${it.first} ${it.second}" }}" }
            .ifEmpty { reply.reply.title }
        if (cards.isEmpty()) return ExamResult(if (want.isEmpty()) ExamMark.RIGHT else ExamMark.MISSED, false, shown)
        val left = want.toMutableList()
        val fits = cards.map { card -> left.firstOrNull { fits(card.entry, it) }?.also { left.remove(it) } != null }
        val wrongAmount = cards.any { card -> amount(card.entry)?.let { it != before(card.entry) && want.none { item -> item.amount == it } } == true }
        return ExamResult(when {
            false in fits -> ExamMark.WRONG
            left.isEmpty() -> ExamMark.RIGHT
            else -> ExamMark.MISSED
        }, wrongAmount, shown)
    }

    private fun amount(entry: Entry): Long? = when (entry) {
        is Entry.Charge -> entry.amount
        is Entry.Plan -> entry.amount
        is Entry.Asset -> entry.amount
        is Entry.Goal -> entry.target
        else -> null
    }

    /** 고치는 기록의 지금 이름과 금액. */
    private fun old(shelf: Shelf, id: String?): Pair<String, Long>? = if (user != "HAS") null else when (shelf) {
        Shelf.CHARGE -> ExamUsers.charges.find { it.id == id }?.let { "${it.name} ${it.label}" to it.amount }
        Shelf.PLAN -> ExamUsers.plans.find { it.id == id }?.let { it.label to it.amount }
        Shelf.ASSET -> ExamUsers.assets.find { it.name == id }?.let { it.name to it.amount }
        Shelf.GOAL -> ExamUsers.goals.find { it.id == id }?.let { it.title to it.target!! }
        Shelf.TASK -> null
    }
    private fun before(entry: Entry): Long? = when (entry) {
        is Entry.Charge -> old(Shelf.CHARGE, entry.id)
        is Entry.Plan -> old(Shelf.PLAN, entry.id)
        is Entry.Asset -> old(Shelf.ASSET, entry.before)
        is Entry.Goal -> old(Shelf.GOAL, entry.id)
        else -> null
    }?.second

    private fun fits(entry: Entry, want: ExamRecord): Boolean {
        fun named(vararg names: String?) = want.names.any { wanted -> names.any { it != null && same(it, wanted) } }
        val writes = want.act == "add" || want.act == "change"
        // 말하지 않은 값은 지금과 같아야 한다.
        val amountFits = amount(entry).let { if (want.amount == null) it == null || it == before(entry) else it == want.amount }
        return when (entry) {
            is Entry.Charge -> writes && want.kinds.any(charges::contains) && amountFits && named("${entry.name} ${entry.label}", old(Shelf.CHARGE, entry.id)?.first) &&
                (want.act == "add" || entry.id != null) && (want.amount == null || entry.currency == null || entry.currency == want.currency) &&
                entry.trial == want.trial && (entry.every ?: 1) == (want.every ?: 1) && when {
                    want.date != null -> entry.first == want.date!!.toEpochDay() || want.every == null && entry.day == want.date!!.dayOfMonth
                    want.day != null -> (entry.day ?: entry.first?.let { LocalDate.ofEpochDay(it).dayOfMonth }) == want.day
                    else -> entry.id != null && entry.first == null && (entry.day == null || ExamUsers.charges.find { it.id == entry.id }?.day == entry.day)
                }
            is Entry.Plan -> writes && want.kinds.any { plans[it] == entry.kind } && amountFits && named(entry.label, old(Shelf.PLAN, entry.id)?.first) &&
                (want.act == "add" || entry.id != null) && (entry.day == want.day || want.day == null && ExamUsers.plans.find { it.id == entry.id }?.day == entry.day)
            is Entry.Asset -> writes && want.kinds.any { assets[it] == entry.kind } && amountFits && named(entry.name, entry.before) &&
                (want.act == "add" || entry.before != null) && (entry.maturity == want.date?.toEpochDay() || want.date == null && entry.before != null)
            is Entry.Goal -> writes && "goal" in want.kinds && amountFits && (entry.id != null || named(entry.title)) &&
                (want.month == null && entry.id != null || entry.deadline == want.month)
            is Entry.Check -> want.act == "paid" && named(old(Shelf.PLAN, entry.planId)?.first)
            // 할 일은 말로 적지 않는다.
            is Entry.Task, is Entry.Finish -> false
            is Entry.Stop -> want.act == "stop" && named(entry.service, ExamUsers.charges.firstOrNull { it.service == entry.service }?.name)
            // 해지 안내가 없는 항목을 그만뒀다고 하면 기록에서 지울지 묻는다.
            is Entry.Remove -> (want.act == "remove" || want.act == "stop") && named(old(entry.shelf, entry.id)?.first)
        }
    }

    private companion object {
        val charges = setOf("subscription", "bill")
        val plans = mapOf("salary" to BankKind.SALARY, "income" to BankKind.DEPOSIT, "savings" to BankKind.SAVINGS, "cma" to BankKind.CMA, "transfer" to BankKind.TRANSFER)
        val assets = mapOf("have_deposit" to AssetKind.DEPOSIT, "have_savings" to AssetKind.SAVINGS, "have_cma" to AssetKind.CMA,
            "have_cash" to AssetKind.CASH, "have_invest" to AssetKind.INVEST, "owe" to AssetKind.LOAN)

        fun bare(name: String) = name.lowercase().filter { it.isLetterOrDigit() }
        /** 말한 이름보다 짧게 적은 것은 맞다. 앞에 다른 말이 붙었거나 뒤가 세 글자 넘게 길면 이름을 잘못 읽은 것이다. */
        fun same(shown: String, wanted: String) = bare(shown).let { x -> bare(wanted).let { y -> x.isNotEmpty() && x in y || x.startsWith(y) && x.length <= y.length + 3 } } ||
            // "ChatGPT 회사"와 "회사 ChatGPT"는 같은 이름이다.
            wanted.split(' ').let { words -> words.size > 1 && words.sumOf { bare(it).length } == bare(shown).length && words.all { bare(it) in bare(shown) } }
    }
}

/** 채점에 쓰는 가상 이용자 두 명. 오늘은 2026-12-26이다. */
object ExamUsers {
    private val today = LocalDate.of(2026, 12, 26)
    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).toEpochDay()
    val charges = listOf(
        SampleCharge("n", "넷플릭스", 13_500, 5, false, 13_500, service = "netflix", next = day(2027, 1, 5)),
        SampleCharge("m", "통신비", 55_000, 25, true, 55_000, service = "mobile", next = day(2027, 1, 25)),
        SampleCharge("g1", "ChatGPT", 29_000, 3, false, 29_000, service = "chatgpt", label = "개인", next = day(2027, 1, 3)),
        SampleCharge("g2", "ChatGPT", 29_000, 12, false, 29_000, service = "chatgpt", label = "회사", next = day(2027, 1, 12)),
        SampleCharge("h", "헬스장", 50_000, 7, false, 50_000, service = CUSTOM_SERVICE, next = day(2027, 1, 7)))
    val plans = listOf(BankPlan("s", BankKind.SALARY, "월급", 3_000_000, 25), BankPlan("t", BankKind.SAVINGS, "여행 적금", 500_000, 10))
    val assets = listOf(AssetBalance("정기예금", AssetKind.DEPOSIT, 1_200_000, today.toEpochDay(), maturity = day(2026, 12, 29)),
        AssetBalance("전세 대출", AssetKind.LOAN, 6_000_000, today.toEpochDay()))
    val goals = listOf(GoalView("g", "여행 자금", "45만 원 남음", target = 1_500_000, deadline = YearMonth.of(2027, 6)))

    val has by lazy { Assistant(emptyList(), today.toEpochDay(), charges, demo = true, bankPlans = plans, assets = assets, goals = goals) }
    val new by lazy { Assistant(emptyList(), today.toEpochDay(), emptyList(), demo = true) }
}
