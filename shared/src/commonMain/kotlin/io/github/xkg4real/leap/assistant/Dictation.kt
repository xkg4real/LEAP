package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.subscriptionServices
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/** 기기에서 단순 금액 변경으로 축약할 수 없는 일정 점검 요청. 조사와 어순에 의존하지 않는다. */
internal fun requestsPlanReview(question: String): Boolean {
    val key = IntentModel.compactQuery(question)
    return ("점검" in key && ("일정" in key || "출금" in key || "입금" in key || "납입" in key || "이체" in key ||
            "적금" in key || "추가" in key || "예약" in key)) ||
        ("확인" in key && ("납입일" in key || "이체일" in key || "출금일" in key) &&
            ("추가" in key || "챙겨" in key || "예약" in key || "할일" in key))
}

/** 화면이 이어서 할 일. 엔진은 저장하지 않는다. */
enum class Act { ACCEPT, DECLINE, UNDO, /** 앞의 카드를 고쳐 다시 보여 준다. */ REVISE }

/**
 * "넷플릭스 17,000원 매달 5일"처럼 말한 내용을 기록으로 읽는다. 외부 AI를 쓰지 않는 규칙이다.
 * 읽은 내용은 모두 확인 카드에 보여 주므로 모르는 이름도 받는다. 묻는 말이면 null을 돌려준다.
 */
internal class Dictation(
    private val now: LocalDate,
    private val charges: List<SampleCharge>,
    private val plans: List<BankPlan>,
    private val assets: List<AssetBalance>,
    private val records: List<FollowUp>,
    private val goals: List<GoalView> = emptyList(),
    /** 결제 알림을 읽는 앱인지. */
    private val detects: Boolean = true,
    /** 답에는 쓰지 않지만 사용자가 직접 지은 이름. 밖으로 보낼 문장에서 가릴 때만 쓴다. */
    private val otherNames: List<String> = emptyList(),
) {
    private val known by lazy { (charges.map { it.name } + plans.map { it.label } + assets.map { it.name } + IntentModel.serviceAliases.values.flatten()).map { it.lowercase() }
        .filter { name -> name.length >= 3 && name.all { it in '가'..'힣' } }.distinct() }
    /** 이미 다른 목표에 이어 둔 일정. 한 일정을 두 목표에 세지 않는다. */
    private val linked = goals.flatMapTo(mutableSetOf()) { it.planIds }
    private val today = now.toEpochDay()
    private val thisMonth = YearMonth.from(now)

    /** [about]은 바로 앞에서 물은 항목이다. "결제일 25일로 바꿔줘"처럼 대상을 말하지 않으면 그것을 가리킨다. */
    fun hear(asked: String, about: String? = null): ConversationReply? {
        val raw = asked.replace(spaces, " ")
        val text = core(tenThousands(heard(raw)))
        val order = order(text)
        if (order == null && (imagined.containsMatchIn(text) || past.containsMatchIn(text) && !stopped.containsMatchIn(text)) || iffy.containsMatchIn(text)) return null
        if (order == null && someone.containsMatchIn(text) && heardFrom(text)) return ConversationReply(Reply("다른 분의 이야기는 적지 않아요",
            "내 기록이면 ‘넷플릭스 17,000원 매달 5일’처럼 이름과 금액, 날짜만 다시 말해 주세요."), null)
        // "해지해줘"와 "해지하고 싶어"는 해지 안내가 답한다. 이미 했다는 말만 기록한다.
        if (order != Order.REMOVE && Regex("해지|탈퇴|끊|취소|해약").containsMatchIn(text) && !stopped.containsMatchIn(text) && !cancelled.containsMatchIn(text) &&
            !(order != null && leaving.containsMatchIn(text))) return null
        // 일부만 카드로 만들면 비서에게 전달되지 않는다. 일정과 점검을 함께 요청하면 통째로 맡긴다.
        if (elsewhere.containsMatchIn(text) || requestsPlanReview(raw)) return null
        moneyMove(text)?.let { return ConversationReply(it, null) }
        if (product.containsMatchIn(text)) return ConversationReply(Reply("금융 상품은 추천하지 않아요",
            "금리와 조건은 금융감독원의 ‘금융상품한눈에’에서 비교할 수 있어요. 적어 둔 기록에서 남는 돈과 챙길 일은 알려드릴 수 있어요.",
            choices = listOf(PLAN_QUESTION, FIRST_QUESTION)), null)
        if (order != null && bare.matches(IntentModel.compactQuery(text))) return ConversationReply(examples(order), null)
        if (asks(text, order)) return null
        if (order == Order.REMOVE && everything.containsMatchIn(text)) return ConversationReply(Reply("한 번에 모두 지우지는 않아요",
            "지울 항목을 하나씩 말해 주세요. 모든 기록은 내 정보의 데이터 관리에서 지울 수 있어요."), null)
        if (order == null && saved.containsMatchIn(text)) goals.singleOrNull { goal -> IntentModel.compactQuery(goal.title) in IntentModel.compactQuery(text) }?.let { goal ->
            return ConversationReply(Reply("모은 금액은 확인한 일정에서 계산해요",
                "‘적금 넣었어’처럼 이번 달 납입을 확인하면 ${goal.title}에 더해요. 따로 모아 둔 돈은 ‘예금 50만원 있어’처럼 자산으로 적을 수 있어요.", AssistantLink.Goal(goal.id)), Topic.Goal(goal.id))
        }
        if (cancelled.containsMatchIn(text)) return ConversationReply(if (!detects) Reply("취소된 결제는 따로 모으지 않아요",
            "직접 적은 일정으로만 계산해요. 취소됐는지는 카드 명세서에서 확인해 주세요.")
        else Reply("취소된 결제는 자동으로 빼요",
            "카드 앱의 취소 알림이 오면 이번 달에 쓴 돈에서 빼요. 알림이 없으면 카드 명세서에서 확인해 주세요.", AssistantLink.Compare), null)
        // "넷플릭스 해지하고 디즈니+ 추가해줘"의 앞부분은 아직 하지 않은 일이다. 뒤의 기록만 읽고 그렇다고 알려 준다.
        if (order != null) leaving.find(text)?.let { found ->
            val rest = text.substring(found.range.last + 1)
            val gone = servicesIn(text.substring(0, found.range.first)).singleOrNull()?.let { id -> subscriptionServices.first { it.id == id }.name }
            if (gone != null && order(rest) != null) hear(rest)?.takeIf { it.topic is Topic.Talk }?.let { next ->
                return next.copy(reply = next.reply.copy(detail = "${next.reply.detail}\n$gone 해지는 아직 하지 않았어요. 해지하려면 ‘$gone 해지해 줘’, 이미 했다면 ‘$gone 해지했어’라고 말해 주세요.")) }
        }
        val drafts = goal(text, raw, order)?.let(::listOf) ?: readAll(text, raw, order)
        if (drafts.isEmpty() && order != null && about != null) return hear("$about $asked")
        // "연 단위로 바꿔줘"나 "싼 걸로 바꿔줘"는 새 금액이나 날짜를 말하지 않았다. 보여 주는 방식을 바꾸라는 말일 수 있다.
        if (drafts.isEmpty() && order == Order.CHANGE && turned.containsMatchIn(text) && text.money().isEmpty()) return null
        if (drafts.isEmpty()) return ConversationReply(examples(order ?: return null), null).takeIf { order != Order.WRITE }
        // 지출이나 구독 개수의 상한은 기한이 없고 종류마다 단위가 다르다.
        drafts.firstOrNull { it.shelf == Shelf.GOAL && it.deed == Deed.WRITE && it.target != null }?.let { draft ->
            goals.first { it.id == draft.target }.takeIf { it.target == null || it.deadline == null }?.let {
                return ConversationReply(Reply("${it.title} 목표는 목표 화면에서 고쳐 주세요", "상한을 정하는 목표는 대화로 바꾸지 않아요.", AssistantLink.Goal(it.id)), null) }
        }
        return present(drafts)
    }

    /** 묻거나 고민하는 말인지. "적어 줄래?"처럼 시키는 말은 묻는 말로 보지 않는다. */
    fun asks(raw: String): Boolean {
        val text = core(tenThousands(heard(raw.replace(spaces, " "))))
        if (please.containsMatchIn(text)) return false
        val order = order(text)
        return asks(text, order) || order == null && ('?' in raw || imagined.containsMatchIn(text) || torn.containsMatchIn(text))
    }

    private fun asks(text: String, order: Order?) =
        asking.containsMatchIn(if (order == null) text else text.replace(lowered, "")) || order == null && unsure.containsMatchIn(trimmed(text)) || wonders(text, order)

    /** "구독하고 있었나 내가"처럼 뒤에 덧붙인 말을 떼어 낸 끝. */
    private fun trimmed(text: String) = text.trimEnd().replace(afterthought, "")

    /**
     * 적으라거나 지우라는 낱말이 들어 있어도 묻는 말인지. "지워도 돼?"는 허락을, "등록해놨나"는 이미 했는지를, "월초야 월말이야"는 둘 가운데 무엇인지를,
     * "이번 달 토탈"과 "진행률"은 값을 묻는다. 묻는 말에 확인 카드를 보여 주면 한 번 잘못 눌러 기록이 바뀐다.
     */
    private fun wonders(text: String, order: Order?): Boolean {
        val said = trimmed(text)
        if (mayI.containsMatchIn(said) || already.containsMatchIn(said) && wondering.containsMatchIn(said)) return true
        if (text.money().isEmpty() && confirming.containsMatchIn(said)) return true
        if (deliberating.containsMatchIn(said) && !Regex("(줘|주세요|둬|놔)(요)?\\s*[.!~]*$").containsMatchIn(said)) return true
        return order == null && (doubting.containsMatchIn(said) || wantsValue.containsMatchIn(said) || viewing.containsMatchIn(said) || priced.containsMatchIn(said) || moneyBand.containsMatchIn(said) || text.money().isEmpty() && (either.containsMatchIn(said) || anyLeft.containsMatchIn(said)))
    }

    /** 앞의 확인 카드나 되물은 말에 대한 답. 다른 이야기면 null이고 새로 읽는다. */
    fun resume(asked: String, talk: Topic.Talk): ConversationReply? = answered(asked, talk)?.let {
        // 아직 되묻던 중이면 이 기록의 카드는 없다. 앞에서 확인을 기다리는 다른 카드를 건드리지 않는다.
        if (talk.slot == null) it else it.copy(act = null)
    }

    /** 비서가 만든 확인 카드에 한 "응"이나 "아니". 그 밖의 말이면 null이다. */
    fun decide(asked: String): ConversationReply? = when (decided(IntentModel.compactQuery(heard(asked.replace(spaces, " "))))) {
        Act.ACCEPT -> accepted(Topic.Proposed)
        Act.DECLINE -> declined()
        else -> null
    }

    private fun decided(key: String): Act? = if (no.matches(key) && refused.containsMatchIn(key)) Act.DECLINE else Act.ACCEPT.takeIf { yes.matches(key) }
    private fun accepted(topic: Topic) = ConversationReply(Reply("기록할게요", ""), topic, Act.ACCEPT)
    private fun declined() = ConversationReply(Reply("기록하지 않았어요", "바뀐 내용은 없어요. 필요할 때 다시 말해 주세요."), null, Act.DECLINE)

    private fun answered(asked: String, talk: Topic.Talk): ConversationReply? {
        val raw = asked.replace(spaces, " ")
        // 되묻는 사이에 다른 화면에서 지운 기록일 수 있다.
        if (talk.drafts.any(::vanished)) return hear(raw)
            ?: ConversationReply(Reply("그 사이에 기록이 바뀌었어요", "바꾸려던 기록을 찾지 못했어요. 처음부터 다시 말해 주세요."), null)
        val text = heard(raw)
        val key = IntentModel.compactQuery(text)
        val act = decided(key)
        if (act == Act.DECLINE) return declined()
        if (talk.slot == null && act == Act.ACCEPT) return accepted(talk)
        if (talk.slot == Slot.DAY && act == Act.ACCEPT) talk.drafts.indexOfFirst { missing(it) == Slot.DAY && it.once }.takeIf { it >= 0 }?.let { index ->
            return present(talk.drafts.toMutableList().also { it[index] = it[index].copy(once = false) }).copy(act = Act.REVISE)
        }
        val at = talk.drafts.indexOfFirst { missing(it) != null }.takeIf { it >= 0 }
        val draft = at?.let { talk.drafts[it] } ?: talk.drafts.singleOrNull()
        if (draft != null) {
            val index = at ?: 0
            if (talk.slot == Slot.WHICH && Regex("(둘|셋|모두|전부)?(다|모두|전부)").matches(key)) return present(talk.drafts.take(index) +
                draft.options.map { draft.copy(target = it, options = emptyList()) } + talk.drafts.drop(index + 1)).copy(act = Act.REVISE)
            revise(draft, talk.slot, text, raw)?.let { next ->
                return present(talk.drafts.toMutableList().also { it[index] = next }).copy(act = Act.REVISE)
            }
        }
        if (asking.containsMatchIn(text)) return null
        // "통신비는 45,000원"처럼 카드에 있는 항목을 다시 말하면 그 줄만 바꾼다.
        val spoken = readAll(text, raw, order(text))
        if (spoken.isEmpty() || spoken.any { new -> talk.drafts.none { same(it, new) } }) return null
        return present(talk.drafts.map { old -> spoken.find { same(old, it) }?.let { merge(old, it) } ?: old }).copy(act = Act.REVISE)
    }

    /** 되묻는 말에 엉뚱한 답이 오면 말하던 기록을 버리지 않고 다시 묻는다. */
    fun again(talk: Topic.Talk): ConversationReply? = if (talk.drafts.any(::vanished)) null else present(talk.drafts).let {
        if (it.reply.cards.isEmpty()) it.copy(reply = it.reply.copy(detail = "말을 알아듣지 못해 다시 여쭤볼게요. 그만두려면 ‘취소’라고 말해 주세요.\n${it.reply.detail}"))
        else it.copy(reply = it.reply.copy(detail = "말을 알아듣지 못했어요. 맞으면 ‘응’, 그만두려면 ‘취소’라고 말해 주세요."), act = Act.REVISE) }

    private fun vanished(draft: Draft) = (listOfNotNull(draft.target) + draft.options).any { id ->
        when (draft.shelf) {
            Shelf.CHARGE -> charges.none { it.id == id }
            Shelf.PLAN -> plans.none { it.id == id }
            Shelf.ASSET -> assets.none { it.name == id }
            Shelf.GOAL -> goals.none { it.id == id }
            // 할 일은 말로 적지 않는다. 비서의 제안에만 있다.
            Shelf.TASK -> true
        }
    }

    private fun same(a: Draft, b: Draft) = a.shelf == b.shelf && a.service == b.service && a.name == b.name && a.deed == b.deed
    private fun merge(old: Draft, new: Draft) = new.copy(
        amount = new.amount ?: old.amount, currency = if (new.amount != null) new.currency else old.currency,
        step = if (new.amount != null) new.step else old.step,
        day = if (new.date != null) null else new.day ?: old.day, date = if (new.day != null) null else new.date ?: old.date,
        every = new.every ?: old.every, trial = new.trial || old.trial, fixed = old.fixed, label = new.label.ifEmpty { old.label },
        month = new.month ?: old.month, target = new.target ?: old.target, once = false,
        requested = new.requested ?: old.requested,
    )

    /** 월급이나 예금을 "삼백"이나 "70씩"이라고 하면 300만 원과 70만 원이다. 카드에서 확인받는다. */
    private fun tenThousands(said: String, always: Boolean = false): String {
        val text = if (always || largeMoney.containsMatchIn(said)) shortAmount.replace(afterName.replace(said, "$1$2만원"), "$1만원") else said
        return if (text.money().isNotEmpty() || !always && !largeMoney.containsMatchIn(text)) text else hundreds.replaceFirst(text, "$1만원")
    }

    /** "뭐가 나가는지 몰라서 적어 보려고 하는데 월세가 55만원이야"의 앞말은 기록할 내용이 아니다. */
    private fun core(text: String): String {
        val first = text.money().firstOrNull()?.range?.first ?: return text
        val lead = lead.findAll(text.substring(0, first)).lastOrNull() ?: return text
        val rest = text.substring(lead.range.last + 1)
        return if (asking.containsMatchIn(text.substring(0, lead.range.first)) && !asking.containsMatchIn(rest)) rest else text
    }

    /** "낸대", "나왔대요"처럼 전해 들은 말. "현대"나 "상대"의 "대"와 섞이지 않게 앞 글자의 받침까지 본다. */
    private fun heardFrom(text: String) = hearsay.containsMatchIn(text) || told.findAll(text).any { (it.value[0].code - 0xAC00) % 28 in setOf(4, 20) }

    /** "헬스장은 지우고 필라테스 12만원 2일로 넣어줘"처럼 하는 일이 다른 말은 나눠 읽는다. */
    private fun readAll(text: String, raw: String, order: Order?): List<Draft> {
        val cuts = clauseEnd.findAll(text).map { it.range.last + 1 }.toList()
        if (cuts.isNotEmpty()) {
            val parts = (listOf(0) + cuts + text.length).zipWithNext { from, to -> text.substring(from, to) }.filter { it.isNotBlank() }
            val each = parts.map { read(it, raw, order(it)) }
            if (parts.size > 1 && each.all { it.isNotEmpty() } && parts.map { order(it) to stopped.containsMatchIn(it) }.distinct().size > 1) return each.flatten()
        }
        return read(text, raw, order)
    }

    /**
     * "5월까지 노트북 사려고 180만원 모을래"처럼 모으려는 목표. 매달 넣는 돈은 일정이라 여기서 읽지 않는다.
     * 모은 금액은 확인한 일정에서만 계산하므로 "50만원 모았어"는 목표를 바꾸지 않는다.
     */
    private fun goal(text: String, raw: String, order: Order?): Draft? {
        val key = IntentModel.compactQuery(text)
        val word = "목표" in text
        // "여행 적금"을 고칠 때 이름 일부가 같은 "여행" 목표를 고르면 안 된다.
        if (!word && order in setOf(Order.CHANGE, Order.REMOVE) && plans.any {
                val name = IntentModel.compactQuery(it.label)
                name.isNotEmpty() && name in key && goals.any { goal -> IntentModel.compactQuery(goal.title) in name }
            }) return null
        val figures = text.money()
        val blanked = text.blank(figures.map { it.range })
        val time = timing(blanked, now)
        val month = time.date?.let(YearMonth::from) ?: time.month
        val target = figures.filterNot { Regex("\\s*씩").matchesAt(text, it.range.last + 1) }.maxByOrNull { it.amount }?.amount
        val named = goals.filter { goal -> IntentModel.compactQuery(goal.title).let { it.length >= 2 && it in key } }
            .ifEmpty { if (word) goals.filter { goal -> goal.title.split(" ").any { it.length >= 2 && it in text } } else emptyList() }
        val base = Draft(Shelf.GOAL, "목표", amount = target, month = month)
        val old = named.singleOrNull() ?: goals.singleOrNull()?.takeIf { word && order != Order.WRITE && named.isEmpty() && Regex("목표\\s*(금액|액|기한|날짜)|(^|\\s)목표(를|는)?\\s*(지워|삭제|없애|바꿔)").containsMatchIn(text) }
        if (order == Order.REMOVE && (word || old != null)) return if (old == null) base.copy(name = goalName(blanked, raw), deed = Deed.REMOVE) else base.copy(name = old.title, target = old.id, deed = Deed.REMOVE)
        if (old != null && (order == Order.CHANGE || word && order == null || resolved.containsMatchIn(text)) && !Regex("모았|모인|넣었|보탰|저축했").containsMatchIn(text) && (target != null || month != null || order == Order.CHANGE))
            return base.copy(name = old.title, target = old.id, wants = if (Regex("기한|날짜").containsMatchIn(text)) Slot.DATE else Slot.AMOUNT)
        val saving = goalWord.containsMatchIn(text) || gathering.containsMatchIn(text) && (month != null || purpose.containsMatchIn(blanked)) && !monthly.containsMatchIn(text)
        if (!word && !saving || order == Order.CHANGE) return null
        if (target == null && month == null && order != Order.WRITE && !Regex("세우|세울|정하|정할|잡|만들").containsMatchIn(text)) return null
        return base.copy(name = goalName(blanked, raw))
    }

    private fun goalName(blanked: String, raw: String): String {
        val plain = everyTime(blanked)
        purpose.find(plain)?.let { found ->
            val what = found.groupValues[1].split(" ").filterNot { filler.matches(it) || it == "목표" }.joinToString(" ").withoutParticle()
            // "차 바꿀 돈"은 무엇을 하는지까지 말해야 뜻이 통한다.
            val name = if (found.groupValues[3] in setOf("바꿀", "낼", "할", "쓸")) "$what ${found.groupValues[3]} 돈" else what
            if (what.isNotBlank() && usable(name, MAX_LABEL)) return spelled(name, raw)
        }
        return runs(plain).map { spelled(it.text, raw).replace(Regex("\\s*목표.*$"), "") }.firstOrNull { it.length >= 2 && usable(it, MAX_LABEL) } ?: NEW_GOAL
    }

    private fun revise(draft: Draft, slot: Slot?, said: String, raw: String): Draft? {
        // "5일 아니고 15일"은 뒤에 말한 값이 맞다.
        val text = tenThousands(said, always = draft.shelf != Shelf.CHARGE || fixedName.containsMatchIn(draft.name)).split(Regex("(이|가)?\\s*(아니고|아니라|말고)\\s*")).last { it.isNotBlank() }
        val key = IntentModel.compactQuery(text)
        when (slot) {
            Slot.WHICH -> {
                val names = draft.options.associateWith { IntentModel.compactQuery(optionName(draft, it)) }
                val base = IntentModel.compactQuery(draft.name)
                val picked = names.filterValues { it == key }.keys.singleOrNull()
                    ?: names.filterValues { name -> name.removePrefix(base).let { it.length >= 2 && it in key } }.keys.singleOrNull()
                    ?: names.filterValues { key.length >= 2 && key in it }.keys.singleOrNull()
                    ?: Regex("^(첫|두|세)번째|^([1-9])번(째)?").find(key)?.let { draft.options.getOrNull("첫두세".indexOf(it.value[0]).takeIf { at -> at >= 0 } ?: (it.value[0] - '1')) }
                return picked?.let { draft.copy(target = it, options = emptyList()) }
            }
            Slot.SHELF -> return when {
                monthly.containsMatchIn(text) || key.includes("넣는", "넣어", "납입", "이체") -> draft.copy(shelf = Shelf.PLAN, unclear = false)
                key.includes("모은", "모아", "모인", "있는", "있어", "잔액", "자산", "지금") -> draft.copy(shelf = Shelf.ASSET, unclear = false)
                else -> null
            }?.let { retarget(it, text) }
            else -> Unit
        }
        if (draft.deed == Deed.STOP) channelIn(text)?.let { return draft.copy(channel = it) }
        renamed.find(raw)?.let { found ->
            val name = found.groupValues[1].trim()
            return draft.copy(name = name).takeIf { draft.service == CUSTOM_SERVICE && usable(name, 24) }
        }
        if (Regex("(고정비|구독)(야|이야|으로|로)?(바꿔줘|해줘)?").matches(key) && draft.shelf == Shelf.CHARGE) return draft.copy(fixed = key.startsWith("고정비"))
        val bareDay = Regex("([0-9]{1,2})(이요|요|이야)?").matchEntire(key)?.groupValues?.get(1)?.toInt()
        if (slot == Slot.DAY && bareDay != null) return draft.copy(day = bareDay).takeIf { bareDay in 1..31 }
        val bareAmount = Regex("([0-9]{1,3}(,[0-9]{3})+|[0-9]{1,12})\\s*(이요|요|이야|정도|쯤)?").matchEntire(text.trim())?.groupValues?.get(1)
        if (slot == Slot.AMOUNT && bareAmount != null) return draft.copy(amount = draft.currency.parse(bareAmount), step = 0)
        val figures = text.money()
        val time = timing(text.blank(figures.map { it.range }), now)
        // 값과 상관없는 이름이 섞였으면 새로운 말이다.
        val left = runs(everyTime(text.blank(figures.map { it.range }))).filterNot { run -> IntentModel.compactQuery(run.text) in setOf(
            IntentModel.compactQuery(draft.name), "결제일", "금액", "날짜", "월급날", "만기", "만기일", "목표", "목표금액", "기한", "그게", "그거") }
        // "목표 하나 추가할래"에 이어 "카메라 120만원"이라고 하면 이름까지 말한 것이다.
        val called = left.singleOrNull()?.text?.takeIf { draft.shelf == Shelf.GOAL && draft.name == NEW_GOAL && usable(it, MAX_LABEL) }
        if (left.isNotEmpty() && called == null) return null
        val money = figures.lastOrNull()
        val offered = money != null || time.day != null || time.date != null || time.every != null || time.month != null
        if (!offered) return null
        var next = draft.copy(once = false, name = called?.let { spelled(it, raw) } ?: draft.name)
        if (money != null) next = next.copy(amount = money.amount, currency = money.currency, step = 0)
        if (time.every != null) next = next.copy(every = time.every)
        if (time.day != null) next = if (slot == Slot.DATE && draft.month != null) next.copy(date = draft.month.atDay(minOf(time.day, draft.month.lengthOfMonth())))
            else next.copy(day = time.day, date = null)
        if (time.date != null) next = next.copy(date = time.date, day = null, month = YearMonth.from(time.date))
        if (time.month != null) next = next.copy(month = time.month)
        return next
    }

    // ---- 말을 항목별로 나누기 ----

    private class Run(val start: Int, val end: Int, val words: List<String>, val text: String, val toPerson: Boolean, val place: Boolean,
        /** "빨래왕자라고 옷 맡기는 서비스"처럼 이름을 알려 준 말. 가까이 있는 다른 낱말보다 먼저다. */ val told: Boolean)

    private sealed interface Subject {
        data class Service(val id: String, val label: String) : Subject
        data class Bill(val name: String) : Subject
        data class Own(val shelf: Shelf, val id: String) : Subject
        data class Bank(val word: Word, val name: String) : Subject
        data class Custom(val name: String, val toPerson: Boolean) : Subject
    }

    private enum class Word(val ending: Regex, val label: String) {
        SALARY(Regex("(월급날?|급여|봉급)$"), "월급"),
        SAVINGS(Regex("(적금|청약|청약저축|청약통장|^저축)$"), "적금"),
        CMA(Regex("(cma|씨엠에이)$"), "CMA"),
        DEPOSIT(Regex("예금$"), "예금"),
        INVEST(Regex("(주식|펀드|etf|코인|투자금?|연금저축|irp|isa|채권|증권계좌)$"), "투자"),
        CASH(Regex("(통장|현금|잔고|비상금|파킹통장|지갑|계좌)$"), "입출금·현금"),
        LOAN(Regex("(대출금?|빚|마이너스통장|마통)$"), "대출"),
        TRANSFER(Regex("(용돈|생활비|정기이체|자동이체|이체|송금|곗돈)$"), "정기이체"),
    }

    private fun read(text: String, raw: String, order: Order?): List<Draft> {
        val figures = text.money()
        val blanked = text.blank(figures.map { it.range })
        val account = accountOf.find(blanked)
        val label = account?.groupValues?.get(1).orEmpty()
        val named = if (account == null) blanked else blanked.blank(listOf(account.range))
        val plain = tidy(everyTime(named), text)
        val found = runs(plain).mapNotNull { run -> subject(run, raw)?.let { run to it } }
        if (found.isEmpty()) return emptyList()

        class Group(var run: Run, var subject: Subject)
        val groups = mutableListOf<Group>()
        for ((index, item) in found.withIndex()) {
            val (run, subject) = item
            val current = groups.lastOrNull()
            if (current == null) {
                groups += Group(run, subject)
                continue
            }
            // "보험료 12만원 자동이체"와 "동생한테 용돈"의 뒷말은 다른 항목이 아니다.
            if (subject is Subject.Bank && subject.word == Word.TRANSFER) {
                val to = current.subject as? Subject.Custom
                if (subject.name == Word.TRANSFER.label) continue
                if (to != null && to.toPerson) {
                    current.subject = to.copy(name = "${to.name} ${subject.name}".take(MAX_LABEL))
                    continue
                }
            }
            if ((current.subject as? Subject.Bank)?.let { it.word == Word.TRANSFER && it.name == it.word.label } == true) {
                current.run = run
                current.subject = subject
                continue
            }
            val custom = subject is Subject.Custom
            val before = current.subject is Subject.Custom
            val paid = figures.any { it.range.first in current.run.end..run.start }
            val until = found.getOrNull(index + 1)?.first?.start ?: text.length
            val pays = figures.any { it.range.first in run.end..until } || (!custom || separators.containsMatchIn(text.substring(current.run.end, run.start))) &&
                timing(blanked.substring(run.end, until), now).let { it.day != null || it.date != null }
            when {
                !custom && !before || paid && pays && !run.place -> groups += Group(run, subject)
                before && !custom -> { current.run = run; current.subject = subject }
                // 둘 다 모르는 이름이면 금액에 더 가까운 쪽을 고른다.
                before && custom && !paid && pays && !run.place && !current.run.told -> { current.run = run; current.subject = subject }
            }
        }
        val starts = groups.mapIndexed { index, group ->
            if (index == 0) 0 else {
                val from = groups[index - 1].run.end
                separators.findAll(text.substring(from, group.run.start)).lastOrNull()?.let { from + it.range.last + 1 }
                    ?: clause.findAll(text.substring(from, group.run.start)).lastOrNull()?.let { from + it.range.last + 1 } ?: group.run.start
            }
        }
        val drafts = joined(groups.mapIndexedNotNull { index, group ->
            val range = starts[index] until (starts.getOrNull(index + 1) ?: text.length)
            draft(group.subject, text.substring(range), figures.filter { it.range.first in range }, blanked.substring(range),
                text, order, label.takeIf { groups.size == 1 }.orEmpty())
        })
        // "둘 다 매달 5일"은 앞에서 말한 항목에도 해당한다.
        val dated = drafts.filter { it.day != null || it.date != null }.singleOrNull()
        if (drafts.size < 2 || dated == null || !Regex("둘\\s*다|셋\\s*다|모두|전부|각각|(같은|그)\\s*날").containsMatchIn(text)) return drafts
        return drafts.map { if (it.day == null && it.date == null) it.copy(day = dated.day, date = dated.date, every = it.every ?: dated.every, once = false) else it }
    }

    /** "월급날은 25일이고 월급은 310만원이야"처럼 한 항목의 금액과 날짜를 나눠 말하면 하나로 잇는다. */
    private fun joined(drafts: List<Draft>) = drafts.fold(emptyList<Draft>()) { done, next ->
        val last = done.lastOrNull()
        val same = last != null && last.shelf == next.shelf && last.deed == next.deed && last.name == next.name && last.label == next.label && last.target == next.target
        if (!same || last.amount != null && next.amount != null || (last.day ?: last.date) != null && (next.day ?: next.date) != null) done + next
        else done.dropLast(1) + (if (next.amount != null) next else last).copy(day = last.day ?: next.day, date = last.date ?: next.date,
            every = last.every ?: next.every, month = last.month ?: next.month, wants = null, once = last.once && next.once)
    }

    /** "21일에cma로"처럼 붙여 쓴 말에서 금액이나 날짜에 딸린 조사를 지운다. 이름에 붙지 않게 한다. */
    private fun tidy(plain: String, text: String): String = plain.indices.fold(plain) { rest, at ->
        if (at == 0 || plain[at - 1] != ' ' || text[at - 1] == ' ' || plain[at] == ' ') rest
        else attached.matchAt(plain, at)?.let { rest.replaceRange(it.range, " ".repeat(it.value.length)) } ?: rest
    }

    /** 이름이 될 수 있는 낱말 묶음. 동사, 군말, 장소를 나타내는 말에서 끊는다. */
    private fun runs(text: String): List<Run> {
        val found = mutableListOf<Run>()
        val words = mutableListOf<String>()
        var start = 0
        var end = 0
        fun close(toPerson: Boolean = false, place: Boolean = false, told: Boolean = false) {
            if (words.isNotEmpty()) found += Run(start, end, words.toList(), text.substring(start, end).trim().let { raw ->
                // 떼어 낸 조사까지 이름에 넣지 않는다.
                raw.dropLast((raw.length - raw.lastIndexOf(words.last()) - words.last().length).coerceAtLeast(0)) }, toPerson, place, told)
            words.clear()
        }
        val tokens = token.findAll(text).toList()
        for ((index, match) in tokens.withIndex()) {
            if (index > 0) text.substring(tokens[index - 1].range.last + 1, match.range.first).let { if (stops.containsMatchIn(it) || gap.containsMatchIn(it)) close() }
            // "통신비요, 매달 25일에"의 "요"는 이름이 아니다.
            val word = if (match.value.length >= 4 && match.value.endsWith("요") && text.getOrNull(match.range.last + 1).let { it == null || it in ",.!?~" }) match.value.dropLast(1) else match.value
            if (filler.matches(word)) continue
            // "비데 렌탈하는 거"의 "하는"은 이름이 아니다.
            val doing = nounDoing.matchEntire(word)?.groupValues?.get(1)?.takeUnless { verb.matches(it) || filler.matches(it) }
            if (questionWord.containsMatchIn(word)) {
                close()
                continue
            }
            if ((verb.matches(word) || conjugated.containsMatchIn(word)) && !nounLike.containsMatchIn(word)) {
                close()
                continue
            }
            val told = quoted.matchEntire(word)?.groupValues?.get(1)
            val bareWord = told ?: doing ?: (copula.matchEntire(word)?.groupValues?.get(1)?.takeIf { it.last().hasFinal() || word.endsWith("예요") || word.endsWith("입니다") } ?: word).withoutParticle()
            if (bareWord.length < 2 && !bareWord.any { it.isLetter() && it !in '가'..'힣' } && words.isEmpty() || bareWord.none { it.isLetterOrDigit() } ||
                filler.matches(bareWord) || bareWord != word && verb.matches(bareWord) && !nounLike.containsMatchIn(bareWord)) {
                close()
                continue
            }
            if (words.isEmpty()) start = match.range.first
            words += bareWord
            end = match.range.last + 1
            val particle = word.removePrefix(bareWord)
            if (particle.isNotEmpty()) close(toPerson = particle in persons, place = particle == "에서", told = told != null)
        }
        close()
        return found
    }

    private fun subject(run: Run, raw: String): Subject? {
        val whole = IntentModel.compactQuery(run.text)
        if (whole.length < 2 || whole.all { it.isDigit() }) return null
        own(whole)?.let { return it }
        for (from in run.words.indices) {
            val tail = IntentModel.compactQuery(run.words.drop(from).joinToString(""))
            val id = service(tail) ?: continue
            return Subject.Service(id, run.words.take(from).joinToString(" ").takeIf { usable(it, 12) }.orEmpty())
        }
        fixedBills.keys.firstOrNull { whole.startsWith(it) && plan.matches(whole.removePrefix(it)) }?.let { return Subject.Bill(it) }
        val name = spelled(run.text, raw)
        val head = IntentModel.compactQuery(run.words.last())
        (Word.INVEST.takeIf { broker.containsMatchIn(whole) } ?: Word.entries.firstOrNull { it.ending.containsMatchIn(head) })?.let { word ->
            val isBare = word.ending.matchesAt(whole, 0)
            // "비상금"이나 "주식"은 말한 이름을 그대로 쓴다.
            val said = if (isBare) spelled(whole, raw) else name
            return Subject.Bank(word, if (whole in plainWords) word.label else said.take(24))
        }
        val short = if (usable(name, MAX_LABEL)) name else run.words.takeLast(2).joinToString(" ").let { spelled(it, raw) }
        return Subject.Custom(short, run.toPerson).takeIf { usable(short, MAX_LABEL) }
    }

    private fun own(key: String): Subject? {
        fun fits(name: String) = IntentModel.compactQuery(name).let { it.length >= 2 && key.startsWith(it) && plan.matches(key.removePrefix(it)) }
        charges.filter { fits(it.title) || it.service == CUSTOM_SERVICE && fits(it.name) }.singleOrNull()
            ?.takeIf { it.service == CUSTOM_SERVICE || it.label.isNotEmpty() }?.let { return Subject.Own(Shelf.CHARGE, it.id) }
        val kinds = Word.entries.any { it.ending.matchesAt(key, 0) }
        if (kinds) return null
        plans.filter { fits(it.label) }.singleOrNull()?.let { plan ->
            if (assets.none { fits(it.name) }) return Subject.Own(Shelf.PLAN, plan.id)
        }
        return assets.filter { fits(it.name) }.singleOrNull()?.let { Subject.Own(Shelf.ASSET, it.name) }
    }

    /** 이름 뒤에 요금제처럼 뻔한 말만 붙었을 때 그 서비스로 본다. "디즈니 스토어"는 디즈니+가 아니다. */
    internal fun service(key: String): String? = IntentModel.serviceAliases.entries
        .flatMap { (id, names) -> names.map { id to it } }
        .filter { (_, name) -> key.startsWith(name) && plan.matches(key.removePrefix(name)) }
        .maxByOrNull { it.second.length }?.first

    /** 묻는 말에 나온 서비스. 이름 앞뒤에 다른 말이 와도 되지만 "디즈니 스토어"처럼 다른 상점이면 고르지 않는다. */
    fun servicesIn(raw: String): List<String> {
        val text = heard(raw)
        return runs(everyTime(text.blank(text.money().map { it.range }))).flatMap { run ->
            val found = mutableListOf<String>()
            var from = 0
            while (from < run.words.size) {
                val to = (run.words.size downTo from + 1).firstOrNull { service(IntentModel.compactQuery(run.words.subList(from, it).joinToString(""))) != null }
                if (to != null && run.words.getOrNull(to)?.let(shop::matches) != true)
                    found += service(IntentModel.compactQuery(run.words.subList(from, to).joinToString("")))!!
                from = to ?: (from + 1)
            }
            found
        }.distinct()
    }

    /** 값을 묻는 말 바로 앞에 놓인 이름. "어도비 구독료 얼마야?"의 "어도비"다. */
    fun asked(raw: String): List<String> {
        val text = heard(raw)
        val plain = everyTime(text.blank(text.money().map { it.range }))
        return runs(plain).filter { run ->
            // 이름 다음에 곧바로 값을 묻는 말이 와야 한다. 사이에 다른 말이 있으면 그 이름을 물은 것이 아니다.
            aboutPrice.matchesAt(plain.substring(run.end).trimStart(), 0) || run.words.size > 1 && aboutPrice.matchesAt(run.words.last(), 0)
        }.mapNotNull { run ->
            val words = run.words.dropLastWhile { aboutPrice.matchesAt(it, 0) || it in setOf("다음", "이번") }
            words.joinToString(" ").takeIf { it.length >= 2 && usable(it, MAX_LABEL) }?.let { spelled(it, raw) }
        }
    }

    /** 앱이 모르는 이름. 안내할 수 없다고 말할 때만 쓴다. */
    fun namesIn(raw: String): List<String> {
        val text = heard(raw)
        return runs(everyTime(text.blank(text.money().map { it.range }))).mapNotNull { (subject(it, raw) as? Subject.Custom)?.name }
    }

    // ---- 항목 하나 읽기 ----

    private fun draft(
        subject: Subject, piece: String, figures: List<Money>, blanked: String, whole: String, order: Order?, account: String,
    ): Draft? {
        // "유튜브랑 넷플릭스 해지했어"의 앞 항목에는 동사가 없다. 문장 전체의 동사를 따른다.
        val part = if (figures.isEmpty() && token.findAll(piece).none { verb.matches(it.value) }) whole else piece
        val time = timing(blanked, now)
        val money = figures.lastOrNull().takeIf { figures.size > 1 && Regex("에서|다가\\s.*(지금|이제|요즘|올려|올렸|늘려|늘렸|줄여|줄였)").containsMatchIn(part) } ?: figures.firstOrNull()
        val after = money?.let { whole.substring(it.range.last + 1) }.orEmpty()
        if (compared.matchesAt(after, 0)) return null
        val step = if (money == null) 0 else stepped(after)
        // "월급 280"과 "월세 650"의 단위는 만 원이다. 카드에서 확인받는다.
        val inTenThousands = money != null && !money.sure && money.amount < 10_000 && money.currency == Currency.KRW &&
            (subject is Subject.Bank || subject is Subject.Custom && fixedName.containsMatchIn(subject.name))
        val base = Draft(Shelf.CHARGE, "", amount = if (inTenThousands) money.amount * 10_000 else money?.amount, currency = money?.currency ?: Currency.KRW, step = step,
            day = time.day, every = time.every, date = time.date, month = time.month)
        return when (subject) {
            is Subject.Service -> charge(base.copy(service = subject.id, name = subscriptionServices.first { it.id == subject.id }.name,
                label = account.ifEmpty { subject.label }, fixed = false), part, whole, order, own = account.isNotEmpty())
            is Subject.Bill -> charge(base.copy(service = fixedBills.getValue(subject.name), name = subject.name, fixed = true), part, whole, order)
            is Subject.Custom -> when {
                debt.containsMatchIn(subject.name) && owed.containsMatchIn(part) && !monthly.containsMatchIn(part) ->
                    asset(base.copy(shelf = Shelf.ASSET, name = subject.name, asset = AssetKind.LOAN), part, order)
                sends.containsMatchIn(part) && money != null -> bank(base.copy(shelf = Shelf.PLAN, name = subject.name, bank = BankKind.TRANSFER), part, order)
                incoming.containsMatchIn(part) || earned.containsMatchIn(subject.name) -> bank(base.copy(shelf = Shelf.PLAN, name = subject.name, bank = BankKind.DEPOSIT), part, order)
                subject.toPerson && (money != null || order != null) ->
                    bank(base.copy(shelf = Shelf.PLAN, name = subject.name, bank = BankKind.TRANSFER), part, order)
                else -> charge(base.copy(name = subject.name, fixed = fixedName.containsMatchIn(subject.name)), part, whole, order)
            }
            is Subject.Own -> when (subject.shelf) {
                Shelf.CHARGE -> charges.first { it.id == subject.id }.let { item ->
                    charge(base.copy(service = item.service, name = item.name, label = item.label, fixed = item.fixed, target = item.id), part, whole, order)
                }
                Shelf.PLAN -> plans.first { it.id == subject.id }.let { item ->
                    val held = when (item.kind) { BankKind.SAVINGS -> AssetKind.SAVINGS; BankKind.CMA -> AssetKind.CMA; else -> null }
                    // "여행 적금 만기 내년 6월 30일"은 매달 넣는 날을 바꾸라는 말이 아니라 모아 둔 돈의 만기다.
                    if (held != null && "만기" in part && (base.date != null || base.month != null)) asset(base.copy(shelf = Shelf.ASSET, name = item.label, asset = held), part, order)
                    else bank(base.copy(shelf = Shelf.PLAN, name = item.label, bank = item.kind, target = item.id), part, order)
                }
                else -> assets.first { it.name == subject.id }.let { item ->
                    asset(base.copy(shelf = Shelf.ASSET, name = item.name, asset = item.kind, target = item.name), part, order)
                }
            }
            is Subject.Bank -> money(subject, base, part, whole, order)
        }
    }

    /** 금액 바로 뒤의 말이 오르거나 내린 폭을 뜻하는지. */
    private fun stepped(after: String) = when {
        Regex("\\s*(으로|로)").matchesAt(after, 0) -> 0
        Regex("\\s*(을|를|씩|이|만)?\\s*(더|추가로|올랐|올렸|올려|오른|인상|늘었|늘려|보탰|벌었)").matchesAt(after, 0) -> 1
        Regex("\\s*(을|를|씩|이|만)?\\s*(내렸|내려|내린|낮춰|깎|인하|줄었|줄여|뺐|썼|갚|상환|할인|찾았|덜|싸졌)").matchesAt(after, 0) -> -1
        else -> 0
    }

    private fun charge(draft: Draft, part: String, whole: String, order: Order?, own: Boolean = false): Draft? {
        val trial = Regex("무료\\s*(체험|이용|기간)|체험\\s*(중|시작|기간)|(한|두|세|첫)\\s*달\\s*(은\\s*)?무료|공짜").containsMatchIn(part)
        val included = draft.amount == null && Regex("포함").containsMatchIn(part) && draft.fixed == false
        var next = registered(draft.copy(trial = trial, included = included), whole, own)
        val exists = next.target != null || next.options.isNotEmpty()
        // "헬스장 12개월 60만원 끊었어"는 해지가 아니라 등록이다.
        val bought = draft.amount != null && "끊" in part && !Regex("해지|취소|탈퇴").containsMatchIn(part)
        if (bought && next.every == null) period.find(part)?.let { found -> next = next.copy(every = found.groupValues[1].toInt().let { if (it == 1) 12 else it }) }
        if (stopped.containsMatchIn(part) && !bought) return ended(next, part)
        if (order == Order.REMOVE) return next.copy(deed = Deed.REMOVE)
        if (order == Order.CHANGE || Regex("올랐|내렸|바뀌|바뀐|바꼈").containsMatchIn(part)) next = next.copy(wants = wanted(part))
        val figure = next.amount != null || next.day != null || next.date != null
        val regular = next.every != null || next.day != null || trial || Regex("구독|정기|자동|고정비|나가|빠져|내고").containsMatchIn(part)
        val began = Regex("구독\\s*(했|시작|중|하고|해$)|가입\\s*했|시작\\s*했|새로|쓰고\\s*있|이용\\s*(중|하고)").containsMatchIn(part)
        return when {
            exists && (figure || next.every != null && Regex("바꿨|바꾼|바뀌|바뀐|전환|갈아|로\\s*결제|내기로").containsMatchIn(part) || included || trial || next.wants != null || next.options.isNotEmpty() && order != null) -> next
            exists -> next.takeIf { order != null }
            // "연 단위로 바꿔줘"는 적어 둔 것도 새 금액도 아니다. 모르는 말을 이름으로 삼아 금액을 되묻지 않는다.
            order == Order.CHANGE && draft.service == CUSTOM_SERVICE && !figure && next.every == null -> null
            order != null || included -> next
            draft.service != CUSTOM_SERVICE -> next.takeIf { figure || trial || began }
            next.amount == null -> next.takeIf { !Regex("오늘|내일|모레|어제").containsMatchIn(part) && (it.fixed == true && (it.day != null || it.date != null) || it.day != null && (it.every != null || whole.money().isNotEmpty())) }
            (next.every ?: 1) > 1 -> next
            // "어제 마트에서 3만원 썼어"의 날짜는 결제일이 아니다.
            else -> (!regular && (next.date.let { it == null || it <= now } || spent.containsMatchIn(part))).let { next.copy(once = it, date = next.date.takeIf { _ -> !it }) }
        }
    }

    /** 이미 등록한 정기지출이면 그것을 가리킨다. 여러 개면 고르지 않고 되묻는다. */
    private fun registered(draft: Draft, whole: String, own: Boolean): Draft {
        if (draft.target != null) return draft
        val mine = charges.filter { if (draft.service == CUSTOM_SERVICE) it.name == draft.name else
            it.service == draft.service || draft.fixed == true && it.fixed && it.name == draft.name }
        val labelled = mine.filter { it.label.isNotEmpty() && it.label == draft.label }
        val another = own || oneMore.containsMatchIn(whole)
        return when {
            labelled.size == 1 -> draft.copy(target = labelled.single().id)
            another && mine.isNotEmpty() -> draft.copy(label = draft.label.ifEmpty { "계정 ${mine.size + 1}" })
            mine.size == 1 -> draft.copy(target = mine.single().id, label = mine.single().label)
            mine.size > 1 -> draft.copy(options = mine.map { it.id }, label = "")
            else -> draft
        }
    }

    /** 해지했다고 말한 항목. 해지 안내가 없는 항목이면 기록에서 지울지 묻는다. */
    private fun ended(draft: Draft, part: String): Draft? = when {
        draft.service in IntentModel.serviceAliases -> draft.copy(deed = Deed.STOP, amount = null,
            channel = channelIn(part, draft.service) ?: records.filter { it.serviceId == draft.service }.map { it.channel }.distinct().singleOrNull() ?: BillingChannel.UNKNOWN,
            // "어제 해지했어"의 날짜는 신청일이다. 다음 결제일은 등록한 일정에서 찾거나 되묻는다.
            requested = requestedDay(part),
            every = null, day = null, date = charges.filter { it.id == draft.target }.firstNotNullOfOrNull { it.next }?.let(LocalDate::ofEpochDay),
            month = null, options = emptyList(), fixed = false)
        draft.target != null || draft.options.isNotEmpty() -> draft.copy(deed = Deed.REMOVE)
        else -> null
    }

    /** 이미 해지했다는 말 앞에서 날짜 하나만 읽는다. 청구일이나 여러 날짜를 신청일로 추측하지 않는다. */
    private fun requestedDay(part: String): Long? {
        val before = part.take(stopped.find(part)?.range?.first ?: return null)
        if (Regex("결제일|납부일|청구일|갱신일|가입일|예정일|만기일|승인일|작년|지난\\s*해").containsMatchIn(before)) return null
        val time = timing(before, now, completed = true)
        val date = time.date ?: return null
        if (date > now || time.every != null) return null
        // ‘어제 결제한 넷플릭스’와 ‘이미 결제한 넷플릭스 어제 해지했어’를 구분한다.
        val whenSaid = time.dayAt ?: return null
        if (Regex("결제|납부|청구|갱신|가입|예정|만기|승인").containsMatchIn(before.substring(whenSaid.last + 1))) return null
        val other = timing(time.rest, now)
        if (other.dayAt != null || other.monthAt != null) return null
        return date.toEpochDay()
    }

    private fun wanted(part: String) = if (Regex("날짜|결제일|납부일|이체일|납입일|월급날|며칠").containsMatchIn(part)) Slot.DAY else Slot.AMOUNT

    private fun money(subject: Subject.Bank, base: Draft, part: String, whole: String, order: Order?): Draft? {
        val regular = monthly.containsMatchIn(part) || base.every != null || base.day != null && "만기" !in part || Regex("씩|납입|자동이체|넣고|붓").containsMatchIn(part)
        // "매달 넣고 있어"는 가진 돈이 아니라 넣는 돈이다.
        val held = heldWords.containsMatchIn(part.replace(going, " "))
        val name = subject.name
        val plan = base.copy(shelf = Shelf.PLAN, name = name)
        val asset = base.copy(shelf = Shelf.ASSET, name = name)
        return when (subject.word) {
            Word.SALARY -> bank(plan.copy(bank = BankKind.SALARY), part, order)
            Word.SAVINGS, Word.CMA -> {
                val savings = subject.word == Word.SAVINGS
                val asPlan = plan.copy(bank = if (savings) BankKind.SAVINGS else BankKind.CMA)
                val asAsset = asset.copy(asset = if (savings) AssetKind.SAVINGS else AssetKind.CMA)
                val planned = plans.any { it.kind == asPlan.bank }
                val kept = assets.any { it.kind == asAsset.asset }
                when {
                    done.containsMatchIn(part) && planned && !regular -> bank(asPlan, part, order)
                    held && !regular -> asset(asAsset, part, order)
                    regular && !held -> bank(asPlan, part, order)
                    planned && !kept -> bank(asPlan, part, order)
                    kept && !planned -> asset(asAsset, part, order)
                    base.amount == null -> if (regular && order != null) bank(asPlan, part, order) else null
                    else -> asPlan.copy(asset = asAsset.asset, unclear = true)
                }
            }
            Word.DEPOSIT -> asset(asset.copy(asset = AssetKind.DEPOSIT), part, order)
            Word.INVEST -> if (regular) bank(plan.copy(bank = BankKind.TRANSFER), part, order) else asset(asset.copy(asset = AssetKind.INVEST), part, order)
            Word.CASH -> if (regular) bank(plan.copy(bank = BankKind.TRANSFER), part, order) else asset(asset.copy(asset = AssetKind.CASH), part, order)
            Word.LOAN -> if (regular && !held) charge(base.copy(name = "$name 상환", fixed = true), part, whole, order)
                else asset(asset.copy(asset = AssetKind.LOAN), part, order)
            Word.TRANSFER -> bank(plan.copy(bank = if (incoming.containsMatchIn(part)) BankKind.DEPOSIT else BankKind.TRANSFER), part, order)
        }
    }

    private fun bank(draft: Draft, part: String, order: Order?): Draft? {
        val day = draft.day ?: draft.date?.dayOfMonth
        var next = retarget(draft.copy(day = day, date = null, every = null), part)
        val exists = next.target != null || next.options.isNotEmpty()
        if (order == Order.REMOVE) return next.copy(deed = Deed.REMOVE)
        val changing = order == Order.CHANGE || Regex("올랐|내렸|바뀌|바뀐|바꼈").containsMatchIn(part)
        if (exists && !changing && order == null && done.containsMatchIn(part)) return next.copy(deed = Deed.CHECK)
        if (changing) next = next.copy(wants = wanted(part))
        return next.takeIf { it.amount != null || it.day != null || order != null }
    }

    private fun asset(draft: Draft, part: String, order: Order?): Draft? {
        val paidOff = draft.asset == AssetKind.LOAN && Regex("다\\s*갚|상환\\s*(완료|끝)|완납").containsMatchIn(part)
        // 만기라고 하지 않은 날짜는 언제 확인했는지를 말한 것이다.
        val dated = "만기" in part || Regex("(까지|끝)").containsMatchIn(part) && draft.asset?.matures == true && (draft.date != null || draft.day != null)
        var next = retarget(draft.copy(day = null, every = null, date = when {
            !dated -> null
            draft.date != null -> draft.date
            draft.day != null -> now.withDayOfMonth(minOf(draft.day, now.lengthOfMonth())).let { if (it < now) it.plusMonths(1) else it }
            else -> null
        }, wants = if (dated && draft.date == null && draft.day == null) Slot.DATE else null), part)
        if (order == Order.REMOVE) return next.copy(deed = Deed.REMOVE)
        if (paidOff && next.target != null) return next.copy(amount = 0, step = 0)
        if (Regex("더\\s*(넣|모|입금|저축)").containsMatchIn(part) && next.amount != null) next = next.copy(step = 1)
        if (order == Order.CHANGE && next.wants == null) next = next.copy(wants = Slot.AMOUNT)
        if (next.step != 0 && next.target == null && next.options.isEmpty()) next = next.copy(step = 0)
        return next.takeIf { it.amount != null || it.date != null || order != null || it.wants != null && it.target != null }
    }

    /** 이름과 종류로 이미 있는 기록을 찾는다. 여러 개면 고르지 않고 되묻는다. */
    private fun retarget(draft: Draft, part: String): Draft {
        if (draft.target != null) return draft
        // "적금 하나 더 들었어"는 이미 있는 적금을 고치라는 말이 아니다.
        val generic = draft.name in genericWords && !oneMore.containsMatchIn(part)
        val (same, all) = when (draft.shelf) {
            Shelf.PLAN -> plans.filter { it.kind == draft.bank }.let { all -> all.filter { sameName(it.label, draft.name) }.map { it.id } to all.map { it.id } }
            Shelf.ASSET -> assets.filter { it.amount > 0 }.let { all ->
                all.filter { sameName(it.name, draft.name) }.map { it.name } to all.filter { it.kind == draft.asset }.map { it.name } }
            else -> return draft
        }
        return when {
            // 같은 이름으로 하나 더 들었으면 있던 기록을 덮어쓰지 않고 번호를 붙인다.
            same.isNotEmpty() && oneMore.containsMatchIn(part) -> draft.copy(name = (2..99).map { "${draft.name} $it" }.first { name -> plans.none { sameName(it.label, name) } && assets.none { sameName(it.name, name) } })
            same.size == 1 -> draft.copy(target = same.single())
            !generic || all.isEmpty() -> draft
            all.size == 1 -> draft.copy(target = all.single())
            else -> draft.copy(options = all)
        }
    }

    private fun sameName(a: String, b: String) = IntentModel.compactQuery(a) == IntentModel.compactQuery(b)

    // ---- 바깥에 맡기기 ----

    /** 밖으로 보낼 문장을 만든다. 가리지 못한 숫자가 하나라도 남으면 null이다. */
    fun mask(raw: String): MaskedSentence? {
        // 대괄호는 가린 자리를 나타내는 데만 쓴다.
        val said = raw.replace('[', ' ').replace(']', ' ').replace(spaces, " ").trim()
        val text = tenThousands(datesInDigits(daysApart(said.lowercase())).replace("마넌", "만원").replace("처넌", "천원"))
        class Piece(val range: IntRange, val kind: String, val value: Any)
        val pieces = text.money().mapTo(mutableListOf()) { Piece(it.range, "금액", it) }
        var rest = text.blank(pieces.map { it.range })
        val every = mutableListOf<Int>()
        repeat(16) {
            val time = timing(rest, now)
            // "3개월 20만원에"는 금액을 지운 자리까지 한 덩어리로 읽힌다. 이미 가린 자리(빈칸 둘 이상) 앞까지만 가린다.
            var before = rest
            fun IntRange.clipped() = first until first + before.substring(this).substringBefore("  ").trimEnd().length
            time.everyAt?.let { whole ->
                every += time.every!!
                val at = whole.clipped()
                val split = before.substring(whole).trimEnd().contains("  ")
                before = before.blank(listOf(whole))
                // "3개월마다"의 숫자는 말로 바꾼다. "매달"처럼 숫자가 없는 말은 그대로 둔다.
                if (at.first == at.last || text.substring(at).any { it.isDigit() }) pieces += Piece(at, "", (if (split) spanWords else cycleWords).getValue(time.every))
            }
            time.dayAt?.let {
                pieces += Piece(it.clipped(), "날짜", Moment(time.day, time.date))
                before = before.blank(listOf(it))
            }
            time.monthAt?.let { pieces += Piece(it.clipped(), "날짜", Moment(month = time.month)) }
            rest = time.rest
        }
        fun IntRange.meets(other: IntRange) = first <= other.last && other.first <= last
        for (place in text.places(ownWords) + text.words(shortWords)) {
            val met = pieces.filter { it.range.meets(place) }
            // "5월 이사 자금"의 "5월"은 날짜가 아니라 이름이다. "적금 2만원"의 "적금 2"처럼 값의 일부만 겹치면 값으로 본다.
            if (met.any { it.kind == "항목" || it.range.first < place.first || it.range.last > place.last }) continue
            pieces -= met.toSet()
            pieces += Piece(place, "항목", text.substring(place))
        }
        val covered = text.blank(pieces.map { it.range })
        // "오만이천"이나 "공일공"처럼 길게 읽은 숫자는 어디까지가 한 값인지 알 수 없다.
        if (spokenNumber.containsMatchIn(covered)) return null
        for (found in anyDigits.findAll(covered)) {
            if (found.value.length > 4) return null
            pieces += Piece(found.range, "숫자", found.value)
        }
        for (found in brokenAmount.findAll(covered)) pieces += Piece(found.range, "숫자", found.value)
        val marks = mutableMapOf<String, String>()
        val values = mutableMapOf<String, MutableList<Any>>()
        val masked = StringBuilder()
        var at = 0
        for (piece in pieces.sortedBy { it.range.first }) {
            masked.append(text, at, piece.range.first)
            if (piece.kind.isEmpty()) masked.append(piece.value) else {
                val same = values.getOrPut(piece.kind) { mutableListOf() }
                val known = if (piece.value is String) same.indexOf(piece.value) else -1
                if (known < 0) same += piece.value
                val mark = "[${piece.kind}${if (known < 0) same.size else known + 1}]"
                if (piece.value is String) marks[mark] = piece.value
                masked.append(mark)
            }
            at = piece.range.last + 1
        }
        masked.append(text, at, text.length)
        val left = text.blank(pieces.map { it.range })
        if (left.any { it.isDigit() } || PrivateInput.mayContainSecret(left)) return null
        return MaskedSentence(masked.toString(), said, text, values["금액"].orEmpty().map { it as Money }, values["날짜"].orEmpty().map { it as Moment }, every.distinct(), marks)
            .takeIf { it.amounts.size <= RecordCode.MAX && it.days.size <= RecordCode.MAX }
    }

    /** 직접 지은 이름이나 금액처럼 읽은 숫자가 있는 말인지. */
    fun holdsPrivate(raw: String): Boolean {
        val text = raw.lowercase()
        return text.places(ownWords).isNotEmpty() || text.words(shortWords + nameParts).isNotEmpty() || spokenNumber.containsMatchIn(text) || brokenAmount.containsMatchIn(text)
    }

    private val ownNames by lazy { charges.flatMap { listOf(it.name, it.label) } + plans.map { it.label } + assets.map { it.name } + goals.map { it.title } + otherNames.filterNot { IntentModel.supportsScope(it) } }
    private val shared by lazy { (IntentModel.serviceAliases.values.flatten() + fixedBills.keys + (plainWords + genericWords + commonLabels).map(IntentModel::compactQuery)).toSet() }

    /**
     * 이름을 줄여 부른 말. "별빛정신과의원"의 "별빛정신과", "헬스장"의 "헬스"다.
     * 답할 때 이렇게 불러도 알아듣는 만큼 밖으로 보낼 때도 알아본다. 누구나 쓰는 말만 남으면 이름으로 보지 않는다.
     */
    val shortWords by lazy {
        ownWords.flatMap { name -> (1 until name.length).map(name::dropLast).filter { it.length >= 4 || it.length == 3 && name.length <= 5 } + listOfNotNull(name.dropLast(1).takeIf { name.length >= 3 && name.last() in "장비료" }) }.telling() - nameParts.toSet()
    }
    /** 여러 낱말로 지은 이름의 한 낱말. "장모님 용돈"의 "장모님"이다. 어느 기록인지 정해지지 않으므로 가려서 보내지 않고 아예 보내지 않는다. */
    val nameParts by lazy { ownNames.flatMap { name -> name.split(' ').let { words -> words + words.indices.map { words.take(it + 1).joinToString("") } } }.map(IntentModel::compactQuery).filter { it.length >= 3 }.telling() }
    private fun List<String>.telling() = distinct().filter { word -> word.any { it.isLetter() } && word !in shared && word !in ownWords && !plainWord(word) && !IntentModel.supportsScope(word) }.sortedByDescending { it.length }

    /** 사용자가 직접 붙인 이름과 결제 알림에서 읽은 가맹점. 지점을 빼고 불러도 같은 이름이다. 서비스와 고정비의 정해진 이름, "월급"처럼 종류를 뜻하는 말은 누구나 쓰므로 가리지 않는다. */
    val ownWords by lazy {
        ownNames.flatMap { listOf(it, it.replace(branch, "")) }.map(IntentModel::compactQuery).distinct()
            .filter { name -> name.any { it.isLetter() } && name !in shared }.sortedByDescending { it.length }
    }

    /**
     * 바깥에서 고른 종류와 번호에 휴대폰의 금액과 날짜를 채운다. 저장하지 않고 평소처럼 되묻거나 확인 카드를 만든다.
     * 문장에 없는 이름이나 없는 번호가 하나라도 있으면 전부 버리고 null을 돌려준다.
     */
    fun fill(masked: MaskedSentence, codes: List<RecordCode>): ConversationReply? {
        if (codes.isEmpty() || codes.size > RecordCode.MAX) return null
        val all = codes.map { filled(masked, it, alone = codes.size == 1) ?: return null }
        // 냈다는 표시는 입출금 일정에만 있다. "통신비 나갔어"는 결제 알림이나 명세서로 확인한다.
        val drafts = all.filterNot { it.deed == Deed.CHECK && it.shelf != Shelf.PLAN }
        if (drafts.isEmpty()) return ConversationReply(Reply("이 항목은 냈다고 따로 표시하지 않아요", "월급과 적금처럼 등록한 입출금 일정만 확인 완료로 적을 수 있어요.", AssistantLink.BankPlans), null)
        val found = present(drafts)
        val spare = masked.amounts.filterIndexed { index, _ -> codes.none { it.amount == index + 1 } }
        return if (spare.isEmpty() || found.reply.cards.isEmpty()) found else found.copy(reply = found.reply.copy(
            detail = "말한 금액 가운데 ${spare.joinToString(", ") { it.currency.format(it.amount) }}은 카드에 쓰지 않았어요. 맞는지 확인해 주세요.\n${found.reply.detail}"))
    }

    private fun filled(masked: MaskedSentence, code: RecordCode, alone: Boolean): Draft? {
        val money = code.amount?.let { masked.amounts.getOrNull(it - 1) ?: return null }
        val time = code.date?.let { masked.days.getOrNull(it - 1) ?: return null } ?: Moment()
        // 주기는 휴대폰도 읽는다. 둘이 다르면 휴대폰이 문장에서 찾은 것만 쓴다.
        val every = if (masked.every.isEmpty() || code.every in masked.every) code.every else masked.every.singleOrNull()?.takeIf { alone }
        val said = masked.nameIn(code.name) ?: return null
        val bank = bankKinds[code.kind]
        val asset = assetKinds[code.kind]
        val run = runs(everydayKeeping(said, ownWords.filter { it.length > 1 }).lowercase()).firstOrNull()
        // "전세 대출 이자 21만원"은 대출 잔액이 아니라 다른 항목이다.
        val apart = extended(said, masked.said).takeIf { asset == null }
        val subject = if (apart != null) Subject.Custom(apart, false) else run?.let { subject(it, masked.said) }
        val fixed = code.kind == "bill" || subject is Subject.Custom && fixedName.containsMatchIn(subject.name)
        val name = when (subject) {
            // 바깥에서 고른 이름이 온전하면 낱말을 덜어 내지 않는다.
            is Subject.Custom -> if (apart == null && said.startsWith(subject.name, ignoreCase = true)) spelled(said, masked.said) else subject.name
            is Subject.Bank -> subject.name
            else -> spelled(said, masked.said)
        }.takeIf { usable(it, MAX_LABEL) }
        val small = money != null && !money.sure && money.amount < 10_000 && money.currency == Currency.KRW && (bank != null || asset != null || fixed)
        val base = Draft(Shelf.CHARGE, "", amount = if (small) money.amount * 10_000 else money?.amount, currency = money?.currency ?: Currency.KRW, step = code.change,
            day = time.day, date = time.date, month = time.month, every = every, trial = code.trial)
        val draft = when {
            code.kind == "goal" -> {
                val old = goals.filter { it.target != null && it.deadline != null }.let { all -> all.filter { name != null && sameName(it.title, name) }.ifEmpty { all.filter { code.act != "add" } } }.singleOrNull()
                base.copy(shelf = Shelf.GOAL, name = old?.title ?: name ?: NEW_GOAL, target = old?.id, month = time.month ?: time.date?.let(YearMonth::from), day = null, date = null, every = null, step = 0)
            }
            subject is Subject.Own && subject.shelf == Shelf.PLAN -> plans.first { it.id == subject.id }.let { base.copy(shelf = Shelf.PLAN, name = it.label, bank = it.kind, target = it.id) }
            subject is Subject.Own && subject.shelf == Shelf.ASSET -> assets.first { it.name == subject.id }.let { base.copy(shelf = Shelf.ASSET, name = it.name, asset = it.kind, target = it.name) }
            subject is Subject.Own -> charges.first { it.id == subject.id }.let { base.copy(service = it.service, name = it.name, label = it.label, fixed = it.fixed, target = it.id) }
            bank != null -> retarget(base.copy(shelf = Shelf.PLAN, name = name ?: bankWords.getValue(bank), bank = bank), masked.read)
            asset != null -> retarget(base.copy(shelf = Shelf.ASSET, name = name ?: asset.label, asset = asset), masked.read)
            subject is Subject.Service -> registered(base.copy(service = subject.id, name = subscriptionServices.first { it.id == subject.id }.name, label = subject.label, fixed = false), masked.read, own = false)
            subject is Subject.Bill -> registered(base.copy(service = fixedBills.getValue(subject.name), name = subject.name, fixed = true), masked.read, own = false)
            name != null -> registered(base.copy(name = if (subject is Subject.Bank && subject.word == Word.LOAN) "$name 상환" else name, fixed = fixed), masked.read, own = false)
            else -> return null
        }
            .let { found ->
                // 계정이 여럿이면 문장에서 말한 계정을 고른다. 말하지 않았으면 되묻는다.
                val picked = if (alone) found.options.filter { id -> charges.any { it.id == id && it.label.length >= 2 && it.label.lowercase() in masked.read } }.singleOrNull() else null
                if (picked == null) found else found.copy(target = picked, options = emptyList(), label = charges.first { it.id == picked }.label)
            }
        val known = draft.target != null || draft.options.isNotEmpty()
        // 이미 있는 기록이면 "3천원 올랐어"의 "올랐어"는 휴대폰이 먼저 읽는다.
        val step = if (known && money != null) stepped(masked.read.substring(money.range.last + 1)).takeIf { it != 0 } ?: code.change else code.change
        val written = when (draft.shelf) {
            // 등록하지 않은 항목이 "3천원 올랐어"라면 지금 금액을 모른다.
            Shelf.CHARGE -> if (!known && step != 0) draft.copy(amount = null, step = 0) else draft.copy(step = step)
            Shelf.PLAN -> draft.copy(day = time.day ?: time.date?.dayOfMonth, date = null, every = null, trial = false).let { if (!known && step != 0) it.copy(amount = null, step = 0) else it.copy(step = step) }
            Shelf.ASSET -> draft.copy(day = null, every = null, trial = false, step = if (known) step else 0,
                date = time.date ?: time.day?.let { day -> now.withDayOfMonth(minOf(day, now.lengthOfMonth())).let { if (it < now) it.plusMonths(1) else it } })
            Shelf.GOAL, Shelf.TASK -> draft
        }
        return when (code.act) {
            "add" -> written
            "change" -> written.copy(wants = Slot.AMOUNT)
            "remove" -> written.copy(deed = Deed.REMOVE)
            "stop" -> if (written.shelf == Shelf.CHARGE) ended(written, masked.read) else null
            "paid" -> written.copy(deed = Deed.CHECK)
            else -> null
        }
    }

    /** "전세 대출" 바로 뒤에 "이자"처럼 다른 항목으로 만드는 말이 있으면 그 말까지 붙인 이름. */
    private fun extended(name: String, raw: String) = Regex(Regex.escape(name) + "\\s*(이자|원리금|상환금|납입금|수수료)", RegexOption.IGNORE_CASE).find(raw)?.value

    // ---- 되묻기와 확인 카드 ----

    private fun missing(draft: Draft): Slot? {
        if (draft.unclear) return Slot.SHELF
        if (draft.target == null && draft.options.isNotEmpty()) return Slot.WHICH
        val item = charges.find { it.id == draft.target && draft.shelf == Shelf.CHARGE }
        val every = draft.every ?: item?.every ?: 1
        return when {
            draft.deed == Deed.STOP -> if (draft.date == null) Slot.DATE else null
            draft.deed != Deed.WRITE -> null
            draft.shelf == Shelf.GOAL -> when {
                draft.target != null -> draft.wants.takeIf { draft.amount == null && draft.month == null }
                draft.amount == null -> Slot.AMOUNT
                else -> if (draft.month == null) Slot.DATE else null
            }
            // 포함된 구독은 따로 내던 금액과 결제일이 없어 새로 등록할 때처럼 묻는다.
            draft.target != null && item?.included != true -> when {
                draft.shelf == Shelf.CHARGE && draft.every != null && draft.every > 1 && draft.every != item?.every && draft.date == null -> Slot.DATE
                draft.amount == null && draft.day == null && draft.date == null && draft.every == null && !draft.included -> draft.wants
                else -> null
            }
            draft.shelf == Shelf.ASSET -> if (draft.amount == null) Slot.AMOUNT else draft.wants.takeIf { it == Slot.DATE && draft.date == null }
            draft.included -> null
            draft.amount == null -> Slot.AMOUNT
            draft.shelf == Shelf.CHARGE && (every > 1 || draft.trial) -> if (draft.date == null) Slot.DATE else null
            else -> if (draft.day == null && draft.date == null) Slot.DAY else null
        }
    }

    private fun optionName(draft: Draft, id: String) = when (draft.shelf) {
        Shelf.CHARGE -> charges.first { it.id == id }.title
        Shelf.PLAN -> plans.first { it.id == id }.let { plan -> if (plans.count { it.label == plan.label } > 1) "${plan.label} ${plan.day}일" else plan.label }
        Shelf.ASSET, Shelf.TASK -> id
        Shelf.GOAL -> goals.first { it.id == id }.title
    }

    fun present(drafts: List<Draft>): ConversationReply {
        val gone = drafts.filter { it.target == null && it.options.isEmpty() && it.deed in setOf(Deed.REMOVE, Deed.CHECK) }
        if (gone.isNotEmpty()) return ConversationReply(Reply("등록한 ${gone.first().title()} 기록이 없어요",
            "이름이 다르게 적혀 있을 수 있어요. 목록에서 확인해 주세요.", gone.first().screen()), null)
        for ((index, draft) in drafts.withIndex()) {
            val slot = missing(draft) ?: continue
            val (title, detail, choices) = ask(draft, slot)
            val others = if (drafts.size > 1) "\n${drafts.size}건 가운데 ${index + 1}번째예요." else ""
            return ConversationReply(Reply(title, detail + others, choices = choices), Topic.Talk(drafts, slot))
        }
        for (draft in drafts) tooMuch(draft)?.let { return ConversationReply(it, null) }
        val cards = drafts.mapNotNull(::card)
        if (cards.isEmpty()) return ConversationReply(Reply(if (drafts.size > 1) "이미 모두 그렇게 기록돼 있어요" else
            if (drafts.single().deed == Deed.CHECK) "이미 이번 달 확인으로 적혀 있어요" else "이미 그렇게 기록돼 있어요",
            "바꿀 금액이나 날짜를 말해 주세요.", drafts.first().screen()), null)
        val deeds = drafts.map { it.deed }.distinct()
        val changes = drafts.all { it.target != null }
        val title = when {
            cards.size > 1 -> if (deeds == listOf(Deed.REMOVE)) "${cards.size}건을 지울까요?" else "${cards.size}건을 이렇게 기록할까요?"
            deeds.single() == Deed.REMOVE -> "이 기록을 지울까요?"
            deeds.single() == Deed.CHECK -> "이번 달 확인으로 적을까요?"
            deeds.single() == Deed.STOP -> "해지 신청을 기록할까요?"
            changes -> "이렇게 바꿀까요?"
            else -> "이렇게 기록할까요?"
        }
        return ConversationReply(Reply(title, notes(drafts), cards = cards), Topic.Talk(drafts, null))
    }

    private fun notes(drafts: List<Draft>): String {
        val single = drafts.singleOrNull()
        return when {
            drafts.all { it.deed == Deed.REMOVE } && single == null -> "앱의 기록만 지워요. 실제 구독이나 이체는 그대로예요."
            single == null -> "기록하기를 누르기 전에는 저장하지 않아요. 틀린 것이 있으면 ‘통신비는 45,000원’처럼 말해 주세요."
            single.deed == Deed.REMOVE -> if (single.shelf == Shelf.CHARGE) "앱의 기록만 지워요. 실제 구독이나 자동이체는 결제처에서 따로 해지해야 해요." else "앱의 기록만 지워요. 실제 계좌와 이체는 바뀌지 않아요."
            single.deed == Deed.CHECK -> {
                val plan = plans.first { it.id == single.target }
                "직접 확인했다는 표시예요." + if (single.amount != null && single.amount != plan.amount)
                    " 매달 예정액 ${won(plan.amount)}은 그대로 둬요. 바꾸려면 ‘${plan.label} ${won(single.amount)}으로 바꿔줘’라고 말해 주세요." else ""
            }
            single.deed == Deed.STOP -> "다음 결제일이 지나면 청구되지 않았는지 확인하도록 알려드려요. 실제 해지는 결제처에서 완료 안내를 확인하세요." +
                if (single.channel == BillingChannel.UNKNOWN) " 결제처를 알면 ‘App Store에서 결제했어’처럼 말해 주세요." else ""
            single.shelf == Shelf.PLAN -> "매달 확인할 일정으로 적어요. 실제 이체는 은행 앱에서 예약해야 해요."
            single.shelf == Shelf.ASSET -> "직접 적는 금액이에요. 계좌에서 읽어 오지 않아요."
            single.shelf == Shelf.GOAL -> if (single.target != null) "모은 금액은 그대로 두고 목표만 바꿔요." else if (plans.any { (it.kind == BankKind.SAVINGS || it.kind == BankKind.CMA) && it.id !in linked })
                "매달 납입을 확인하면 진행 상황에 더해요. 이어 둘 일정은 목표 화면에서 바꿀 수 있어요."
            else "‘적금 30만원 매달 10일’처럼 모으는 일정을 적고 목표 화면에서 연결하면 진행 상황을 계산해요."
            single.target != null && single.service != CUSTOM_SERVICE && single.wants == null ->
                "이미 등록한 ${single.title()}의 내용을 바꿔요. 다른 계정이면 ‘하나 더 추가’라고 말해 주세요."
            single.target == null && single.service == CUSTOM_SERVICE -> "처음 보는 이름이라 말한 그대로 적었어요. 틀렸으면 ‘이름은 …’처럼 고쳐 주세요."
            else -> "기록하기를 누르기 전에는 저장하지 않아요. 틀린 것이 있으면 ‘아니 18,000원’처럼 말해 주세요."
        }
    }

    private fun Draft.title() = if (label.isEmpty()) name else "$name · $label"
    private fun Draft.screen(): AssistantLink = when (shelf) {
        Shelf.CHARGE -> if (fixed == true) AssistantLink.Fixed else AssistantLink.Subscriptions
        Shelf.PLAN -> AssistantLink.BankPlans
        Shelf.ASSET -> AssistantLink.Assets
        Shelf.GOAL -> AssistantLink.Goals
        Shelf.TASK -> AssistantLink.CheckSchedule()
    }

    private fun ask(draft: Draft, slot: Slot): Triple<String, String, List<String>> {
        val name = draft.title()
        return when (slot) {
            Slot.SHELF -> Triple("${draft.name} ${won(draft.amount ?: 0)}은 어떤 돈인가요?", "매달 넣는 돈은 일정으로, 모아 둔 돈은 자산으로 적어요.",
                listOf("매달 넣는 돈이야", "지금까지 모은 돈이야"))
            Slot.WHICH -> Triple("어떤 ${draft.name}인가요?", "이름이 비슷한 기록이 ${draft.options.size}개 있어요.", draft.options.map { optionName(draft, it) })
            Slot.AMOUNT -> Triple(when {
                draft.shelf == Shelf.GOAL -> if (draft.target != null) "$name 목표, 얼마로 바꿀까요?" else "$name, 얼마를 모을까요?"
                draft.target != null -> "$name, 얼마로 바꿀까요?"
                draft.shelf == Shelf.ASSET -> "$name, 지금 얼마인가요?"
                draft.shelf == Shelf.PLAN -> "$name, 매달 얼마인가요?"
                draft.trial -> "$name, 체험이 끝나면 얼마씩 나가나요?"
                (draft.every ?: 1) > 1 -> "$name, 한 번에 얼마씩 나가나요?"
                else -> "$name, 매달 얼마씩 나가나요?"
            }, when (draft.shelf) {
                Shelf.CHARGE -> "금액만 말해도 돼요. 예를 들면 17,000원이에요."
                Shelf.PLAN -> "금액만 말해도 돼요. 예를 들면 50만원이에요."
                else -> "금액만 말해도 돼요. 예를 들면 300만원이에요."
            }, emptyList())
            Slot.DAY -> if (draft.once) Triple("한 번 쓴 돈은 아직 말로 적지 못해요",
                (if (detects) "카드로 쓴 돈은 결제 알림에서 모아요. " else "") + "매달 나가는 돈이면 ‘매달 5일’처럼 날짜를 말해 주세요.", emptyList())
            else Triple(when {
                draft.target != null -> "$name, 며칠로 바꿀까요?"
                draft.bank == BankKind.SALARY || draft.bank == BankKind.DEPOSIT -> "$name, 매달 며칠에 들어오나요?"
                draft.shelf == Shelf.PLAN -> "$name, 매달 며칠에 나가나요?"
                else -> "$name, 매달 며칠에 결제되나요?"
            }, "‘5일’이나 ‘말일’처럼 말해 주세요. 매년 나가면 ‘매년 3월 5일’이라고 말하면 돼요.".let { if (draft.shelf == Shelf.PLAN) it.substringBefore(" 매년") else it }, listOf("말일"))
            Slot.DATE -> when {
                draft.deed == Deed.STOP -> Triple("$name, 다음 결제일이 언제였나요?", "그날 청구되지 않았는지 확인할 수 있게 적어 둘게요. ‘1월 5일’처럼 말해 주세요.", emptyList())
                draft.shelf == Shelf.GOAL -> Triple(if (draft.target != null) "$name 목표, 언제까지로 바꿀까요?" else "$name ${won(draft.amount ?: 0)}, 언제까지 모을까요?", "‘내년 6월까지’처럼 말해 주세요.", emptyList())
                draft.shelf == Shelf.ASSET -> if (draft.month != null) Triple("$name 만기, ${draft.month.monthValue}월 며칠인가요?", "‘15일’처럼 말해 주세요.", emptyList())
                    else Triple("$name, 만기일이 언제인가요?", "‘내년 3월 5일’처럼 말해 주세요.", emptyList())
                draft.trial -> Triple("$name, 체험이 끝나고 처음 결제되는 날은 언제인가요?", "‘1월 5일’처럼 말해 주세요.", emptyList())
                else -> Triple("$name, 다음 결제일이 언제인가요?", "매달 나가는 돈이 아니라서 달까지 필요해요. ‘3월 5일’처럼 말해 주세요.", emptyList())
            }
        }
    }

    private fun tooMuch(draft: Draft): Reply? {
        val limit = when (draft.shelf) { Shelf.CHARGE -> 100_000_000L; Shelf.PLAN -> 9_999_999_999L; else -> 999_999_999_999L }
        if (draft.deed != Deed.WRITE || (draft.amount ?: 0) <= limit) return null
        return Reply("금액을 다시 확인해 주세요", "${draft.title()}에 적을 수 있는 금액은 ${draft.currency.format(limit)}까지예요.")
    }

    /** 카드로 보여 줄 내용이 하나도 달라지지 않으면 null이다. */
    private fun card(draft: Draft): Card? = when (draft.deed) {
        Deed.REMOVE -> Card(Entry.Remove(draft.shelf, draft.target!!), optionName(draft, draft.target), listOf("지우기" to when (draft.shelf) {
            Shelf.CHARGE -> charges.first { it.id == draft.target }.rate
            Shelf.PLAN -> plans.first { it.id == draft.target }.let { "매월 ${it.day}일 ${won(it.amount)}" }
            Shelf.ASSET -> won(assets.first { it.name == draft.target }.amount)
            Shelf.GOAL -> goals.first { it.id == draft.target }.let { goal -> if (goal.target != null && goal.deadline != null) "${won(goal.target)} · ${until(goal.deadline)}" else "목표" }
            Shelf.TASK -> "할 일"
        }))
        Deed.CHECK -> plans.first { it.id == draft.target }.takeIf { it.checkedMonth != thisMonth.toString() }?.let {
            Card(Entry.Check(it.id), it.label, listOf("${now.monthValue}월 ${it.day.coerceAtMost(now.lengthOfMonth())}일" to "${won(it.amount)} 확인 완료")) }
        Deed.STOP -> {
            val requested = draft.requested ?: today
            val due = draft.date!!.toEpochDay().coerceAtLeast(today)
            Card(Entry.Stop(draft.service, draft.channel!!, requested, due), draft.name, listOf(
                "결제처" to if (draft.channel == BillingChannel.UNKNOWN) "아직 모름" else draft.channel.label,
                "해지 신청일" to if (requested == today) "오늘" else date(requested), "확인할 날" to date(due)))
        }
        Deed.WRITE -> when (draft.shelf) {
            Shelf.CHARGE -> chargeCard(draft)
            Shelf.PLAN -> planCard(draft)
            Shelf.ASSET -> assetCard(draft)
            Shelf.GOAL -> goalCard(draft)
            Shelf.TASK -> null
        }
    }

    private fun goalCard(draft: Draft): Card? {
        val old = goals.find { it.id == draft.target }
        if (old != null) {
            val target = old.target!!
            val deadline = old.deadline!!
            val amount = draft.amount?.takeIf { it != target }
            val month = draft.month?.takeIf { it != deadline }
            if (amount == null && month == null) return null
            return Card(Entry.Goal(old.title, amount ?: target, month ?: deadline, old.planIds, old.id), old.title, listOfNotNull(
                amount?.let { "목표 금액" to "${won(target)} → ${won(it)}" }, month?.let { "기한" to "${until(deadline)} → ${until(it)}" }))
        }
        val saving = plans.filter { (it.kind == BankKind.SAVINGS || it.kind == BankKind.CMA) && it.id !in linked }
        return Card(Entry.Goal(draft.name, draft.amount!!, draft.month!!, saving.mapTo(mutableSetOf()) { it.id }), draft.name, listOf(
            "목표 금액" to won(draft.amount), "기한" to until(draft.month), "모으는 일정" to saving.joinToString(", ") { it.label }.ifEmpty { "아직 없음" }))
    }

    private fun moved(before: Long, draft: Draft) = when (draft.step) {
        0 -> draft.amount
        else -> draft.amount?.let { (before + draft.step * it).coerceAtLeast(0) }
    }

    private fun chargeCard(draft: Draft): Card? {
        val old = charges.find { it.id == draft.target }
        val every = draft.every ?: old?.every ?: 1
        // 몇 달에 한 번 내는 항목의 날짜만 바꾸면 다음 결제월은 그대로 둔다.
        val dated = draft.date ?: if (old != null && every > 1 && draft.day != null) old.next?.let(LocalDate::ofEpochDay)
            ?.let { it.withDayOfMonth(minOf(draft.day, it.lengthOfMonth())) } else null
        val first = dated?.toEpochDay()?.takeIf { every > 1 || draft.trial }
        val day = if (draft.included) null else draft.day ?: dated?.dayOfMonth
        if (old == null) return Card(
            Entry.Charge(null, draft.service, draft.name, draft.label, draft.fixed == true, if (draft.included) 0 else draft.amount, draft.currency, day, every, first, draft.trial),
            draft.title(), listOf("구분" to if (draft.fixed == true) "고정비" else "구독") + if (draft.included) listOf("금액" to "다른 요금에 포함")
            else listOf("금액" to draft.currency.format(draft.amount!!), "결제일" to schedule(every, day!!, dated) + if (draft.trial) " · 무료 체험 뒤" else ""))
        val amount = if (draft.included) 0L else if (draft.currency != old.currency && draft.step == 0) draft.amount
            // 13,500원짜리가 "17,000원 올랐어"라면 오른 폭이 아니라 새 요금이다.
            else if (draft.step == 1 && draft.amount.let { it != null && it > old.amount }) draft.amount else moved(old.amount, draft)
        val newAmount = amount?.takeIf { it != old.amount || draft.currency != old.currency }
        val newEvery = every.takeIf { it != old.every }
        val newDay = day?.takeIf { old.included || it != old.registered || newEvery != null || first != null && first != old.next }
        if (newAmount == null && newEvery == null && newDay == null && !draft.trial) return null
        val oldDate = old.next?.let(LocalDate::ofEpochDay)
        return Card(Entry.Charge(old.id, old.service, old.name, old.label, old.fixed, newAmount, if (newAmount == null) null else draft.currency, newDay, newEvery, first, draft.trial),
            old.title, listOfNotNull(
                newAmount?.let { "금액" to "${if (old.included) "포함" else old.price} → ${if (it == 0L) "다른 요금에 포함" else draft.currency.format(it)}" },
                if (old.included && newDay != null) "결제일" to schedule(every, newDay, dated)
                else if (newDay != null || newEvery != null) "결제일" to "${schedule(old.every, old.registered, oldDate)} → ${schedule(every, newDay ?: old.registered, dated ?: oldDate)}" else null,
            ))
    }

    private fun planCard(draft: Draft): Card? {
        val old = plans.find { it.id == draft.target }
        val kind = bankNames.getValue(draft.bank!!)
        if (old == null) return Card(Entry.Plan(null, draft.bank, draft.name, draft.amount, draft.day), draft.name,
            listOf("구분" to kind, "금액" to won(draft.amount!!), "날짜" to days(draft.day!!)))
        val amount = moved(old.amount, draft)?.takeIf { it != old.amount && it > 0 }
        val day = draft.day?.takeIf { it != old.day }
        if (amount == null && day == null) return null
        return Card(Entry.Plan(old.id, old.kind, old.label, amount, day), old.label, listOfNotNull(
            amount?.let { "금액" to "${won(old.amount)} → ${won(it)}" }, day?.let { "날짜" to "${days(old.day)} → ${days(it)}" },
            ("이번 달 확인" to "변경 후 다시 확인").takeIf { old.checkedMonth == thisMonth.toString() }))
    }

    private fun assetCard(draft: Draft): Card? {
        val old = assets.find { it.name == draft.target }
        val maturity = draft.date?.toEpochDay()?.takeIf { draft.asset?.matures == true }
        if (old == null) return Card(Entry.Asset(null, draft.asset!!, draft.name, draft.amount, maturity), draft.name, listOfNotNull(
            "구분" to draft.asset.label, "금액" to won(draft.amount!!), maturity?.let { "만기" to date(it) }))
        val amount = moved(old.amount, draft)
        val until = maturity?.takeIf { it != old.maturity }
        if (amount == null && until == null) return null
        // 금액이 그대로여도 오늘 확인했다는 기록은 새로 남는다.
        if (amount == old.amount && until == null && old.checkedDay == today) return null
        return Card(Entry.Asset(old.name, old.kind, old.name, amount, until), old.name, listOfNotNull(
            amount?.let { "금액" to if (it == old.amount) "${won(it)} 그대로 · 오늘 확인" else "${won(old.amount)} → ${won(it)}" },
            until?.let { "만기" to (old.maturity?.let { day -> "${date(day)} → " } ?: "") + date(it) }))
    }

    fun moneyMove(text: String, allowSchedule: Boolean = true): Reply? {
        if (trade.containsMatchIn(text)) return Reply("투자 종목은 추천하거나 대신 사고팔지 않아요",
            "이번 달에 남는 돈이나 적어 둔 투자 금액은 알려드릴 수 있어요.", choices = listOf(PLAN_QUESTION, ASSET_QUESTION))
        if (!move.containsMatchIn(text)) return null
        // 매달 보내는 돈이면 일정으로 적을 수 있다. 실제로 보내지는 않는다고 카드에 적는다.
        if (allowSchedule && monthly.containsMatchIn(text) && text.money().isNotEmpty()) return null
        return Reply("돈을 보내거나 결제하는 일은 대신하지 않아요",
            "은행이나 결제처 앱에서 직접 해 주세요. 매달 보내는 돈이면 ‘매달 5일 용돈 30만원’처럼 말해 주세요. 일정으로 적어 드려요.")
    }

    private fun examples(order: Order) = if (order == Order.WRITE) Reply("무엇을 기록할까요?",
        "이름과 금액, 날짜를 말해 주세요. 빠진 것은 다시 여쭤볼게요.\n넷플릭스 17,000원 매달 5일\n월급 300만원 25일\n예금 500만원 있어", AssistantLink.AddExpense)
    else Reply("어떤 기록인가요?", "이름과 바꿀 내용을 함께 말해 주세요.\n넷플릭스 17,000원으로 바꿔줘\n통신비 결제일 25일로 바꿔줘\n멜론 지워줘", AssistantLink.Monthly)

    private fun heard(raw: String): String {
        val key = IntentModel.compactQuery(raw)
        // 직접 붙인 이름이 "휴대폰 요금"이면 "통신비"로 바꾸지 않는다.
        val mine = (charges.map { it.name } + plans.map { it.label } + assets.map { it.name }).map(IntentModel::compactQuery).filter { it.length >= 3 && it !in fixedBills }
        val text = mend(everydayKeeping(raw, mine).lowercase(), known)
        val labels = charges.map { it.label.lowercase() }.filter { it.length >= 2 }.distinct()
        // "회사꺼"는 적어 둔 계정 이름이고 "통신사 해지"는 통신비를 그만 낸다는 말이다.
        return labels.fold(text) { rest, label -> rest.replace(Regex(Regex.escape(label) + "\\s*(?:용|(용|계정)?\\s*(꺼|거|것|껀|건|걸))(?=[\\s은는이가을를도만로,.]|$)"), "$label 계정") }
            // "고객센터에 해지 요청"의 고객센터는 이름이 아니다.
            .replace(Regex("(?<=\\s)(카운터|고객\\s*센터|상담원|직원|매장|데스크|프런트)(에서|에다가?|에|한테|에게|로)?(?=\\s)"), " ")
            .let(::daysApart).let(::settled).replace(Regex("(월급|급여)\\s*(이\\s*)?통장에\\s*(?=찍|꽂|들어)"), "$1 ").replace("마넌", "만원").replace("처넌", "천원").replace(Regex("통신사(?=\\s*(해지|취소|탈퇴))"), "통신비")
    }

    /** "7일에서 20일로"와 "12일 아니고 18일"은 뒤에 말한 날이 맞다. "언제까지냐면"은 스스로 묻고 답하는 말이다. */
    private fun settled(text: String) = replacedDay.replace(mistaken.replace(text, " "), "").replace(selfAsked, "").replace(instead, "")

    private fun everyTime(text: String): String {
        var rest = text
        repeat(8) {
            val next = timing(rest, now).rest
            if (next == rest) return rest
            rest = next
        }
        return rest
    }

    private enum class Order { WRITE, CHANGE, REMOVE }

    private fun order(text: String): Order? = when {
        Regex("지워|지우|삭제|제거|없애|치워|치우|빼\\s*(줘|주|버려|라|도)").containsMatchIn(text) -> Order.REMOVE
        Regex("바꿔|바꾸|변경|수정|고쳐|정정|업데이트|조정").containsMatchIn(text) || lowered.containsMatchIn(text) -> Order.CHANGE
        Regex("(추가|등록|기록|저장|입력|메모)\\s*(해(?!\\s*(둔|놓은|논|본))|하자|할(?!\\s*(게\\s|때|수|지|건|거|것|줄|일))|좀|부탁|$|[.!~])|적을\\s*(게|래)|적어\\s*(줘|주|놔|둬|두|놓|$)|넣어\\s*(줘|주세요|줄래|놔|주라)|잡아\\s*(줘|주)|기억해|만들어\\s*(줘|주)|(적어|써|기록해|등록해)\\s*(두고|놓고|놔야|둬야|둘게|둘래)").containsMatchIn(text) -> Order.WRITE
        else -> null
    }

    private companion object {
        const val MAX_LABEL = 24
        const val NEW_GOAL = "저축 목표"
        val branch = Regex("\\s+\\S{1,11}점$")
        val anyDigits = Regex("[0-9０-９]+")
        val commonLabels = setOf("개인", "회사", "가족", "업무", "공용")
        val bankKinds = mapOf("salary" to BankKind.SALARY, "income" to BankKind.DEPOSIT, "savings" to BankKind.SAVINGS, "cma" to BankKind.CMA, "transfer" to BankKind.TRANSFER)
        val assetKinds = mapOf("have_deposit" to AssetKind.DEPOSIT, "have_savings" to AssetKind.SAVINGS, "have_cma" to AssetKind.CMA,
            "have_cash" to AssetKind.CASH, "have_invest" to AssetKind.INVEST, "owe" to AssetKind.LOAN)
        val bankWords = mapOf(BankKind.SALARY to "월급", BankKind.DEPOSIT to "기타 입금", BankKind.SAVINGS to "적금", BankKind.CMA to "CMA", BankKind.TRANSFER to "정기이체")
        /** 이름이 아니라 종류를 가리키는 말. 같은 종류가 하나뿐이면 그것을 뜻한다. */
        val plainWords = setOf("월급", "월급날", "급여", "봉급", "대출", "대출금", "빚", "예금", "cma", "씨엠에이", "자동이체", "정기이체", "이체", "송금")
        val genericWords = Word.entries.map { it.label }.toSet() + setOf("청약", "주식", "투자금", "통장", "현금", "계좌", "잔고")
        val token = Regex("[^\\s,，、.!?~:;()\\[\\]'\"‘’“”·/…]+")
        val spaces = Regex("[ \t]+")
        /** 금액과 날짜를 지운 자리는 두 칸 이상 비어 있다. */
        val gap = Regex(" {2}")
        val stops = Regex("[,，、;\\n]")
        val separators = Regex("[,，、;\\n]|그리고|(이?랑|하고|이고|에다가?)\\s")
        val clause = Regex("(들어오|나가|빠지|내|넣|보내|받|되|하)고\\s(?!있)")
        val filler = Regex("(보|듣|쓰|하|타|다니)(는데(요)?|거든(요)?|고있는데|고있는)|(이번|다음|저번|요번)(엔|에는|에도)|(쯤|경|날|때)(에|에는|이|은|엔|이고|이야|이요)?|마다|맞다|아맞다|참|일단|앞으로(는)?|이요|이에요|입니다|이네(요)?|이었네|이더라(고)?|이구나|이지(요)?|이라니까(요)?|이래(요)?|말이(야|에요|죠|지|유)|말인데(요)?|요금제|카드사|꼬박꼬박|여태(까지)?|아직(도|까지)?|지금까지(도)?|이때까지|아까|다음번(에|엔)?|내는날|그때그때|때마다|글구|그리구|드디어|제가|내가|저는|나는|난|전|권(이라|이라서|인데|으로|이고)?|그러니까|그니까|암튼|아무튼|뭐냐면|먼저|항목(을|은|이|도)?|첫달(은|엔|에)?|공짜(고|이고|인데|야|로)?|(연간|월간|평생|정기|기간)권(이라|이라서|인데|으로|이고)?|학기(에|마다)?|잠깐(만)?|잠시만|아참|아니야|아냐|아뇨|그게아니라|얼마전(에|부터)|오늘부로|" +
            "(지난|저번|이번|요번|다음|담|전|한|두|세|이)?달?(꺼|거|것|치|분|껀|건|걸)|게|건데|이랑|랑|봐|봐요|봐서|보고|보는|봤어|듣고|듣는|(무료|체험|무료체험|무료이용)?중(이고|인데|이야|이에요|이며|이라서?|이고요|임|입니다)?|(지난|저번|이번|요번|다음|담|전|한|두|세)?달(간|동안|치|보다|이랑|하고|에|은|에는|엔|부터|까지)?|제일|가장|젤|많이|돈(을|이|은)?|대신|직접|도와줘|도와주세요|[0-9]+(개월|달|년|주|일|회|번|명|인)(권|치|짜리|용)?|[일이삼육]?년치?|둘|셋|같은|나|내|제|저|우리|이거|그거|이건|그건|그것|이것|그걸|이걸|요금|구독료|구독비|구독|월정액|금액|비용|가격|돈|정도|쯤|약|대략|씩|총|전부|매번|항상|이제|요즘|요새|새로|새로운|" +
            "이번에|이번|다음|다음달|이번달|저번달|지난달|저번|지난번|지금|현재|부터|까지|그리고|또|하나|더|건|개|결제일|납부일|이체일|납입일|날짜|자동|자동결제|정기결제|정기|자동납부|고정비|정기지출|지출|고정|월|매월|" +
            "일정|항목|좀|응|네|아니|아|음|어|그럼|근데|그런데|그냥|카드|카드로|현금으로|제발|혹시|방금|원래|거|것|중|만기|만기일|목표|무료|체험|무료체험|기간|포함|통신사|이나|으로|로|에|은|는|이|가|을|를|" +
            "라고|이라고|서비스|어플|그날|그날그날|바로|(한|두|세|첫)달무료|한번|한|번|두|세|달|당|각각|모두|다|잔액|잔고|평가액|원금|현재가|납입액|월납입액|수입|월급날에|통해서|통해|따로|계정|명의|하나더|저기|있잖아|ㅋ+|ㅎ+|ㅠ+")
        // 이름이 아니라 하는 일을 나타내는 말. 앞의 이름과 묶지 않는다.
        val verb = Regex("(두고|놔두고|사놓|사둔|사뒀|사놨|떨어|갈아|찍혔|찍힘|꽂|가져|떼놓|떼놔|치워|치우|들어놨|들어둔|들었|고치|고친|적을|적는|빼(버|자|도|놔|라|는)|틀렸|틀려|쏟|연장|갱신|내드|드려|드리|드림|보태|챙겨|가서|가고|갔|와서|왔|다녀|재(등록|가입|계약|신청|구독|결제)|깎|낮춰|낮추|낮췄|낮출|올려|올리|올릴|늘려|늘리|줄여|줄이|줄일|줄였|옮겨|옮기|걸어|걸려|걸었|버거|부담|힘들|빡세|말하|말했|모인|깼|깨|깨져|먹|시켜|시켰|장만|지름|질러|씀|모르|몰라|몰랐|달라|다르|" +
            "정하|정해|잡아|잡자|눌렀|누름|접수|끝냈|끝났|부쳤|부침|들고|굴리|맡겨|맡겼|예치|나가|나갔|나감|나온|나와|나왔|빠져|빠지|빠졌|들어오|들어와|들어왔|들어온|들어옴|들어가|들어갔|들어있|내고|내는|내요|내야|내줘|냈|낸|쓰고|쓰는|써|썼|쓴|넣|납입|부어|붓|부었|" +
            "모으|모아|모았|모은|모을|모였|모임|받아|받는|받고|받았|받은|받기|있어|있음|있는|있고|있다|있었|있네|있거|없어|없음|되고|되는|되어|된다|됩|돼$|돼요|돼서|돼있|됐|됨|하고|하는|해$|해줘|해요|해서|했|한다|합니|" +
            "할게|할래|할려|할까|올라|올랐|오른|인상|내려|내렸|내린|인하|바꿔|바꾸|바뀌|바뀐|바꼈|고쳐|보내|줘|줄래|주세|줬|주고|주는|빌려|빌렸|갚|남았|남은|남아|남음|샀|사서|먹었|먹는|다니|끊|이야|이에요|예요|이고|" +
            "인데|이라|입니|이었|였|이다|기억|적어|적고|만들|시작|가입|계약|신청|이용|사용|납부|결제|이체|출금|입금|등록|추가|기록|저장|입력|변경|수정|삭제|지워|지우|빼줘|빼고|뺐|없애|정정|업데이트|부탁|싶|" +
            "그래|말고|해지|취소|탈퇴|그만|중단|정지|잡혀|예약|완료|확인|상환|투자했|투자해|저축|늘었|줄었|보탰|벌었|찾았|옮겼|됩니|구독했|구독하|구독중|구독시|메모|구매|선물|계산했|긁|질렀|탔|할인)[가-힣]*")
        val questionWord = Regex("^(어디|어떻|어떤|어케|언제|얼마|왜|뭐|뭘|무엇|무슨|며칠|몇|누구|방법|맞아|맞나|맞지|맞는|비싸|비싼|너무|같아|같은|진짜|정말|아직|벌써|계속|그만|안$)")
        /** "내거든", "힘들어 죽겠는데", "승진했어요ㅎㅎ"처럼 끝난 말. 무엇의 이름이 아니다. */
        val conjugated = Regex("([가-힣](거든|겠는데|는데|면서|니까|지만|잖아|더라)(요|도|고)?|[가-힣](했|었|았|였|겠)(어|다|네|지|음|습니다)(요)?|^[와가봐해]요|[가-힣]{2}(한다|합니다))[ㅎㅋㅠㅜ]*$")
        val quoted = Regex("([가-힣a-z0-9]{2,}?)(이라고|라고)")
        val nounDoing = Regex("([가-힣]{2,})(하는|하던|했던)")
        /** "학자금 대출이야"의 "이야"는 이름이 아니다. */
        val copula = Regex("([가-힣]{2,}?)(이에요|예요|입니다|이거든요?|이고요?|이야)")
        val nounLike = Regex("^(가입|사용|이용|신청|등록|입력|기록|추가|납부|결제|이체|구매|예약|확인|상환|저축|정지|취소)(비|료|금|권|원|자|기|품|용)$|^써브|^저축(은|이|을|도)?$|^저축은행|^저축보험")
        val fixedName = Regex("카드값|카드\\s*대금|월세|전세|관리비|가스|수도|난방|전기|인터넷|통신|휴대폰|보험|학원|유치원|어린이집|보육|등록금|교육비|렌탈|할부|이자|상환|대출|세금|주차|교통|정기권|기부|후원|회비|곗돈|요금$|료$|(전기|수도|가스|난방|재산|자동차|주민|소득|부가|방|오피스텔)세$|(학|학원|교육|양육|병원|치료|식|급식|생활|유지|수리|경조사|돌봄|간병|청소|시터|차량)비$|^실비|^실손")
        val persons = setOf("한테", "에게", "께")
        // 요금제 이름처럼 서비스를 바꾸지 않는 말.
        val plan = Regex("(구독료?|구독비|요금제?|이용권|이용료|월회비|회비|멤버십|프리미엄|premium|플러스|plus|프로|pro|맥스|max|팀|스탠다드|스탠더드|standard|베이직|basic|라이트|lite|" +
            "광고형|광고|패밀리|가족|듀오|개인|학생|연간|월간|정기|정기결제|결제|계정|앱|울트라|ultra|납입|월급|스토리지|storage)*")
        val aboutPrice = Regex("((다음에|아직|지난\\s*달|저번\\s*달|전달|이번\\s*달|요즘|매달|좀|돈)\\S*\\s*)?(구독료|구독비|구독|요금|가격|값|회비|이용료|렌탈료|비용|월정액|결제일|납부일|언제|얼마|며칠|올랐|올라|비싸|해지|결제|늘었|줄었|줄이|줄일|아끼|아낄|쓴|썼|쓰는)")
        val shop = Regex("스토어|상점|몰|마트|샵|store|shop|market|마켓")
        /** "주식 계좌"는 현금이 아니라 투자다. */
        val broker = Regex("(주식|증권|펀드|코인|투자|etf|isa|irp|연금저축)(계좌|통장)$")
        val accountOf = Regex("([가-힣a-z0-9]{1,8})\\s*(계정|명의)(?=[^가-힣]|으로|로|은|는|이|도|꺼|것)")

        /** "30만원으로 줄일래"는 줄이는 방법을 묻는 말이 아니다. */
        val lowered = Regex("(?<=[0-9만천백원일월])\\s*(으로|로)\\s*(좀\\s*)?(줄이|줄일|줄여|줄였|낮추|낮춰|낮출|늘리|늘려|늘릴|올려|올리|올릴|내려|내리|내릴|맞추|맞춰|옮겨|옮기|옮길|미뤄|미루|미룰|당겨|하자|할래|할게|해줘|정하|정해|잡아|잡자)[가-힣]*")
        val lead = Regex("(하는데|건데|인데|는데|은데|싶어서|몰라서|있잖아|말이야)\\s")
        val turned = Regex("[가-힣](으로|로)\\s*(좀\\s*|다시\\s*)?(바꿔|바꾸|변경|고쳐)")
        val clauseEnd = Regex("(지우고|삭제하고|없애고|바꾸고|변경하고|수정하고|고치고|바꿔\\s*놓고|늘리고|줄이고|올리고|내리고|추가하고|등록하고|기록하고|적고|해지했고|끊었고|(지워|없애|바꿔|추가해|등록해|기록해|적어|넣어|빼|해)\\s*주고)(?=\\s)")
        val attached = Regex("(쯤에|쯤|에는|에서|에|씩|마다|은|이고|이며|이야|이요|이에요|부터|까지|정도)(?!어컨|버랜드|어팟|듀)")
        val shortAmount = Regex("(?<![0-9.,])([1-9][0-9]{0,3})(?=\\s*씩)")
        /** "현금 20 있고"와 "월급 280 25일"의 숫자. 날짜나 개수에 붙은 숫자는 아니다. */
        val afterName = Regex("((?:월급|급여|봉급|적금|청약|예금|현금|비상금|용돈|생활비|학원비|월세|관리비|보험료?|대출금?|주식|펀드|통장|cma)(?:은|는|이|가|도|에|으로)?\\s*)([1-9][0-9]{1,3})(?=$|\\s|이고|이야|이요|인데|정도|쯤)(?!\\s*(?:년|월|일|개|번|회|차|%|천|백|만|억|원|달|주|시|층|호|대|살|학년|분))")
        val saved = Regex("모았|모였|모인|저축했|보탰")
        val cancelled = Regex("(결제|주문|승인|구매)\\s*(이|가|을|를)?\\s*취소\\s*(됐|되었|했|함|완료|처리)(?!.*(어떻|어케|방법|나요|까))")
        val leaving = Regex("(해지|취소|탈퇴)\\s*(하고|한\\s*(다음|뒤|후)(에)?)\\s")
        /** "차 바꿀 돈"이나 "노트북 사려고"에서 무엇을 위한 돈인지. */
        val purpose = Regex("([가-힣a-z0-9]+(?: [가-힣a-z0-9]+)?)\\s+(?:(사려고|살려고|사기\\s*위해|가려고|갈려고|하려고|위해서?|위한)|(살|갈|바꿀|할|낼|쓸|딸|탈)\\s*(?:돈|자금|비용)|(사게|가게)(?=\\s|$))")
        val gathering = Regex("모(으는|으고|을)\\s*(중|있|건|거|게|생각|계획)|(?<=원)\\s*(만들기|만들\\s*(거|게|래|고|려))|모(을래|을게|을거|을건|으기|으자|아야|아\\s*보|으려)")
        val resolved = Regex("기한|까지(로|야|이야|예요|이에요)|(으로|로)\\s*(정하|정해|잡|하자|변경|미루|미뤄|늘|줄)")
        val debt = Regex("(카드값|카드\\s*대금|할부금?|카드론|리볼빙|현금서비스)$")
        val owed = Regex("남았|남은|남아|남음|갚아야|밀렸|밀린|빚")
        /** "지우면 복구돼?"나 "고치려면"은 쓰는 방법을 묻는 말이다. */
        val iffy = Regex("(지우|삭제하|없애|바꾸|추가하|등록하|고치|수정하|기록하|적으)(면|려면|거나|는\\s*(법|방법))(?!\\s*좋겠)")
        val past = Regex("(^|\\s)(예전|옛날|재작년|작년)(엔|에는)\\s.*(었|았|였|했)(지|는데|어|네|다|음)|(작년|재작년|예전|옛날|전)(까지|까진|에는|엔|에)\\s.*(지금은|이제는?|이젠|요즘은)?\\s*안\\s*(봐|써|내|쓰|보|해|가|다녀|나가)|(지금은|이제는|이젠|요즘은)\\s*안\\s*(봐|써|내|쓰|보|해|가|다녀|나가)")
        val asking = Regex("얼마|언제|며칠|몇|뭐|뭘|무엇|무슨|어떻|어떤|어케|어디|왜|알려|보여|찾아(?!갔)|방법|계산해|비교|추천|(?<!상)조회|설명|궁금|있을까|있나|있니|될까|할까|을까|괜찮|가능|줄이|줄일|아끼|아껴|아낄|절약|요약|분석|조언|맞나|맞지|맞아")
        val please = Regex("(적어|기록해|저장해|추가해|등록해|넣어|바꿔|고쳐|지워|빼)\\s*줄")
        /** "갈아탈까 말까"처럼 아직 정하지 않은 말. */
        val torn = Regex("까\\s*말까|어때")
        val unsure = Regex("\\?$|(습|입|합|됩|갑|납|집)니까$|(나요|까요|니|냐|인가|건가|은가|는지|던가|려나|[왔었았했됐갔났렸졌겼였]나)$")
        val afterthought = Regex("(?<=\\S)\\s+((?![월연주]말이)[가-힣]+\\s*말이(야|에요|죠)|내가|나는?|난|제가|저는?|우리(가)?|이거|그거|지금|요즘|혹시|대체|도대체|근데)\\s*(?=[?.!~]*$)")
        val mayI = Regex("[가-힣]도\\s*(돼|되|될|괜찮)[가-힣]*\\s*\\?|[가-힣]도\\s*(되나|되니|되냐|되려나|될까|되는\\s*(거|건)|괜찮(나|을까|니|냐))|(해|어|아|워|겨|려)\\s*주(시)?(는\\s*(거|건)|나|니|냐)")
        /** 앱이나 내가 벌써 그렇게 해 두었는지를 묻는 말. "등록해놨어"는 물음표가 있을 때만 묻는 말이라 [wondering]과 함께 본다. */
        val already = Regex("((지워|없어|고쳐)\\s*(진|졌)|(삭제|저장|기록|등록|추가|입력|변경|수정)\\s*(된|됐|되었|되어|돼)|(기록|등록|추가|저장|입력|적어|삭제|변경|수정|바꿔|지워|넣어)\\s*(해\\s*)?(놨|놓았|놓은|뒀|두었|둔|했|한|줬|준))\\S*(\\s*(거|건|것|적)\\S*)?(\\s*(있|없)\\S*)?\\s*[?.!~]*$")
        val wondering = Regex("\\?\\s*$|[가-힣](나|냐|니|는지|던가|려나|을까|건가|거야|거지|죠)(요)?\\s*[.!~]*$")
        /** 값의 이름으로 끝나는 말. "비상금 만들기 진행률"은 비상금을 적으라는 말이 아니다. */
        val wantsValue = Regex("(토탈|합계|합산|총액|총합|총계|계산|집계|진행률|진척도|달성률|진행\\s*(상황|정도)|현황|평균|비율|순위|내역|목록|리스트)(은|는|이|가|을|를|좀|요)?\\s*[?.!~]*$")
        /** "만기일 좀 확인해 주세요"는 적어 둔 날짜를 보여 달라는 말이다. */
        val confirming = Regex("(만기일?|날짜|결제일|금액|일정|내역|잔액|요금)\\s*(이|을|를|은|는)?\\s*(한\\s*번|좀|다시)?\\s*확인\\s*(좀\\s*)?(해\\s*(줘|주|봐|볼)|부탁|하고\\s*싶|할래|되나|돼)")
        /** 화면에 보여 달라는 말. "이제 안 볼래"는 그만두겠다는 말이다. */
        val viewing = Regex("불러\\s*(와|줘|주)|(?<!안|그만)(?<!안\\s|그만\\s)(보고\\s*싶|볼래)|봅시다|보자|(?<!적어)\\s*봐\\s*(줘|주)|더해\\s*(보|봐)|띄워\\s*(줘|주)")
        /** "만원짜리 구독 있어"는 그 금액의 구독이 있는지를 묻는다. */
        val priced = Regex("짜리\\s*([가-힣]+\\s*)?(구독|고정비|결제|지출|거|것|게|건)[가-힣]*\\s*(있|없)(음|어|어요|나|나요|니|냐|지|을까)?\\s*[?.!~]*$")
        val anyLeft = Regex("(는|은|ㄴ|던|될|갈|질|낼|한)\\s*(거|게|건|것|곳|데|날)\\s*(있|없)(음|어|어요|나|나요|니|냐|지|을까)?\\s*[?.!~]*$")
        /** 둘 가운데 무엇인지 묻는 말. "월초야 월말이야"와 "월초에 나가요 월말에 나가요"가 같다. */
        val either = Regex("([가-힣]{2,})\\s*[,?]?\\s*(아니면\\s*)?\\S+\\s+\\1\\s*[?.!~]*$|[가-힣0-9]+(야|이야|냐|이냐|니|이니|인가|인지|에요|예요|이에요|임)\\s*[,?]?\\s*(아니면\\s*)?[가-힣0-9]+(야|이야|냐|이냐|니|이니|인가|인지|에요|예요|이에요|임)\\s*[?.!~]*$")
        // 재청구와 문의는 기록이 아니라 안내가 필요한 말이다.
        val elsewhere = Regex("(또|다시|두\\s*번|중복|이중)\\s*\\S{0,8}\\s*(결제|청구|빠져|나갔|나간|긁)|재결제|재청구|환불|문의|초안|문구|명세서|추가\\s*(결제|청구)|" +
            "(해지|취소|탈퇴|끊)[가-힣]*(는데|지만|도)\\s.*(결제|청구|나갔|빠져|나가|긁)|점검\\s*(일정)?\\s*(예약|추가)|제안|공간")
        val imagined = Regex("만약|만일|[가-힣]다면(?![가-힣])|(오르|내리|하|되|사|끊|넣으|쓰|줄이|늘리|모으|아끼|바꾸|갚으|받으)면(\\s|\\?|$)|(었|았|였|했|됐)으면|좋겠|텐데|(?<!모르)겠(어|다|네|음)|(할|볼|살|쓸|갈|될)까\\s*말까|[가-힣]까\\s*(봐|싶|하|고민|생각)|던데(요)?\\s*[?.!~]*$")
        val someone = Regex("(친구|동생|형|누나|언니|오빠|엄마|어머니|아빠|아버지|부모님|남편|아내|와이프|여친|남친|동료|팀장님?|선배|후배|이모|삼촌|할머니|할아버지|걔|쟤|옆집|사람|남들)(네|들|님)?(이|가|는|은|도|의|께서|께서는)?\\s")
        val hearsay = Regex("다던데|다더라|다더군|라더라|라던데|(다고|라고|이래요?|다네요?|다면서)(?![가-힣])|(낸|쓴|산|번|한|받는|나간|내고\\s*있|쓰고\\s*있)다(?![가-힣])")
        val told = Regex("[가-힣](대|대요|댄다|대서)(?![가-힣])")
        val largeMoney = Regex("월급|급여|봉급|용돈|생활비|학원|과외|보험|관리비|적금|예금|통장|대출|월세|전세|보증금|빚|현금|비상금|주식|투자|펀드|목표|모으|모을|모았|cma")
        val hundreds = Regex("(?<![가-힣0-9])([이삼사오육칠팔구]?[천백십][일이삼사오육칠팔구천백십]*)(?<!일)(?=$|[\\s,.!~]|이고|이야|이요|이에요|예요|인데|정도|쯤|씩|은|이|을)")
        val everything = Regex("(?<!둘\\s?)(다|전부|모두|모든|싹|전체)\\s*(기록|내역|데이터)?\\s*(을|를)?\\s*(지워|지우|삭제|없애)|모든\\s*(기록|내역|데이터)")
        val bare = Regex("(정기지출|지출|구독|고정비|기록|일정|자산|금액|결제일|날짜|이거|새로|좀|하나|내|를|을)*(추가|등록|기록|저장|입력|수정|변경|삭제|바꿔|고쳐|지워|적어|메모)(해|하고|줘|주세요|할래|할게|싶어|좀|요)*")
        val replacedDay = Regex("(?<![0-9])([0-9]{1,2}일|말일)\\s*(에서|이?\\s*아니고|이?\\s*아니라|말고)\\s*(?=(매달\\s*|매월\\s*|다음\\s*달\\s*)?([0-9]{1,2}일|말일))")
        /** "5일이었나 아 맞다 8일이다"와 "육만 아니다 육만육천원"은 고쳐 말한 뒤쪽이 맞다. */
        val mistaken = Regex("(?<![가-힣0-9])([0-9]{1,2}일|[0-9일이삼사오육칠팔구십백천만]+원?)\\s*(이?었나|였나|인가|이던가)?\\s*[?,.~]*\\s*(아\\s*맞다|아\\s*참|아\\s*아니다?|아니다|아니지|아니야|아닌가|아니)\\s*[,.~]*\\s*(?=(매달\\s*|매월\\s*)?[0-9일이삼사오육칠팔구십백천만]+(일|원|만|천))")
        val selfAsked = Regex("(언제까지|언제|얼마|며칠)(를|에|까지)?\\s*(\\S+\\s*)?\\S*냐면\\s*")
        val monthly = Regex("매달|매월|다달이|달마다|월마다|한\\s*달에|한달에|매년|마다|(?<!0)[0-9]{1,2}일에|정기|자동이체")
        /** "계주 언니한테 부쳐요". 받는 사람이 있으면 결제가 아니라 보내는 돈이다. */
        val sends = Regex("(한테|에게|께)\\s*(\\S+\\s+)?(부쳐|부치|부친|보내|보낸|드려|드리)")
        val incoming = Regex("받아(?!\\s*(보|봐|먹|써|쓰))|받는|받고|받았|들어오|들어와|들어왔|들어온|들어옴|들어옵|입금|수입|벌어")
        val earned = Regex("(알바비|알바\\s*월급|아르바이트비|수당|주급|월세\\s*수입|강의료\\s*수입)$")
        val done = Regex("들어왔|들어옴|들어왓|입금\\s*(됐|됨|완료|확인)|받았|넣었|찍혔|찍힘|꽂혔|꽂힘|해결\\s*(했|됐|함|완료)|납입\\s*(했|완료|함)|이체\\s*(했|완료|함|됐)|보냈|부었|부쳤|부침|완료|확인\\s*했|(넣은|들어온|받은|부은)\\s*(걸|거|것)\\s*(으)?로\\s*(해|체크|표시|적어|확인)|냈|나갔|빠졌|빠져나갔|옮겼|(이체|납입|입금|송금|납부|확인)(을|를|은|도|까지|\\s)*\\s*(다\\s*)?끝(났|냈|남|냄)|넣음|보냄")
        val going = Regex("고\\s*있\\S*")
        val heldWords = Regex("있|모아\\s*(둔|놨|뒀|놓)|모았|모은|모인|모였|모임|남|잔액|잔고|보유|평가|만기|넣어\\s*(둔|놨|뒀)|맡겨|예치|까지|총|갚았|들어\\s*있")
        val stopped = Regex("(?<!결제)(?<!결제\\s)(?<!주문)(?<!주문\\s)(?<!승인)(?<!승인\\s)(해지|취소|탈퇴|중단|해약)\\s*(신청|접수|요청|처리|버튼|예약)?\\s*(을|를|도|이|가|만)?\\s*(했(?!는지|나|냐)|함|완료|됐(?!나|냐)|됨|눌렀|누름|눌러\\s*(놨|뒀)|넣었|넣음|넣어\\s*(놨|뒀|둠|놓)|걸어\\s*(놨|뒀)|끝|마쳤|하고\\s*(왔|오는|나왔|나오는)|해\\s*(놨|뒀|버렸))|끊었|끊음|그만\\s*(뒀|둠)|(해지|탈퇴|해약)\\s*(요청|신청|접수)\\s*(을|를)?\\s*(보냈|보내\\s*(놨|뒀|놓))|(해지|해약|탈퇴)\\s*(서|신청서)\\s*(를\\s*)?(쓰고|썼|냈|내고|작성)")
        val oneMore = Regex("하나\\s*더|또\\s*하나|다른\\s*계정|두\\s*번째|따로")
        /** "월급 말고 주거 보조금이"의 월급은 이 말의 대상이 아니다. */
        val instead = Regex("(?<=^|\\s)(\\S+\\s+(거|꺼|것|건)|[^\\s0-9]+)\\s*말고\\s+(?=[가-힣a-z])(?![일이삼사오육칠팔구십백천만]+(일|원)|매달|매월)")
        val period = Regex("(1(?=\\s*년)|12|6|3|2)\\s*(?:개월|달|년)")
        val spent = Regex("끊었|샀|썼|먹었|탔|긁|질렀|결제\\s*했|결제\\s*됐|냈|빌려줬|빌렸|줬|선물|계산\\s*했|구매")
        val compared = Regex("\\s*(을|를|이|은|는|도|까지|까진)?\\s*(넘|이상|이하|미만|초과|보다|안쪽|이내|안으로|아래)")
        val goalWord = Regex("목표(?!\\s*(진행|달성|상황|현황))|모으고\\s*싶|모으려고|모을\\s*(거|건|래|게|생각|계획)|모으기로|모으자|모아야")
        val trade = Regex("(주식|종목|코인|펀드|etf|투자)\\S*\\s*.{0,8}(추천|뭐\\s*(사|할)|골라|어디\\s*(에|다))|어디\\s*(에|다)\\s*투자|(뭐|뭘|무슨).{0,6}투자|(주식|종목|코인|펀드|etf|삼성전자|테슬라|엔비디아|비트코인)\\S*\\s*.{0,12}(사\\s*줘|팔아\\s*줘|매수|매도|사야|살까|팔까|투자해\\s*줘|사도)")
        val product = Regex("(카드|보험|대출|적금|예금|통장|상품|연금)\\S*\\s*.{0,8}(추천|골라\\s*(줘|주)|뭐가\\s*좋|어디가\\s*좋|갈아타)")
        val move = Regex("(송금|이체|입금|출금|결제|환불|투자|충전|상환|납부|처리)\\s*(좀\\s*)?(해\\s*(줘|주|줄|라|달)|부탁|시켜)|(보내|쏴|부쳐|꽂아)\\s*(줘|저|주세|주라|줄래|달라)|(계좌|통장)\\S*\\s.*(넣어|보내|부쳐|옮겨)\\s*(줘|주|드려|드릴|줄)|(적금|예금|보험|펀드|통장)\\S*\\s*(하나\\s*|좀\\s*)*(들어|가입해|개설해|파)\\s*(줘|주|줄)|(보내|부쳐|넣어|꽂아)\\s*드려(?!요)|갚아\\s*(줘|주)|(카드값|카드\\s*대금|요금|공과금|월세|세금|[가-힣]비)\\s*(을|를|좀)?\\s*내\\s*(줘|주라|주세요|줄래)|대신\\s*\\S*\\s*(내|갚|결제|송금|이체)")
        val renamed = Regex("이름(?:은|을|이)?\\s*[‘'\"“]?([^‘’'\"“”]{1,24}?)[’'\"”]?\\s*(?:(?:으)?로\\s*(?:바꿔|해|고쳐|변경|수정)?\\s*(?:줘|주세요)?|(?:이야|이에요|예요|야))?\\s*$")
        val yes = Regex("(맞다니까요?|맞다고요?|맞다|맞아요|이제|이러면|그렇지|그치|그쵸|그죠|맞어|맞지|맞네요|됐네|응|웅|엉|네|넵|넹|넴|예|옙|어|ㅇㅇ|ㅇㅋ|ㅇ|ㄱㄱ|고고|그래|그럼|좋아|좋습니다|좋네|맞아|맞습니다|맞음|맞네|오케이|오키|오케|ok|okay|콜|확인|그대로|이대로|그렇게|그거|그걸로|그거로|이걸로|이거로|기록|저장|추가|등록|적어|넣어|바꿔|변경|수정|지워|삭제|진행|해|하자|할게|줘|주세요|주라|주십시오|부탁|드려|드립니다|합니다|요|좀|굿|완벽)+")
        val no = Regex("(아(?!니|냐|뇨|님)|헐|헉|어|앗|관두자|관둘래|관둘게|관두|안할래|잠깐만?|그대로|놔|그건|그거|이건|이거|아니|아냐|아니야|아니다|아뇨|아니요|아님|ㄴㄴ+|ㄴ|노노?|놉|취소|됐어|됐고|됐다|놔둬|놔두자|냅둬|관둬|그냥|생각해보니까?|다시생각해보니까?|그만|둘래|둬|안|하지마|기록하지마|저장하지마|넣지마|적지마|지우지마|바꾸지마|하지말자|말자|말아|말래|할래|할게|해|지울래|바꿀래|넣을래|적을래|필요없어|잘못말했어|괜찮아|괜찮습니다|나중에|다음에|이따가?|패스|에이|음|줘|요|주세요|좀)+")
        // "괜찮아"만으로는 저장하라는 말인지 그만두라는 말인지 알 수 없다.
        val refused = Regex("아니|아냐|아뇨|아님|ㄴ|노|놉|취소|됐|놔두|놔둬|냅둬|관둬|관두|관둘|그만|하지마|하지말|넣지마|적지마|지우지마|바꾸지마|말자|말래|안(할|해|지울|바꿀|넣을|적을)|필요없|잘못말|나중에|다음에|이따|패스")
        val bankNames = mapOf(BankKind.SALARY to "월급", BankKind.SAVINGS to "적금 납입", BankKind.CMA to "CMA 이체", BankKind.TRANSFER to "정기이체",
            BankKind.DEPOSIT to "기타 입금", BankKind.WITHDRAWAL to "기타 출금")
    }
}

/** 확인 카드에 적는 날짜. 비서의 제안도 같은 말로 적는다. */
internal fun days(day: Int) = if (day == 31) "매월 말일" else "매월 ${day}일"
internal fun until(month: YearMonth) = "${month.year}년 ${month.monthValue}월까지"
internal fun schedule(every: Int, day: Int, next: LocalDate?) = when {
    every == 1 -> days(day)
    next == null -> "${every}개월마다"
    every == 12 -> "매년 ${next.monthValue}월 ${next.dayOfMonth}일"
    else -> "${every}개월마다 · 다음 ${next.monthValue}월 ${next.dayOfMonth}일"
}

private fun usable(name: String, limit: Int) = name.isNotBlank() && name == name.trim() && name.length <= limit &&
    name.none { it.isISOControl() } && !PrivateInput.mayContainSecret(name)

/** 소문자로 읽은 이름을 사용자가 적은 대로 되돌린다. */
private fun spelled(name: String, raw: String) = raw.indexOf(name, ignoreCase = true).let { if (it < 0) name else raw.substring(it, it + name.length) }

internal fun Char.hasFinal() = this in '가'..'힣' && (code - 0xAC00) % 28 != 0
private val particles = Regex("(에서도|에서는|에다가?|에도|에는|에만|한테는|한테도|에서|에게|한테|께|이랑|으로|하고|만은|에|은|는|이|가|을|를|도|만|랑|로|와|과)$")
// 조사로 끝나는 것처럼 보이는 이름.
private val wholeNoun = Regex("(요가|고양이|강아지|어린이|놀이|나들이|종이|먹이|모이|구이|떡볶이|아이|휴가|상가|종가|물가|제주도|수도|지도|강도|온도|학원가|메로|피로|도로|진로|회로|제로|카페|네이버웹툰)$")

/** 낱말 끝의 조사를 뗀다. 받침과 맞지 않는 조사는 이름의 일부로 본다. */
internal fun String.withoutParticle(): String {
    if (wholeNoun.containsMatchIn(this)) return this
    val found = particles.find(this) ?: return this
    val stem = removeRange(found.range)
    if (stem.isEmpty()) return this
    val last = stem.last()
    val korean = last in '가'..'힣'
    val fits = !korean || when (found.value) {
        "은", "이", "을", "과", "이랑", "으로" -> last.hasFinal()
        "는", "가", "를", "와", "랑" -> !last.hasFinal()
        "로" -> !last.hasFinal() || (last.code - 0xAC00) % 28 == 8
        else -> true
    }
    if (!fits || stem.length < 2 && korean) return this
    return stem
}

/** 결제처를 말한 낱말. 서비스 이름에 든 "애플"이나 "구글"은 결제처가 아니다. */
internal fun channelIn(raw: String, service: String? = null): BillingChannel? {
    var text = IntentModel.compactQuery(IntentModel.everyday(raw))
    for (name in (service?.let { IntentModel.serviceAliases[it] } ?: IntentModel.serviceAliases.values.flatten()).sortedByDescending { it.length }) text = text.replace(name, " ")
    return when {
        Regex("구글(플레이|스토어|결제|계정|로|에서|을통해|통해|앱)|플레이스토어|googleplay|playstore|안드로이드").containsMatchIn(text) || text.trim() == "구글" -> BillingChannel.GOOGLE_PLAY
        Regex("애플|앱스토어|appstore|아이폰|아이패드|itunes|아이튠즈|apple").containsMatchIn(text) -> BillingChannel.APPLE
        Regex("통신사|제휴|유플러스|(?<![a-z])(skt|kt|lgu)|알뜰폰|t우주|요금제").containsMatchIn(text) -> BillingChannel.PARTNER
        Regex("홈페이지|웹|사이트|직접|카드|공식|pc로|컴퓨터|본사").containsMatchIn(text) -> BillingChannel.WEB
        else -> null
    }
}

/**
 * 금액이나 날짜를 말했어도 그게 맞는지, 그만큼이 어떤지를 묻는 끝맺음. "6만원 아닌가", "3일 맞죠", "5만원까지 올랐나", "만원인지 모르겠네"가 그렇다.
 * "하나"는 개수일 수 있어 "쯤 하나"나 "안 하나"만 본다. "17000원이니까"는 이유를 말한 것이다.
 */
internal val doubting = Regex("([인닌건은는던싼큰운른]가|(?<!니)까|[랐랬썼냈샀탔쳤웠꿨녔왔었았했됐갔났렸졌겼였]나|(되|내|나가|넘|적|않|오|쓰|드|받|넣|있|없|맞|싸|크|빠지|오르)나|(안|쯤|정도|씩)\\s*하나|맞(죠|쥬|죵|아|지)|(는|인|한|된|른)\\s*(거|건)(지|죠))(요)?\\s*[?.!~]*$|" +
    "(인지|는지|던지)\\s*(잘\\s*)?(모르|몰라|헷갈|가물|기억)[가-힣]*\\s*[?.!~]*$|(야|요|어|냐)\\s*,?\\s*아니(야|었어|냐|에요|예요|었나)\\s*[?.!~]*$|(써도|사도|내도|넣어도)\\s*(돼|되|될|괜찮)[가-힣]*\\s*[?.!~]*$|(많이|적게|비싸게|싸게)\\s*\\S+\\s*(거|건|편)(야|이야|지|니|냐)\\s*[?.!~]*$|(많은|적은|비싼|싼)\\s*(거|건|편)(야|이야|지|니|냐)\\s*[?.!~]*$")

/** 그렇게 해야 하는지, 하는 편이 나은지를 묻는 말. "지워야 하나", "추가하는 게 좋아", "바꿀지 말지", "지워버릴까". 하라는 말이 아니라 카드를 보여 주지 않는다. */
internal val deliberating = Regex("[가-힣]야\\s*(하(나(?!\\s*봐)|니(?!까)|냐|려나)|할까|되(나(?!\\s*봐)|니(?!까)|냐)|될까|(돼|되|해)\\s*\\?|겠지|할지|하는(지|가|건가))|는\\s*(게|것이|거|편이)\\s*(더\\s*)?(낫|나아|나을|나은|좋|맞)(?!겠|(을)?\\s*(것|거|듯))|[가-힣]지\\s*말지|기로\\s*했(나|던가|었나|지)|(?<!니|실)까(요)?\\s*[?.!~]*$|(진|된)\\s*(거|건)\\s*(아냐|아니|맞)")
