package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.followup.Outcome

/** 대화를 시작할 때 보여 줄 질문. [examples]는 말로 적을 수 있는 기록의 예다. 금액을 그대로 적지 않게 입력란에만 넣는다. */
data class Welcome(val asks: List<String>, val examples: List<String>) {
    /** 입력란 위에 늘어놓는 질문. 나머지는 더 보기에 모은다. */
    val openers get() = asks.take(SHOWN_ASKS)

    /** 질문 앞에 놓는 기록의 예. 물어볼 것이 거의 없는 첫날과, 처음 안내가 이 말을 가리키는 동안([guided])에만 있다. */
    fun opener(guided: Boolean) = examples.firstOrNull().takeIf { guided || asks.size < SHOWN_ASKS }
}

/** 말로 적을 수 있는 정기지출의 예. 처음 안내도 이 문장을 가리킨다. */
const val CHARGE_EXAMPLE = "넷플릭스 17,000원 매달 5일"

private const val SHOWN_ASKS = 3

private fun fixedQuestion(demo: Boolean) = if (demo) "고정비가 왜 늘었어?" else "이번 달 고정비 얼마야?"

private const val TOTAL_QUESTION = "이번 달 정기지출 얼마야?"
private const val NEXT_QUESTION = "다음 결제는 언제야?"
private const val SAVE_QUESTION = "지출을 줄이려면?"
private const val REVIEW_QUESTION = "오늘 확인할 구독은?"
private const val INQUIRY_QUESTION = "재결제 문의 문구 써줘"
private const val GUIDE_QUESTION = "넷플릭스 해지 방법 알려줘"
private const val CHARGED_QUESTION = "해지했는데 또 결제됐어"
private const val RECENT_QUESTION = "최근 어디서 결제했어?"

private val Assistant.charged get() = records.any { it.outcome == Outcome.CHARGED }
private val Assistant.spending get() = samples != null

/** [writes]는 이 화면에서 말로 기록할 수 있는지다. */
fun Assistant.welcome(writes: Boolean): Welcome {
    val examples = if (writes && spending) listOf(CHARGE_EXAMPLE, "월급 300만원 25일", "예금 500만원 있어") else emptyList()
    return Welcome(asks(), examples)
}

private fun Assistant.asks(): List<String> = buildList {
    val blank = spending && !demo && signals.isEmpty() && plans.isEmpty() && records.isEmpty() && samples.isNullOrEmpty() &&
        receipts.isEmpty() && assets.isEmpty()
    if (blank) {
        // 기록이 하나도 없으면 기록 없이도 답할 수 있는 질문을 먼저 보여 준다.
        add(GUIDE_QUESTION)
        add(CHARGED_QUESTION)
        return@buildList
    }
    if (receipts.isNotEmpty()) add(RECENT_QUESTION)
    if (charged) add(INQUIRY_QUESTION)
    if (advice.isNotEmpty()) add(FIRST_QUESTION)
    if (signals.isNotEmpty()) add(SAVE_QUESTION)
    if (spending) add(TOTAL_QUESTION)
    if (spending && !demo) add(PLAN_QUESTION)
    if (assets.isNotEmpty()) add(ASSET_QUESTION)
    if (goals.isNotEmpty()) add("목표 진행 상황 보여줘")
    if (spending && receipts.isNotEmpty()) add(COMPARE_QUESTION)
    if (spending) add(NEXT_QUESTION)
    if (!samples.isNullOrEmpty() && plans.any { it.kind == BankKind.SALARY }) add(PAY_QUESTION)
    if (plans.isNotEmpty()) add(BANK_QUESTION)
    if (signals.isEmpty() && spending && !demo) add(SAVE_QUESTION)
    if (spending) add(fixedQuestion(demo))
    add(REVIEW_QUESTION)
    add(GUIDE_QUESTION)
    if (!spending && !charged) add(CHARGED_QUESTION)
}

/** [question]에 [reply]로 답한 뒤 이어서 물을 만한 질문. 세 개까지 고른다. 초안을 쓰거나 고를 것이 남은 답 뒤에는 권하지 않는다. */
fun Assistant.related(question: String, reply: Reply, topic: Topic?): List<String> {
    if (reply.draft != null || reply.choices.isNotEmpty() || reply.cards.isNotEmpty() || topic is Topic.Talk) return emptyList()
    val bank = bankPrompts(plans)
    val review = if (charged) INQUIRY_QUESTION else "해지 방법 알려줘"
    val next = when {
        topic != null && topic.suggestions.isNotEmpty() -> topic.suggestions.toList()
        reply.link == AssistantLink.BankPlans && bank.isNotEmpty() -> bank + listOf(BANK_QUESTION, TOTAL_QUESTION)
        reply.link == AssistantLink.Monthly && bank.isNotEmpty() -> listOf(NEXT_QUESTION, BANK_QUESTION, SAVE_QUESTION)
        reply.link == AssistantLink.AddExpense -> listOf(GUIDE_QUESTION, CHARGED_QUESTION)
        !spending -> listOf(REVIEW_QUESTION, review, "내 해지 기록 보여줘")
        reply.link == AssistantLink.Subscriptions -> listOf(YEAR_QUESTION, TOTAL_QUESTION, SAVE_QUESTION)
        // 알림을 읽지 않는 앱에서는 물어도 답할 수 없는 질문을 권하지 않는다.
        reply.usesDetection && access != DetectionAccess.NONE -> listOf("정기결제 감지 내역 보여줘", "가격 인상된 구독 있어?", "중복 결제 있어?")
        !demo && reply.link == AssistantLink.Monthly -> listOf(NEXT_QUESTION, YEAR_QUESTION, SAVE_QUESTION)
        reply.link == AssistantLink.Monthly -> listOf(NEXT_QUESTION, fixedQuestion(demo), "구독료는 얼마야?")
        reply.link == AssistantLink.Records || reply.link is AssistantLink.Review -> listOf(review, REVIEW_QUESTION, NEXT_QUESTION)
        else -> listOf(TOTAL_QUESTION, REVIEW_QUESTION, "구독료는 얼마야?")
    }
    return next.filterNot { it == question }.take(3)
}

/** 저장한 기록에서 계산한 답. 기록이 바뀌면 숫자가 달라질 수 있다. */
val Reply.fromLedger get() = cards.isEmpty() && (plan != null || link != null && link !is AssistantLink.Guide &&
    link != AssistantLink.Services && link != AssistantLink.AddExpense && (title + detail).any { it.isDigit() })

/** 입력 화면이 있는 기록. 확인 표시와 삭제는 고칠 값이 없다. */
val Entry.editable get() = this is Entry.Charge || this is Entry.Plan || this is Entry.Asset || this is Entry.Stop

/** 비서가 제안한 지우는 카드의 제목 뒤에 붙인다. 적는 카드와 섞여 있어도 지우는 것을 놓치지 않게 한다. */
internal const val REMOVED = " 삭제"

private val List<Card>.removed get() = count { it.entry is Entry.Remove }

/** 확인 카드의 단추에 적는 말. 적는 것과 지우는 것이 섞였으면 둘 다 적는다. */
val List<Card>.confirmLabel get() = when (removed) {
    0 -> (if (size > 1) "${size}건 " else "") + "기록하기"
    size -> (if (size > 1) "${size}건 " else "") + "지우기"
    else -> "${size - removed}건 기록하고 ${removed}건 삭제하기"
}
/** 저장한 뒤 단추가 있던 자리에 적는 말. */
val List<Card>.savedLabel get() = when (removed) {
    0 -> "기록했어요"
    size -> "지웠어요"
    else -> "기록하고 삭제했어요"
}

/** 카드의 단추 대신 말로 확인했을 때의 답. [problem]은 저장하지 못한 까닭이다. */
fun recordedReply(problem: String?) = if (problem == null) Reply("기록했어요", "잘못 적었으면 ‘되돌려줘’라고 말해 주세요.")
    else Reply("기록하지 못했어요", problem)
fun undoneReply(problem: String?) = if (problem == null) Reply("되돌렸어요", "기록하기 전 내용으로 돌아갔어요.")
    else Reply("되돌리지 못했어요", problem)

/** 되돌린 뒤 지금 기록이 어떤지 말한다. 카드에 보여 준 내용만으로 알 수 없으면 값을 말하지 않는다. */
fun undoneReply(cards: List<Card>, problem: String?): Reply {
    val lines = cards.map { it.restored() ?: return undoneReply(problem) }
    return if (problem != null || lines.isEmpty()) undoneReply(problem) else Reply("되돌렸어요", lines.joinToString("\n"))
}

/** 되돌린 뒤 대화에 붙이는 답. 되돌렸다는 말은 카드의 띠가 하므로 무엇이 어떻게 됐는지만 적는다. */
fun takenBackReply(cards: List<Card>, problem: String?) =
    undoneReply(cards, problem).let { if (problem == null) Reply(it.detail, "") else it }

private fun Card.restored(): String? = when (entry) {
    is Entry.Remove -> "${title.removeSuffix(REMOVED)} 기록을 다시 넣었어요."
    is Entry.Check -> "$title 확인 표시를 뺐어요. 다시 확인 전이에요."
    is Entry.Finish -> "$title 완료 표시를 뺐어요. 다시 확인 전이에요."
    is Entry.Stop -> "$title 해지 기록을 뺐어요."
    is Entry.Charge -> if (entry.id == null) taken else before()
    is Entry.Plan -> if (entry.id == null) taken else before()
    is Entry.Goal -> if (entry.id == null) taken else before()
    is Entry.Task -> if (entry.id == null) taken else before()
    is Entry.Asset -> if (entry.before == null) taken else before()
}

private val Card.taken get() = "$title 기록을 뺐어요."

/** 고치기 전의 값. 카드에 "9,900원 → 12,000원"처럼 두 값이 다 있을 때만 앞의 값을 말한다. */
private fun Card.before(): String? = rows.mapIndexed { index, (label, value) ->
    // 이름이 한글로 끝나지 않으면 "은"과 "는"을 고를 수 없어 항목을 붙여 말한다.
    val name = if (index > 0) label else if (label == "금액" && title.last() in '가'..'힣') title else "$title $label"
    val now = name + (if (name.last().hasFinal()) "은" else "는") + " 다시"
    val old = value.substringBefore(" → ", "")
    when {
        old == "포함" -> "$now 다른 요금에 포함돼요."
        old.isNotEmpty() -> "$now $old${if (old.last().isDigit() || old.last().hasFinal()) "이에요" else "예요"}."
        entry is Entry.Asset && label == "만기" -> "$now 비어 있어요."
        entry is Entry.Asset && " 그대로" in value -> "$title 확인 날짜를 되돌렸어요. 금액은 ${value.substringBefore(" 그대로")} 그대로예요."
        else -> return null
    }
}.joinToString(" ").ifEmpty { null }

/** 확인을 기다리는 사이에 기록이 바뀌었다. */
val expiredReply get() = Reply("다시 말해 주세요", "그 사이에 기록이 바뀌어 저장하지 않았어요.")
const val UNDO_TOO_LATE = "그 뒤에 기록이 또 바뀌어 되돌리지 못했어요. 해당 화면에서 고쳐 주세요."

/** 답 아래의 단추에 적는 말. */
val AssistantLink.label get() = when (this) {
    is AssistantLink.Guide -> "해지 방법 보기"
    is AssistantLink.Review -> "기록 확인하기"
    AssistantLink.Services -> "서비스 선택하기"
    AssistantLink.Records -> "내 기록 보기"
    AssistantLink.Monthly -> "정기지출 보기"
    AssistantLink.AddExpense -> "정기지출 추가하기"
    AssistantLink.Tasks -> "할 일 보기"
    is AssistantLink.CheckSchedule -> "점검 일정 열기"
    AssistantLink.BankPlans -> "입출금 일정 보기"
    AssistantLink.Goals, is AssistantLink.Goal -> "목표 보기"
    is AssistantLink.Suggestion -> "$title 열기"
    AssistantLink.Assets -> "자산 보기"
    AssistantLink.Compare -> "지난달과 비교 보기"
    AssistantLink.Subscriptions -> "구독 보기"
    AssistantLink.Fixed -> "고정비 보기"
    AssistantLink.Insights -> "감지 내역 보기"
    AssistantLink.DetectionSettings -> "자동 감지 설정 보기"
    AssistantLink.RetryDetection -> "감지 기록 다시 읽기"
    AssistantLink.RestoreDetection -> "숨긴 내역 복원하기"
    is AssistantLink.SignalDetail -> when (kind) {
        SignalKind.RECHARGE -> "$name 재청구 확인하기"
        SignalKind.DUPLICATE -> "$name 중복 결제 확인하기"
        SignalKind.SEPARATE -> "$name 따로 결제 확인하기"
        SignalKind.INCREASE -> "$name 가격 인상 확인하기"
        SignalKind.RECURRING -> "$name 정기결제 확인하기"
    }
}
