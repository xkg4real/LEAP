package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerProblem
import io.github.xkg4real.leap.followup.recording
import io.github.xkg4real.leap.json.JsonObject

internal const val MAX_CHANGES = 12
/** 할 일의 제목에 적을 수 있는 길이. */
private const val MAX_TITLE = 32

/** 비서가 정리하자고 한 변경. 확인 카드를 만들 뿐이고 저장하지 않는다. */
internal class Proposals(private val book: AgentBook, private val handles: Handles, private val facts: Facts, private val curtain: Curtain) {
    var request: ReviewRequest? = null

    var cards: List<Card> = emptyList()
        private set

    var maskedCards: List<Card> = emptyList()
        private set

    private val ledger = book.ledger.run { Ledger(records, expenses, bankPlans, goals, tasks, spaces, ideaPauses, holdings) }
    /** 비서가 보는 기록. 할 일의 제목에 든 결제처는 번호로 적혀 있다. */
    private val outside by lazy { ledger.copy(tasks = ledger.tasks.map { it.copy(title = curtain.name(it.title).take(MAX_TITLE)) }) }

    /** 만든 카드. 고칠 점이 있으면 [problems]에 있고 카드는 쓰지 않는다. */
    private class Draft(val cards: List<Card>, val problems: List<String> = emptyList())

    /** 다시 부르면 앞의 제안을 바꾼다. 받을 수 없으면 앞의 제안은 그대로 두고 까닭을 돌려준다. */
    fun propose(arguments: JsonObject): ToolText {
        val draft = drafted(arguments, ledger, curtain::reveal)
        // 알림에서 읽은 것을 보내지 않는 앱에서는 이름을 되돌리지 않고 한 번 더 만들어, 비서가 적은 글과 비서가 보는 기록만으로 답한다.
        val told = if (book.share.notices) draft else drafted(arguments, outside, curtain::marked)
        if (draft.problems.isNotEmpty()) return refused(told.problems.ifEmpty { draft.problems })
        cards = draft.cards
        val safe = told.cards.takeIf { told.problems.isEmpty() }.orEmpty()
        maskedCards = if (book.share.notices) emptyList() else safe.map { card ->
            card.covered { curtain.result(it).unmarked() }
        }
        val lines = safe.mapIndexed { index, card -> curtain.result("${index + 1}. ${card.title}: ${card.rows.joinToString(", ") { (label, value) -> "$label $value" }}") }
        return ToolText((listOf("확인 카드 ${cards.size}장을 만들었어요. 아직 저장하지 않았고, 사용자가 카드에서 확인해야 저장돼요. 저장했다고 말하지 마세요.") + lines).joinToString("\n").unmarked(),
            kinds = mapOf("제안" to cards.size))
    }

    /** [asked]를 고치는 카드. [reveal]은 비서가 적은 "[가게1]"을 카드에 적을 말로 바꾼다. */
    private fun drafted(arguments: JsonObject, asked: Ledger, reveal: (String) -> String): Draft {
        fun wrong(vararg problems: String) = Draft(emptyList(), problems.toList())
        val items = try { arguments.list("changes").objects() } catch (_: IllegalArgumentException) { return wrong("changes: 변경의 목록이 없거나 형식이 달라요.") }
        if (items.isEmpty()) return wrong("changes: 바꿀 내용이 없어요.")
        if (items.size > MAX_CHANGES) return wrong("changes: 한 번에 ${MAX_CHANGES}개까지만 제안할 수 있어요. 지금은 ${items.size}개예요. 먼저 할 것만 골라 주세요.")
        val changes = items.mapIndexed { index, item -> ProposedChange(index + 1, item, asked, book.today, handles, facts, curtain, reveal) }
        repeated(changes)

        /** 저장할 수 있는 변경과 그 카드. */
        val ready = mutableListOf<Pair<ProposedChange, Card>>()
        var ledger = asked
        val keys = changes.mapNotNullTo(mutableSetOf()) { it.planKey }
        for (change in changes.sortedBy { it.rank }) {
            val entry = change.entry(ledger, keys)
            if (entry == null || change.problems.isNotEmpty()) continue
            // 고칠 점이 있어 만들지 못한 일정을 잇는 목표는 볼 수 없다. 까닭은 그 일정에서 이미 말했다.
            if (entry is Entry.Goal && (entry.linked ?: entry.planIds).any { key -> key in keys && ready.none { it.first.planKey == key } }) continue
            val next = try { applied(asked, ready.map { it.second.entry } + entry) } catch (problem: LedgerProblem) {
                change.no("", problem.message)
                continue
            }
            val card = proposalCard(entry, ledger, next, book.today)
            if (card == null) change.no("", "지금 기록과 같아 달라지는 것이 없어요. 이 항목은 빼 주세요.") else {
                ready += change to card
                ledger = next
            }
        }
        shared(ready, asked, ledger)

        val problems = changes.flatMap { change -> change.problems.map { (field, reason) -> "${change.number}번째 ${change.action}${if (field.isEmpty()) "" else "의 $field"}: $reason" } }
        if (problems.isNotEmpty()) return Draft(emptyList(), problems)
        // 원문과 다른 변경은 묶음 전체를 거절한다. 내부 이름과 식별자는 교정 안내에 넣지 않는다.
        request?.problem(ready.map { it.second.entry })?.let { return wrong(it) }
        facts.learn(asked, ledger, book.today)
        facts.count(ready.size.toLong())
        return Draft(ready.map { it.second })
    }

    /** 저장할 때와 같은 규칙으로 미리 적용한다. 차례대로 번호를 붙이므로 다시 적용해도 새 기록의 식별자가 같다. */
    private fun applied(asked: Ledger, entries: List<Entry>): Ledger {
        var made = 0
        return asked.recording(entries, book.today.toEpochDay(), remind = false) { "new-${made++}" }
    }

    /** 같은 기록을 두 번 고치면 카드의 앞뒤 값이 어긋난다. 이번 달 확인은 금액을 고치면서도 할 수 있다. */
    private fun repeated(changes: List<ProposedChange>) {
        val edits = changes.filter { it.id != null && it.verb in setOf("change", "remove", "confirm", "finish") }
        for ((index, change) in edits.withIndex()) edits.take(index).find { it.id == change.id && setOf(it.verb, change.verb) != setOf("change", "confirm") }
            ?.let { change.no("id", "${it.number}번째와 같은 기록이에요. 한 항목으로 합쳐 주세요.") }
        val named = changes.filter { it.planKey != null }
        for ((index, change) in named.withIndex()) if (named.take(index).any { it.planKey == change.planKey }) change.no("key", "앞의 일정과 달라야 해요.")
    }

    /** 이은 일정이 저장한 뒤에도 그대로 있고 한 목표에만 있는지. 일정을 다른 목표로 옮기는 제안도 있어 모두 적용한 기록으로 본다. */
    private fun shared(ready: List<Pair<ProposedChange, Card>>, asked: Ledger, after: Ledger) {
        for ((change, card) in ready) {
            val entry = card.entry as? Entry.Goal ?: continue
            val goal = after.goals.first { if (entry.id == null) it.title == entry.title else it.id == entry.id }
            if (goal.planIds.size < (entry.linked ?: entry.planIds).size) change.no("plan_ids", ProposedChange.UNLINKABLE)
            val kept = asked.goals.find { it.id == goal.id }?.planIds.orEmpty()
            for (plan in after.bankPlans.filter { it.id in goal.planIds - kept }) after.goals.find { it.id != goal.id && plan.id in it.planIds }?.let { other ->
                change.no("plan_ids", curtain.result("${plan.label} 일정은 ${other.title} 목표에 이어져 있어요. 한 일정을 두 목표에 이을 수 없어요. 옮기려면 그 목표의 plan_ids에서도 빼 주세요."))
            }
        }
    }

    private fun refused(problems: List<String>) = ToolText("고칠 점이 있어 카드를 만들지 않았어요. " + (if (cards.isEmpty()) "" else "앞에서 만든 카드 ${cards.size}장은 그대로 있어요. ") +
        "모두 고쳐서 변경 전체를 다시 보내 주세요.\n" + problems.joinToString("\n").unmarked(), failed = true)

    companion object {
        val spec = ToolSpec("propose_changes",
            "사용자의 기록을 바꾸자고 제안해요. 저장하지 않고 확인 카드만 만들어요. 사용자가 카드에서 확인해야 저장돼요. " +
                "바꿀 것을 changes에 모두 담아 한 번만 부르세요. ${MAX_CHANGES}개까지예요. 다시 부르면 앞의 제안은 버리고 새 제안으로 바꿔요. 고칠 점을 돌려받으면 고쳐서 전체를 다시 보내세요. " +
                "사용자가 말하지 않은 금액이나 날짜는 짐작하지 말고 먼저 물어보세요.",
            schema())

        private fun schema(): String {
            fun quoted(words: Iterable<String>) = words.joinToString(",") { "\"$it\"" }
            fun field(type: String, about: String) = """{"type":["$type","null"],"description":"$about"}"""
            // 정해진 값의 목록에 null을 섞은 형식은 받지 않는 곳이 있어 갈라 적는다.
            fun choice(words: Iterable<String>, about: String) = """{"anyOf":[{"type":"string","enum":[${quoted(words)}]},{"type":"null"}],"description":"$about"}"""
            val fields = linkedMapOf(
                "action" to """{"type":"string","enum":[${quoted(ProposedChange.actions)}],"description":"add는 새로 적기, change는 고치기, remove는 지우기예요. """ +
                    "charge는 정기지출, plan은 월급·적금·이체 일정, asset은 자산과 대출, goal은 목표, task는 확인할 일이에요. " +
                    """review_plan은 기존 일정의 다음 예정일에 확인할 일 만들기(id와 monthly만 사용), confirm_plan은 이번 달에 들어오거나 나간 것을 확인했다는 표시, finish_task는 할 일을 끝냈다는 표시, record_cancel은 사용자가 이미 해지를 신청했다는 기록이에요."}""",
                "id" to field("string", "고치거나 지울 기록의 번호. list 도구가 준 c1, p1, a1, g1, t1이에요. 새로 적을 때는 null이에요. " +
                    "review_plan에는 list_plans의 번호를, add_task를 목표에 이으려면 그 목표의 번호를, record_cancel에는 등록한 정기지출의 번호를 적어요."),
                "key" to field("string", "add_plan에만 써요. 같은 제안의 목표가 이 일정을 가리키게 new1처럼 적어요."),
                "name" to field("string", "새로 적을 이름. 고칠 때는 이름을 바꿀 때만 적어요. record_cancel에는 서비스 이름을 적어요."),
                "label" to field("string", "정기지출에만 써요. 같은 서비스를 두 계정으로 쓸 때 구분할 이름이에요. 예: 회사"),
                "kind" to choice(ProposedChange.run { chargeKinds.keys + planKinds.keys + assetKinds.keys + goalKinds.keys }, "정기지출은 subscription(구독), fixed(고정비). " +
                    "일정은 salary(월급), savings(적금), cma(CMA), transfer(정기이체), income(기타 입금), withdrawal(기타 출금). " +
                    "자산은 deposit(예금), savings(적금), cma(CMA), invest(투자), cash(입출금·현금), other(기타), loan(대출). " +
                    "목표는 saving_goal(모으는 목표), expense_cap(정기지출 상한), subscription_cap(구독 개수 상한)."),
                "amount" to field("string", "금액. 17000이나 20.00처럼 적어요. 사용자가 말했거나 도구가 준 값만 써요. subscription_cap에는 개수를 적어요."),
                "currency" to choice(Currency.entries.map { it.name }, "정기지출을 외화로 낼 때만 적어요."),
                "day" to field("integer", "매달 며칠인지. 1부터 31까지이고 말일은 31이에요."),
                "every" to field("integer", "정기지출을 몇 달마다 내는지. 1, 2, 3, 6, 12 가운데 하나예요. 1보다 크면 date도 적어요."),
                "date" to field("string", "2027-01-05처럼 적어요. 매달 내지 않거나 무료 체험인 정기지출의 다음 결제일, 자산의 만기, 할 일의 날짜, 해지한 구독의 다음 결제 예정일이에요."),
                "month" to field("string", "saving_goal의 기한. 2027-06처럼 적어요."),
                "trial" to field("boolean", "무료 체험 중인 구독이면 true. date에 처음 결제되는 날을 적어요."),
                "included" to field("boolean", "통신비 같은 다른 요금에 포함돼 따로 내지 않는 구독이면 true. amount는 null이에요."),
                "channel" to choice(ProposedChange.channels.keys, "record_cancel에만 써요. 결제한 곳이 web(서비스 직접 결제), apple(App Store), google_play(Google Play), partner(통신사·제휴사) 가운데 어디인지예요."),
                "plan_ids" to """{"type":["array","null"],"items":{"type":"string"},"description":"saving_goal에 이을 적금과 CMA 일정의 번호나 key. 고칠 때 null이면 그대로 두고, 빈 목록이면 모두 풀어요."}""",
                "monthly" to field("boolean", "할 일을 매달 되풀이하면 true."),
            )
            return """{"type":"object","properties":{"changes":{"type":"array","description":"바꿀 것의 목록. 쓰지 않는 값은 null로 적어요.","items":{"type":"object","properties":{""" +
                fields.entries.joinToString(",") { (name, value) -> "\"$name\":$value" } +
                """},"required":[${quoted(fields.keys)}],"additionalProperties":false}}},"required":["changes"],"additionalProperties":false}"""
        }
    }
}
