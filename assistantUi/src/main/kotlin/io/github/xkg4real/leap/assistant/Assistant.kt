package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.Stage
import io.github.xkg4real.leap.followup.forReview
import io.github.xkg4real.leap.followup.subscriptionServices
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

/** Answers can only open a screen. They never submit, update or delete a record. */
sealed interface AssistantLink {
    data class Guide(val serviceId: String) : AssistantLink
    data class Review(val recordId: String) : AssistantLink
    data object Records : AssistantLink
    data object Services : AssistantLink
    data object Monthly : AssistantLink
    data object Fixed : AssistantLink
    data object Subscriptions : AssistantLink
    data object Insights : AssistantLink
}

/** A monthly schedule. Only demo data includes payment outcomes and previous amounts. */
data class SampleCharge(
    val id: String,
    val name: String,
    val amount: Int,
    val day: Int,
    val fixed: Boolean,
    val previous: Int,
)

internal data class Reply(
    val title: String,
    val detail: String,
    val link: AssistantLink? = null,
    val draft: String? = null,
)

internal fun won(value: Number) = NumberFormat.getIntegerInstance(Locale.KOREA).format(value) + "원"
private fun List<SampleCharge>.total() = won(sumOf { it.amount.toLong() })
private fun List<SampleCharge>.lines() = joinToString("\n") { "${it.day}일  ${it.name} · ${won(it.amount)}" }
private val dayFormat = DateTimeFormatter.ofPattern("yyyy년 M월 d일", Locale.KOREAN)
internal fun date(day: Long) = LocalDate.ofEpochDay(day).format(dayFormat)
private val aliases = mapOf(
    "chatgpt" to listOf("chatgpt", "챗gpt", "챗지피티"),
    "claude" to listOf("claude", "클로드"),
    "netflix" to listOf("넷플릭스", "netflix"),
    "youtube" to listOf("youtube", "유튜브"),
    "spotify" to listOf("spotify", "스포티파이"),
)
internal val fixedBills = mapOf("통신비" to "mobile", "전기요금" to "power", "보험료" to "insurance")

/** Classify the question locally, then derive all figures, dates and destinations from this snapshot. */
internal class Assistant(
    private val records: List<FollowUp>,
    private val today: Long,
    private val samples: List<SampleCharge>?,
    private val demo: Boolean = samples != null,
    private val signals: List<Signal> = emptyList(),
) {
    private val now = LocalDate.ofEpochDay(today)
    private val noAmounts = Reply("결제 금액은 기록하지 않아요",
        "이 앱에는 직접 기록한 해지 신청일과 확인 예정일만 있어요. ‘오늘 확인할 구독은?’이라고 물어보세요.",
        AssistantLink.Records)

    fun answer(question: String): Reply {
        val intent = IntentModel.predict(question)
        val text = question.take(IntentModel.MAX_LENGTH).lowercase().filter { it.isLetterOrDigit() }
        val matches = aliases.filterValues { names -> names.any { it in text } }.keys
        if (matches.size > 1) return Reply("구독을 하나씩 알려주세요", "서비스 한 곳씩 확인해야 결제처와 날짜를 정확하게 안내할 수 있어요.")
        val id = matches.singleOrNull()
        val service = subscriptionServices.find { it.id == id }
        if (!demo && samples != null && question.length <= IntentModel.MAX_LENGTH) {
            editGuide(text, id)?.let { return it }
            if (editRequest.containsMatchIn(text)) return Reply("직접 등록하거나 수정해 주세요",
                "대화에서는 정기지출을 변경할 수 없어요. ‘정기지출 수정 방법’이라고 물어보세요.")
        }
        val selected = records.filter { id == null || it.serviceId == id }.forReview(today)
        // The host supplies synthetic signals only for the detection demo.
        if (signals.isNotEmpty() || (!demo && samples != null)) {
            insightReply(intent, text, id, now, signals)?.let { return it }
        }
        return when (intent) {
            QuestionIntent.HELP -> Reply("구독에 관해 물어보세요", when {
                samples == null -> "내 기록에서 확인할 구독을 찾거나 결제처별 해지 방법과 재청구 문의를 안내해요."
                demo -> "예시 내역으로 이달 지출과 다음 결제일을 알려드려요. 해지 방법과 재청구 문의도 도와드려요."
                else -> "직접 등록한 일정과 저장한 결제 알림을 살펴봐요. ‘지출을 줄이려면?’ 또는 ‘중복 결제 있어?’라고 물어보세요."
            })
            QuestionIntent.INSIGHTS -> Reply("감지 내역은 내 기록에서 확인할 수 있어요",
                "저장한 결제 알림으로 가격 인상이나 정기결제 후보를 찾아요. 실제 내역은 명세서에서 확인해 주세요.")
            QuestionIntent.UNKNOWN -> Reply("그 질문은 답하기 어려워요",
                "구독과 결제 일정만 안내할 수 있어요. ‘넷플릭스 해지 방법 알려줘’처럼 물어보세요.")
            QuestionIntent.CANCEL -> if (service == null) {
                Reply("어떤 구독인지 선택해 주세요", "영수증에서 결제처를 확인하면 해지할 곳을 찾을 수 있어요.", AssistantLink.Services)
            } else {
                val channel = selected.singleOrNull()?.channel?.label
                Reply("${service.name} 해지 방법",
                    (channel?.let { "기록한 결제처는 ${it}예요. " } ?: "영수증에서 결제처를 먼저 확인해 주세요. ") +
                        "해당 결제처에서 직접 해지하고 완료 안내를 확인하세요. 앱 삭제만으로는 해지되지 않아요.",
                    AssistantLink.Guide(service.id))
            }
            QuestionIntent.INQUIRY -> inquiry(selected)
            QuestionIntent.REVIEW -> {
                if ("오늘" in text || "확인할" in text || "명세서" in text) {
                    val due = selected.filter { it.stage(today) == Stage.DUE }
                    if (due.isEmpty()) Reply("오늘 확인할 구독이 없어요",
                        "확인일이 되었고 아직 결과를 기록하지 않은 구독만 표시해요.",
                        if (selected.isEmpty()) AssistantLink.Services else AssistantLink.Records)
                    else reviews(due, "기록")
                } else reviews(selected, "기록")
            }
            QuestionIntent.UPCOMING -> {
                val waiting = selected.filter { it.outcome == Outcome.WAITING }
                val reviewOnly = !demo && waiting.isNotEmpty() && "고정비" !in text &&
                    fixedBills.keys.none { it in text } && samples.orEmpty().none { id == null || it.id == id }
                if (samples == null || reviewOnly) reviews(waiting.sortedBy { it.dueDay }, "확인 일정")
                else spending(intent, id, text)
            }
            else -> spending(intent, id, text)
        }
    }

    private fun inquiry(selected: List<FollowUp>): Reply {
        val charged = selected.filter { it.outcome == Outcome.CHARGED }
        val charge = charged.singleOrNull()
        return when {
            charge != null -> Reply("${charge.service.name} 문의 초안",
                "기록한 날짜와 명세서가 맞는지 확인해 주세요. 자동으로 보내지 않아요.",
                AssistantLink.Review(charge.id), charge.inquiry(::date))
            charged.isNotEmpty() -> Reply("추가 결제 기록이 ${charged.size}건 있어요",
                "문의할 기록을 선택해 주세요.", AssistantLink.Records)
            else -> Reply("명세서부터 확인해 주세요",
                "해지 신청 뒤 실제로 청구됐다면 해당 기록에서 ‘결제 내역이 있어요’를 선택하세요. 문의 초안을 볼 수 있어요.",
                selected.singleOrNull()?.let { AssistantLink.Review(it.id) } ?: AssistantLink.Records)
        }
    }

    private fun reviews(selected: List<FollowUp>, kind: String): Reply {
        if (selected.isEmpty()) return Reply("해당 ${kind}이 없어요",
            "해지 신청일과 다음 결제 예정일을 기록하면 확인할 날짜를 알려드려요.", AssistantLink.Services)
        val due = selected.count { it.stage(today) == Stage.DUE }
        val title = if (due == selected.size) "명세서를 확인할 구독 ${due}건" else "구독 $kind ${selected.size}건"
        val detail = selected.take(4).joinToString("\n") {
            val state = when (it.stage(today)) {
                Stage.DUE -> "확인 필요"
                Stage.UPCOMING -> "확인 예정"
                Stage.CHARGED -> "추가 결제 기록"
                Stage.NO_CHARGE -> "결제 내역 없음으로 기록"
                Stage.RESOLVED -> "문의 해결"
            }
            "${it.service.name} · ${date(it.dueDay)} · $state"
        }
        return Reply(title, detail + if (selected.size > 4) "\n외 ${selected.size - 4}건" else "",
            selected.singleOrNull()?.let { AssistantLink.Review(it.id) } ?: AssistantLink.Records)
    }

    private fun spending(intent: QuestionIntent, id: String?, text: String): Reply {
        val charges = samples ?: return noAmounts
        val items = charges.filter { id == null || it.id == id }
        if (!demo) return schedule(intent, items, text)
        if (items.isEmpty()) return Reply("추적 중인 지출이 없어요",
            "아직 추적하지 않은 후보와 금액이 없는 해지 기록은 합계에서 제외해요.", AssistantLink.Subscriptions)
        val month = "${now.monthValue}월"
        val paid = items.filter { it.day <= now.dayOfMonth }
        val planned = items.filter { it.day > now.dayOfMonth }.sortedBy { it.day }
        val subscriptions = items.filterNot { it.fixed }
        return when (intent) {
            QuestionIntent.TOTAL -> Reply("$month 정기지출 ${items.total()}",
                "결제 완료 ${paid.total()} · 예정 ${planned.total()}\n구독료 ${subscriptions.total()} · 고정비 ${items.filter { it.fixed }.total()}",
                AssistantLink.Monthly)
            QuestionIntent.PAID -> Reply("$month 결제 완료 ${paid.total()}",
                paid.lines().ifEmpty { "아직 결제된 항목이 없어요." }, AssistantLink.Monthly)
            QuestionIntent.UPCOMING -> Reply("$month 남은 결제 ${planned.total()}",
                planned.lines().ifEmpty { "이번 달에 남은 결제가 없어요." }, AssistantLink.Monthly)
            QuestionIntent.SUBSCRIPTIONS -> Reply("$month 구독료 ${subscriptions.total()}",
                subscriptions.lines().ifEmpty { "추적 중인 구독이 없어요." }, AssistantLink.Subscriptions)
            QuestionIntent.FIXED -> {
                val bills = items.filter { it.fixed }
                val selected = bills.filter { it.name in text }.ifEmpty { bills }
                if (selected.isEmpty()) return Reply("고정비 항목이 없어요", "등록한 고정비를 확인해 주세요.", AssistantLink.Fixed)
                val change = selected.sumOf { it.amount - it.previous }
                val reason = selected.filter { it.amount != it.previous }.joinToString("\n") {
                    "${it.name}  ${won(it.previous)} → ${won(it.amount)}"
                }
                val delta = when {
                    change > 0 -> "지난달보다 ${won(change)} 늘었어요."
                    change < 0 -> "지난달보다 ${won(abs(change))} 줄었어요."
                    else -> "지난달과 같아요."
                }
                Reply("$month ${selected.singleOrNull()?.name ?: "고정비"} ${selected.total()}",
                    listOf(delta, reason).filter { it.isNotEmpty() }.joinToString("\n"), AssistantLink.Fixed)
            }
            QuestionIntent.SAVINGS -> Reply("사용 빈도가 낮은 구독부터 살펴보세요",
                subscriptions.sortedByDescending { it.amount }.lines().ifEmpty { "추적 중인 구독이 없어요." },
                AssistantLink.Subscriptions)
            else -> error("지출 질문만 처리해요")
        }
    }

    // Manual schedules say nothing about whether a debit succeeded, even after the due date.
    private fun schedule(intent: QuestionIntent, items: List<SampleCharge>, text: String): Reply {
        val bills = fixedBills.filterKeys { it in text }
        val fixed = intent == QuestionIntent.FIXED || "고정비" in text || bills.isNotEmpty()
        val subscriptions = intent == QuestionIntent.SUBSCRIPTIONS || "구독" in text
        val link = if (fixed) AssistantLink.Fixed else AssistantLink.Subscriptions
        val selected = items.filter { item ->
            when {
                bills.isNotEmpty() -> item.fixed && (item.id in bills.values || item.name in bills)
                intent == QuestionIntent.SUBSCRIPTIONS -> !item.fixed
                intent == QuestionIntent.FIXED -> item.fixed
                subscriptions && !fixed -> !item.fixed
                fixed && !subscriptions -> item.fixed
                else -> true
            }
        }.sortedBy { it.day }
        if (selected.isEmpty()) return Reply("등록한 정기지출이 없어요",
            if (fixed) "고정비 → 정기지출 추가에서 금액과 결제일을 등록해 주세요."
            else "구독 또는 고정비 → 정기지출 추가에서 금액과 결제일을 등록해 주세요.", link)

        val month = "${now.monthValue}월"
        val upcoming = selected.filter { it.day >= now.dayOfMonth }
        return when (intent) {
            QuestionIntent.TOTAL -> Reply("$month 정기지출 예정 ${selected.total()}",
                "구독료 ${selected.filterNot { it.fixed }.total()} · 고정비 ${selected.filter { it.fixed }.total()}\n" +
                    "오늘부터 말일까지 예정 ${upcoming.total()}\n직접 등록한 일정으로 계산했어요.", AssistantLink.Monthly)
            QuestionIntent.PAID -> Reply("실제 결제 여부는 알 수 없어요",
                "등록한 날짜와 금액은 예정 내역이에요. 실제로 낸 금액은 카드나 계좌 명세서에서 확인해 주세요.", AssistantLink.Monthly)
            QuestionIntent.UPCOMING -> if (upcoming.isEmpty()) {
                Reply("이번 달에 남은 결제 일정이 없어요", "등록한 결제 예정일이 모두 지났어요. 실제 출금 여부는 명세서에서 확인해 주세요.", AssistantLink.Monthly)
            } else Reply("$month 남은 결제 예정 ${upcoming.total()}", "오늘부터 말일까지\n${upcoming.lines()}", AssistantLink.Monthly)
            QuestionIntent.SUBSCRIPTIONS -> Reply("$month 구독료 예정 ${selected.total()}", selected.lines(), AssistantLink.Subscriptions)
            QuestionIntent.FIXED -> Reply("$month ${bills.keys.singleOrNull() ?: "고정비"} 예정 ${selected.total()}",
                selected.lines() + "\n지난달 청구 내역이 없어 변동 금액은 알 수 없어요.", AssistantLink.Fixed)
            QuestionIntent.SAVINGS -> Reply("예정 금액이 큰 항목부터 살펴보세요",
                savingsAdvice(emptyList(), selected) + "\n" + selected.sortedByDescending { it.amount }.lines(),
                if (selected.all { it.fixed }) AssistantLink.Fixed
                else if (selected.none { it.fixed }) AssistantLink.Subscriptions else AssistantLink.Monthly)
            else -> error("지출 질문만 처리해요")
        }
    }

    // Only answer explicit how-to questions. An instruction to change a charge is not a guide request.
    private fun editGuide(text: String, serviceId: String?): Reply? {
        val topic = if (serviceId != null) aliases.getValue(serviceId).fold(text) { t, name -> t.replace(name, "") } else text
        val match = editQuestion.matchEntire(topic) ?: return null
        if (serviceId == null && match.groups[1] == null && match.groups[2] == null) return null
        val fixed = topic.startsWith("고정비") || fixedBills.keys.any { topic.startsWith(it) }
        val section = if (fixed) "고정비" else if (serviceId != null || topic.startsWith("구독")) "구독" else "구독 또는 고정비"
        return Reply("정기지출 수정 방법", "$section 화면에서 등록한 항목을 선택해 금액이나 결제일을 수정하세요.",
            if (fixed) AssistantLink.Fixed else AssistantLink.Subscriptions)
    }

    private companion object {
        val editRequest = Regex("(수정|변경|추가|등록|삭제)해(줘|주|라|봐)")
        val editQuestion = Regex(
            "(정기지출|구독료?|고정비|통신비|전기요금|보험료)?(금액|결제일|납부일)?[을를]?" +
                "((수정|변경)(하는)?(방법|법)(알려줘|알려주세요)?|어떻게(수정해|변경해|바꿔)(요)?)"
        )
    }
}
