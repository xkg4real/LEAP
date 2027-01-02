package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.IntentModel
import io.github.xkg4real.leap.assistant.money
import io.github.xkg4real.leap.assistant.requestsPlanReview
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.confirmed
import io.github.xkg4real.leap.concept.on
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.LedgerView

/** 요청한 금액 변경과 일정 점검의 범위. 모델이 틀린 값을 내도 대신 저장하거나 고쳐 쓰지 않는다. */
internal class ReviewRequest private constructor(
    private val book: LedgerView,
    private val amounts: Map<Target, Long>,
    private val reviews: Map<String, Boolean>,
    private val count: Int?,
    private val ambiguous: Boolean,
    private val priorEdits: Map<String, Entry.Plan> = emptyMap(),
    private val oldAmounts: Map<Target, Long> = emptyMap(),
) {
    private data class Target(val id: String, val plan: Boolean)

    /** 외부 모델을 쓰지 않는 앱의 확인 카드 후보. 원문과 대조한 뒤에만 돌려준다. */
    fun deviceEntries(today: LocalDate): List<Entry>? {
        if (ambiguous || reviews.isEmpty() || amounts.size + reviews.size > MAX_CHANGES) return null
        val changes = amounts.map { (target, amount) ->
            if (amount <= 0L) return null
            if (target.plan) {
                val p = book.bankPlans.singleOrNull { it.id == target.id } ?: return null
                Entry.Plan(p.id, p.kind, p.label, amount, basis = book)
            } else {
                val e = book.expenses.singleOrNull { it.id == target.id } ?: return null
                if (e.currency != Currency.KRW || e.included) return null
                Entry.Charge(e.id, e.service, e.name, e.label, e.fixed, amount, e.currency, basis = book)
            }
        }
        val current = YearMonth.from(today)
        val checks = reviews.map { (id, repeat) ->
            val plan = book.bankPlans.singleOrNull { it.id == id } ?: return null
            if (Target(id, true) !in amounts || book.tasks.any { !it.done && it.ideaKey == plan.reviewKey }) return null
            val month = if (plan.confirmed(current) || plan.on(current) < today.dayOfMonth) current.plusMonths(1) else current
            val due = month.atDay(plan.on(month)).toEpochDay()
            Entry.Task(null, "입출금 일정 확인", due, repeat, day = plan.day.takeIf { repeat }, basis = book, planId = id)
        }
        return (changes + checks).takeIf { problem(it) == null }
    }

    /** 금액 변경과 그 일정의 점검만 있는 요청. 이름·금액·점검 주기를 모델의 독립적인 해석과 대조한다. */
    fun batch(question: String, previous: Said?, handles: Handles): AmountBatch? {
        val size = amounts.size + reviews.size
        if (ambiguous || reviews.isEmpty() || size > MAX_CHANGES || count != null && size != count) return null
        if (reviews.keys.any { Target(it, true) !in amounts }) return null
        val key = IntentModel.compactQuery(question)
        val money = question.money()
        if (money.any { !it.sure || it.currency != Currency.KRW } || money.size != amounts.size + oldAmounts.size) return null
        if (!AmountBatch.onlyUpdates(key)) return null
        val correction = correction(key)
        if (correction) {
            if (previous == null || previous.mine || previous.state != "저장 전" || previous.cards.size != 2 || size != 2) return null
            val plan = previous.cards.map { it.entry }.filterIsInstance<Entry.Plan>().singleOrNull() ?: return null
            val task = previous.cards.map { it.entry }.filterIsInstance<Entry.Task>().singleOrNull() ?: return null
            if (plan.id != reviews.keys.single() || task.planId != plan.id || task.monthly != reviews[plan.id]) return null
            val original = book.bankPlans.singleOrNull { it.id == plan.id } ?: return null
            if (plan.amount == null || plan.rename != null || plan.kind != original.kind || plan.label != original.label ||
                plan.day != null && plan.day != original.day || plan.basis?.bankPlans?.singleOrNull { it.id == plan.id } != original) return null
            if ("유지" !in key && "그대로" !in key) return null
            // 생략한 이름은 바로 앞의 단일 제안을 명시적으로 가리킬 때만 허용한다.
            val named = IntentModel.compactQuery(original.label) in key
            if (!named && !refersToPrior.containsMatchIn(key)) return null
        }
        val rows = amounts.map { (target, amount) ->
            val name = if (target.plan) book.bankPlans.singleOrNull { it.id == target.id }?.label
                else book.expenses.singleOrNull { it.id == target.id && it.currency == Currency.KRW }?.title
            if (name.isNullOrBlank()) return null
            val field = if (target.plan) HandleKind.PLAN else HandleKind.CHARGE
            val handle = handles.of(field, target.id)
            val monthly = if (target.plan) reviews[target.id] else null
            val old = oldAmounts[target]
            if (old != null) {
                val original = if (target.plan) priorEdits[target.id]?.amount ?: book.bankPlans.single { it.id == target.id }.amount
                    else book.expenses.single { it.id == target.id }.amount
                if (original != old) return null
            }
            AmountBatch.Row(handle, amount, monthly, target.plan, old != null)
        }
        return AmountBatch(rows, correction)
    }

    fun problem(entries: List<Entry>): String? {
        if (ambiguous) return "대상이나 금액을 하나로 정할 수 없어요. 변경하지 말고 어떤 일정인지 물어보세요."
        if (count != null && entries.size != count) return "요청한 총 건수와 달라요. 일정 변경과 점검을 각각 한 건으로 세고 요청하지 않은 변경을 빼 주세요."
        val changed = mutableMapOf<Target, Long>()
        val checked = mutableSetOf<String>()
        for (entry in entries) when (entry) {
            is Entry.Plan -> {
                val plan = book.bankPlans.find { it.id == entry.id } ?: return EXTRA
                val previous = priorEdits[plan.id]
                if (entry.rename != previous?.rename || entry.kind != (previous?.kind ?: plan.kind) ||
                    (entry.day ?: plan.day) != (previous?.day ?: plan.day)) {
                    return if (previous == null) EXTRA else "금액을 정정할 때 앞서 제안한 이름, 종류, 날짜는 유지해 주세요."
                }
                changed[Target(plan.id, true)] = entry.amount ?: return EXTRA
            }
            is Entry.Charge -> {
                val charge = book.expenses.find { it.id == entry.id } ?: return EXTRA
                if (entry.rename != null || entry.refixed != null || entry.label.isNotEmpty() && entry.label != charge.label ||
                    entry.first != null || entry.every != null || entry.trial || entry.currency != charge.currency ||
                    entry.day != null && entry.day != charge.day) return EXTRA
                changed[Target(charge.id, false)] = entry.amount ?: return EXTRA
            }
            is Entry.Task -> {
                val id = entry.planId ?: return PAIR
                if (!checked.add(id) || reviews[id] != entry.monthly) return PAIR
            }
            else -> return EXTRA
        }
        if (changed != amounts) return "금액 변경의 대상이나 새 금액이 질문과 달라요. 각 이름 옆의 새 금액을 대조하고 전체를 다시 제안해 주세요."
        if (checked != reviews.keys) return PAIR
        return null
    }

    companion object {
        private const val PAIR = "점검할 일정마다 같은 id로 review_plan을 한 번씩 넣어 주세요. 반복은 요청한 경우에만 켜 주세요."
        private const val EXTRA = "요청하지 않은 변경이 있어요. 금액과 해당 일정의 review_plan만 제안하세요. 목표를 연결하거나 날짜와 이름을 바꾸지 마세요."
        private val refersToPrior = Regex("^(방금|앞서|아까)(제안한|말한|요청한|의)?(적금|일정)?(의)?금액(은|을|만|을다시)?[0-9]")
        private val repeating = Regex("(매달|매월|월마다|반복).{0,9}(점검|확인)|(점검|확인).{0,5}(매달|매월|월마다|반복해)")
        private val skip = Regex("점검.{0,10}(없이|빼|생략|제외|하지마|하지말|필요없|말고)|점검.{0,3}안(해|만들)")
        private val once = Regex("한번만|일회성|이번만|이번달만|반복하지")
        private val total = Regex("(?:총|모두|합쳐서|합계|최종)([0-9]+|한|두|세|네|다섯|여섯|일곱|여덟|아홉|열두|열한|열)건")
        private val noEdits = Regex("(기록|저장|변경|수정)(은|을|도)?하지(마|말)|기록에남기지(마|말)")
        private val numbers = listOf("", "한", "두", "세", "네", "다섯", "여섯", "일곱", "여덟", "아홉", "열", "열한", "열두")
        private val goalEdit = Regex("목표(에도?|와|도|를|까지|로|금액|액)?.{0,8}(연결해|이어줘|추가해|바꿔|수정해|변경해)")
        private val edit = Regex("바꾸|바꿔|변경|수정|정정|올려|올리|내려|내리|조정|고쳐")
        private val qualifier = Regex("(의)?(일정|금액|일정의금액|일정금액)?(은|는|을|를|만|이|가|도)?$")
        // 기기만으로 대상을 고를 때 ‘부모님 여행 적금’을 ‘여행 적금’으로 줄여 읽지 않는다.
        private val introduction = Regex("(?:leap(?:의|에)?|내|기존|일정중|등록한|등록된|원장만고칠게|일정금액만|다음과같이|" +
            "바꿔줘|변경해줘|고쳐줘|매월내는|매달내는|그리고|및|또|와|과|방금제안한|앞서제안한)*")
        private val correctionIntro = Regex("(?:아까|방금|앞서)(?:제안한|말한)?금액(?:을|만)?정정할게")
        private val previousName = Regex("(?:방금|앞서)(?:제안한|말한)?(?:적금|일정)?(?:금액|납입액)(?:을|만)?")

        private fun correction(key: String) = "점검" in key && ("정정" in key || "방금" in key || "앞서" in key)

        fun read(question: String, book: LedgerView, previous: List<Card>, onDevice: Boolean = false): ReviewRequest? {
            val key = IntentModel.compactQuery(question)
            if (noEdits.containsMatchIn(key)) return ReviewRequest(book, emptyMap(), emptyMap(), null, true)
            val correction = correction(key)
            if (!requestsPlanReview(question) && !correction || !edit.containsMatchIn(key)) return null
            // 목표 편집·일자 변경이 명시된 경우는 금액만 바꾸는 요청과 다르다.
            if (goalEdit.containsMatchIn(key) && !Regex("목표.{0,15}(하지마|말고|그대로|건드리지)").containsMatchIn(key) ||
                Regex("[0-9]+일(로|에바|로변경)").containsMatchIn(key)) return null
            val money = question.money().filter { it.sure && it.currency == Currency.KRW }
            if (money.isEmpty()) return null
            // "점검 한 건"은 부분 수량이며 전체 건수로 해석하지 않는다.
            val wanted = total.find(key)?.groupValues?.get(1)?.let { it.toIntOrNull() ?: numbers.indexOf(it) }
            val names = book.bankPlans.map { Target(it.id, true) to IntentModel.compactQuery(it.label) } +
                book.expenses.map { Target(it.id, false) to IntentModel.compactQuery(it.title) }
            // 입력 순서를 보존한다. 'A원에서 B원'은 기존 금액과 새 금액을 각각 한 자리로 센다.
            val amounts = linkedMapOf<Target, Long>()
            val oldAmounts = mutableMapOf<Target, Long>()
            val prior = previous.mapNotNull { (it.entry as? Entry.Task)?.let { task ->
                task.planId?.let { id -> id to (task.monthly == true) }
            } }.toMap()
            var last: Target? = null
            var end = 0
            var ambiguous = false
            for (m in money) {
                val prefix = IntentModel.compactQuery(question.substring(end, m.range.first))
                val matches = names.filter { (_, name) ->
                    val at = prefix.lastIndexOf(name)
                    name.isNotEmpty() && at >= 0 && qualifier.matches(prefix.substring(at + name.length))
                }
                val longest = matches.maxOfOrNull { it.second.length }
                val selected = matches.filter { it.second.length == longest }
                if (onDevice && selected.size == 1) {
                    val (item, name) = selected.single()
                    val lead = prefix.substringBeforeLast(name)
                    if (!introduction.matches(lead) && !(correction && item.plan && item.id in prior && correctionIntro.matches(lead)))
                        return null
                    // ‘관리비 송금 68만 원’처럼 금액 앞의 등록된 일정 이름에서만 ‘송금’을 허용한다.
                    if ("송금" in name && (!item.plan || name == "송금")) return null
                }
                val target = when {
                    selected.isNotEmpty() -> selected.singleOrNull()?.first
                    prefix == "에서" || prefix == "부터" -> last
                    correction && prior.size == 1 && (!onDevice || previousName.matches(prefix)) -> Target(prior.keys.single(), true)
                    else -> null
                }
                if (target == null || target in amounts && (target != last || prefix !in setOf("에서", "부터"))) ambiguous = true
                else {
                    // ‘50만 원에서 70만 원으로’의 시작 금액도 원장이나 정정 전 카드와 대조한다.
                    if (onDevice && target in amounts) {
                        val original = if (correction) previous.mapNotNull { it.entry as? Entry.Plan }.singleOrNull { it.id == target.id }?.amount
                            else if (target.plan) book.bankPlans.singleOrNull { it.id == target.id }?.amount
                            else book.expenses.singleOrNull { it.id == target.id }?.amount
                        if (original != amounts[target]) ambiguous = true
                    }
                    amounts[target]?.let { oldAmounts[target] = it }
                    amounts[target] = m.amount
                }
                last = target
                end = m.range.last + 1
            }
            val plans = amounts.keys.filter { it.plan }.map { it.id }.toSet()
            val suffix = IntentModel.compactQuery(question.substring(end))
            if (onDevice && "송금" in suffix) return null
            // 1회와 매월을 섞은 문장은 각 일정 이름부터 다음 이름 직전까지 따로 읽는다.
            val named = names.filter { (t, name) -> t.plan && name.isNotEmpty() && name in suffix }
                .map { (t, name) -> Triple(suffix.indexOf(name), name.length, t.id) }
                .sortedWith(compareBy({ it.first }, { -it.second }))
            val sections = mutableListOf<Triple<Int, Int, String>>()
            for (match in named) {
                val priorMatch = sections.lastOrNull()
                if (priorMatch == null || match.first >= priorMatch.first + priorMatch.second) sections += match
            }
            val perPlan = sections.mapIndexed { i, match ->
                match.third to suffix.substring(match.first + match.second, sections.getOrNull(i + 1)?.first ?: suffix.length)
            }.toMap()
            val targets = when {
                correction && prior.isNotEmpty() -> prior.keys
                "각일정" in key || "일정마다" in key || "각각점검" in key -> plans
                perPlan.isNotEmpty() -> perPlan.keys
                else -> plans
            }
            val reviews = mutableMapOf<String, Boolean>()
            for (id in targets) {
                val part = perPlan[id] ?: suffix
                if (skip.containsMatchIn(part)) continue
                reviews[id] = when {
                    once.containsMatchIn(part) -> false
                    repeating.containsMatchIn(part) -> true
                    correction -> prior[id] == true
                    else -> false
                }
            }
            val priorEdits = if (!correction) emptyMap() else previous.mapNotNull { card ->
                val edit = card.entry as? Entry.Plan ?: return@mapNotNull null
                edit.id?.let { it to edit }
            }.toMap()
            return ReviewRequest(book, amounts, reviews, wanted, ambiguous || plans.isEmpty(), priorEdits, oldAmounts)
        }
    }
}
