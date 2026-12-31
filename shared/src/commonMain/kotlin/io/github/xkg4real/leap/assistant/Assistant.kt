package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.cancelChoice
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.automation.shopBrand
import io.github.xkg4real.leap.automation.shopNames
import io.github.xkg4real.leap.automation.sumByCurrency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.concept.absence
import io.github.xkg4real.leap.concept.monthChange
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.InquiryDraft
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.Stage
import io.github.xkg4real.leap.followup.forReview
import io.github.xkg4real.leap.followup.subscriptionServices

/** A link only opens a screen. Records change through a confirmed [Card] and never through a link. */
sealed interface AssistantLink {
    data class Guide(val serviceId: String, val channel: BillingChannel? = null) : AssistantLink
    data class Review(val recordId: String) : AssistantLink
    data object Records : AssistantLink
    data object Services : AssistantLink
    data object Monthly : AssistantLink
    data object AddExpense : AssistantLink
    data object BankPlans : AssistantLink
    data object Goals : AssistantLink
    data object Tasks : AssistantLink
    data class Goal(val goalId: String) : AssistantLink
    /** 오늘 화면의 제안을 연다. */
    data class Suggestion(val id: String, val title: String) : AssistantLink
    data object Assets : AssistantLink
    data object Compare : AssistantLink
    data class CheckSchedule(val goalId: String? = null) : AssistantLink
    data object Fixed : AssistantLink
    data object Subscriptions : AssistantLink
    sealed interface Detection : AssistantLink
    data object Insights : Detection
    data object RetryDetection : Detection
    data object DetectionSettings : Detection
    data object RestoreDetection : Detection
    data class SignalDetail(val signalId: String, val name: String, val kind: SignalKind) : Detection
}

enum class DetectionAccess(internal val stopped: String? = null) {
    READY, LOADING, FAILED,
    PERMISSION("알림 접근 권한이 없어 감지가 중지됐어요"),
    PAUSED("자동 감지가 꺼져 있어요"),
    /** 결제 알림을 읽는 기능이 없는 앱. 없는 설정으로 보내지 않는다. */
    NONE;

    internal fun settingsPrompt() = when {
        this == NONE -> Reply("아직 결제 알림을 읽지 않아요",
            "직접 등록한 일정으로만 답해요. 실제로 결제된 금액과 중복 결제는 카드나 계좌 명세서에서 확인해 주세요.")
        stopped != null -> Reply(stopped, "새 결제 알림을 읽을 수 없어요. 설정에서 알림 접근과 자동 감지를 확인해 주세요.",
            AssistantLink.DetectionSettings)
        else -> null
    }
}

internal const val WRONG_PERIOD = "그 기간은 조회할 수 없어요"

/** [SampleCharge.service] of a charge the user named. It has no cancellation guide or aliases. */
const val CUSTOM_SERVICE = "custom"

/**
 * A monthly schedule. Only demo data includes payment outcomes and previous amounts.
 * One service can have several charges, one per account, told apart by [label].
 */
data class SampleCharge(
    val id: String,
    val name: String,
    val amount: Long,
    val day: Int,
    val fixed: Boolean,
    val previous: Long,
    val service: String = id,
    val label: String = "",
    val currency: Currency = Currency.KRW,
    /** The shop name in payment notifications when it differs from [name]. Only for [CUSTOM_SERVICE]. */
    val merchant: String = "",
    /** Months between two charges. */
    val every: Int = 1,
    /** Whether [day] falls in the current month's schedule. Yearly charges, free trials and [included] ones often do not. */
    val billed: Boolean = true,
    /** Epoch day of the next charge, when it is known. */
    val next: Long? = null,
    val trial: Boolean = false,
    /** 처음 결제되는 날. 그 전에는 나가지 않는다. */
    val first: Long? = null,
    /** 해지해 합계와 알림에서 빼기로 한 달. 그 달부터 나가지 않는다. */
    val excludedFrom: YearMonth? = null,
    /** 등록한 날짜. 31일이면 짧은 달에도 31이다. [day]는 이번 달의 길이에 맞춘 날이다. */
    val registered: Int = maxOf(day, next?.let { LocalDate.ofEpochDay(it).dayOfMonth } ?: 0),
) {
    val title get() = if (label.isEmpty()) name else "$name · $label"
    /** Paid as part of another bill, so it costs nothing by itself. */
    internal val included get() = amount == 0L
    internal val price get() = currency.format(amount)
    internal val yearly get() = amount * (12 / every)
    internal val rate get() = when (every) { 1 -> "월 $price"; 12 -> "1년에 $price"; else -> "${every}개월에 $price" }
}

data class Reply(
    val title: String,
    val detail: String,
    val link: AssistantLink? = null,
    val inquiry: InquiryDraft? = null,
    val usesDetection: Boolean = link is AssistantLink.Detection,
    val plan: MonthlyPlan? = null,
    /** 질문의 뜻이나 대상을 알아보지 못한 답. 지원하지 않는 기간처럼 뜻을 알고 거절한 답은 true다. */
    val understood: Boolean = true,
    /** 물은 말을 다르게 읽었을 때 그 질문. 답 위에 보여 준다. */
    val readAs: String? = null,
    /** 눌러서 바로 보낼 수 있는 말. */
    val choices: List<String> = emptyList(),
    /** 확인을 기다리는 기록. 비어 있지 않아도 사용자가 누르거나 "응"이라고 답하기 전에는 저장하지 않는다. */
    val cards: List<Card> = emptyList(),
    /** 구독을 해지할지 묻는 카드. 단추로만 고르고 "응"이라는 말은 받지 않는다. */
    val cancel: CancelOffer? = null,
) {
    val draft: String? get() = inquiry?.original
}

fun won(value: Long) = Currency.KRW.format(value)
// Never add or convert different currencies. The app has no exchange rate.
internal fun List<SampleCharge>.sums() = sumByCurrency({ it.currency }, { it.amount })
private fun List<SampleCharge>.total() = sums().text()
private fun List<SampleCharge>.lines() = joinToString("\n") { "${it.day}일  ${it.title} · ${it.price}" }
// 주기가 달라도 견줄 수 있게 1년 금액으로 줄 세운다.
internal fun List<SampleCharge>.bySize() = sortedWith(compareBy<SampleCharge> { it.currency }.thenByDescending { it.yearly })
private fun List<SampleCharge>.rates() = joinToString("\n") { "${it.title} · ${it.rate}" }
/** 이번 달 합계에서 빠진 항목의 이유와 다음 결제일. */
private fun SampleCharge.absence() = title + when {
    included -> " · 다른 요금에 포함돼 따로 내지 않아요"
    next == null -> " · 예정된 결제가 없어요"
    trial -> " · 무료 체험 중 · ${date(next)}부터 $rate"
    else -> " · $rate · 다음 결제 ${date(next)}"
}
internal fun date(day: Long) = fullDate(day)
private val aliases = IntentModel.serviceAliases
internal val fixedBills = mapOf("통신비" to "mobile", "전기요금" to "power", "보험료" to "insurance")
internal fun String.includes(vararg terms: String) = terms.any { it in this }
internal fun String.isDuplicate() = includes("중복", "이중", "두번")

internal enum class QueryPeriod(val label: String) {
    DEFAULT("전체 기간"), TODAY("오늘"), THIS_MONTH("이번 달"), LAST_MONTH("지난달"), UNSUPPORTED("");

    companion object {
        private val other = Regex(
            "(다다음|다음|지지난|저저번|전전)(달|월)|(이번|다음|지난|저번)(주|해|년)|" +
                "익월|내달|내년|작년|올해|어제|내일|[0-9]+[년월일주]"
        )

        fun requested(text: String): QueryPeriod {
            if (other.containsMatchIn(text)) return UNSUPPORTED
            val periods = buildList {
                if ("오늘" in text) add(TODAY)
                if (text.includes("이번달", "이달")) add(THIS_MONTH)
                if (text.includes("지난달", "저번달", "전월")) add(LAST_MONTH)
            }
            return if (periods.isEmpty()) DEFAULT else periods.singleOrNull() ?: UNSUPPORTED
        }
    }
}

/** Classify the question locally, then derive all figures, dates and destinations from this snapshot. */
class Assistant(
    internal val records: List<FollowUp>,
    internal val today: Long,
    internal val samples: List<SampleCharge>?,
    internal val demo: Boolean = samples != null,
    internal val signals: List<Signal> = emptyList(),
    internal val access: DetectionAccess = DetectionAccess.READY,
    private val hiddenSignals: List<Signal> = emptyList(),
    bankPlans: List<BankPlan> = emptyList(),
    internal val receipts: List<Payment> = emptyList(),
    internal val assets: List<AssetBalance> = emptyList(),
    goals: List<GoalView> = emptyList(),
    internal val advice: List<Advice> = emptyList(),
    /** 답에는 쓰지 않지만 사용자가 직접 지은 이름. 예시를 둘러볼 때 내 기록의 이름처럼, 문장을 밖으로 보낼 때 가리기만 한다. */
    otherNames: List<String> = emptyList(),
    /** 보내기를 누른 문장을 받는 바깥 회사나 모델의 이름. 연결하지 않았으면 비워 둔다. */
    internal val outside: String? = null,
    /** 기록을 보고 답하는 비서의 회사. 비서를 켜 둔 동안에만 있다. 그동안에는 기록이 휴대폰에만 있다고 말하지 않는다. */
    internal val secretary: String? = null,
    /** 비서에게 물은 말이 LEAP 서버를 거친다. */
    internal val relayed: Boolean = false,
    /** 감지 내역을 아직 읽지 못해 문장에서 가릴 이름을 모른다. */
    private val unread: Boolean = access == DetectionAccess.LOADING || access == DetectionAccess.FAILED,
) {
    internal val goals = goals.filterNot { PrivateInput.mayContainSecret(it.title) }
    internal val names = OwnNames(samples.orEmpty())
    /** 결제 알림에 나온 가게와 문장에서 그 이름을 찾는 규칙. 물을 때마다 새로 만들지 않는다. */
    internal val shopWords: List<Pair<String, Regex>> by lazy { receipts.filter { it.merchantId == "shop" }.map { shopBrand(it.displayMerchant) }.distinct().map { it to shopWord(it) } }
    internal val now: LocalDate = LocalDate.ofEpochDay(today)
    internal val plans = bankPlans
    internal val dictation = Dictation(now, samples.orEmpty(), plans, assets, records, goals, access != DetectionAccess.NONE,
        // 결제 알림에서 읽은 가맹점도 가린다. 병원 이름처럼 생활이 드러나는 말이 있다.
        otherNames + receipts.shopNames())
    private val noAmounts = Reply("결제 금액은 기록하지 않아요",
        "이 앱에는 직접 기록한 해지 신청일과 확인 예정일만 있어요. ‘오늘 확인할 구독은?’이라고 물어보세요.",
        AssistantLink.Records)

    /** "전기세"를 "전기요금"으로 읽는다. 사용자가 직접 붙인 이름이 있으면 그 이름을 그대로 둔다. */
    internal fun everyday(question: String) = everydayKeeping(question, names.spoken)

    /**
     * 기기 밖으로 보내도 되는 문장인지. 사용자가 직접 붙인 이름이나 결제 알림에서 읽은 가맹점이 들어 있으면 보내지 않는다. 바깥에서는 그 이름의 뜻도 알 수 없다.
     * 줄여 부르거나 한 글자 틀리게 적은 이름도 답할 때 알아듣는 만큼 보낼 때도 알아본다.
     * 보내기 전에 문장을 그대로 보여 주고 한 번씩 허락받는 절차는 화면이 맡는다.
     * 둘러보기와 내 기록 가운데 통로가 맡는 쪽인지는 [reach]로 확인한다.
     */
    fun maySend(question: String, reach: Reach = Reach.RECORDS): Boolean {
        val text = IntentModel.compactQuery(question)
        // 금액을 말한 문장은 뜻을 몰라도 내보내지 않는다.
        return !unread && reach.covers(demo) && samples != null && question.length <= IntentModel.MAX_LENGTH && !PrivateInput.mayContainSecret(question) &&
            question.lowercase().money().isEmpty() && !dictation.holdsPrivate(question) && !misspelled(question) &&
            (names.spoken + (plans.map { it.label } + assets.map { it.name }).map(IntentModel::compactQuery)).none { it.isNotEmpty() && it in text }
    }

    /**
     * 기록을 바깥에 맡길 때 보낼 문장. 금액, 날짜와 직접 붙인 이름은 번호로 바꾼다. 다 가리지 못하면 null이고 보내지 않는다.
     * [maySend]처럼 통로가 맡는 대화인지 확인하고, 보여 준 뒤 한 번씩 허락받는 절차는 화면이 맡는다.
     */
    fun mask(sentence: String, reach: Reach = Reach.RECORDS): MaskedSentence? =
        if (unread || !reach.covers(demo) || samples == null || sentence.length > IntentModel.MAX_LENGTH || mayHoldSecret(sentence)) null else dictation.mask(sentence)

    /**
     * [said]에서 [router]에 맡길 수 있는 것. 기록도 맡는 통로에서는 묻는 말에 가릴 것이 하나라도 있으면 보내지 않는다.
     * 되묻는 말에 답한 것([answering])은 앞에서 말한 기록에 딸린 말이라 기록으로 따로 맡기지 않는다.
     */
    fun offer(said: String, router: QuestionRouter, answering: Boolean = false): Offer {
        if (!router.reach.covers(demo) || samples == null) return Offer.None
        if (unread) return Offer.Unread
        val plain = maySend(said, router.reach)
        if (!router.takesRecords) return if (plain) Offer.Question else Offer.None
        val masked = mask(said, router.reach) ?: return if (answering) Offer.None else Offer.Unmasked
        return when {
            plain && !masked.hides -> Offer.Question
            answering -> Offer.None
            dictation.asks(said) -> Offer.Private
            // 한 글자 틀리게 적은 이름은 번호로 바뀌지 않고 남는다.
            misspelled(masked.text) -> Offer.Unmasked
            else -> Offer.Record(masked)
        }
    }

    /** 바깥에서 고른 [codes]로 되묻거나 확인 카드를 만든다. 쓸 수 없는 답이면 null이다. */
    fun fill(masked: MaskedSentence, codes: List<RecordCode>): ConversationReply? = dictation.fill(masked, codes)

    /** 문장 전체가 정해진 형식에 맞을 때의 답. 비슷한 말로 짐작하지 않는다. */
    internal fun exact(question: String): Reply? {
        val text = IntentModel.compactQuery(question)
        assetReply(text, assets, now, names.mentioned(text).names.isNotEmpty())?.let { return it }
        receiptReply(text, receipts, access, now)?.let { return it }
        // The walkthrough without notifications still compares the previous amounts in its sample.
        if (samples != null && !(demo && receipts.isEmpty())) {
            compareReply(question, receipts, samples, names, access, now)?.let { return it }
        }
        if (samples != null) planReply(text, samples, plans, access != DetectionAccess.NONE)?.let { return it }
        return namedPlanReply(text, now, plans) ?: bankReply(text, now, plans)
    }

    fun answer(asked: String): Reply {
        if (asked.length > IntentModel.MAX_LENGTH) return Reply("질문이 너무 길어요", "질문을 짧게 적어 주세요.")
        if (mayHoldSecret(asked)) return Reply("민감한 정보는 입력하지 마세요",
            "계좌번호, 카드번호, 인증번호 없이 다시 물어보세요.")
        val question = everyday(asked)
        val text = IntentModel.compactQuery(question)
        exact(question)?.let { return it }
        val own = names.mentioned(text)
        val intent = IntentModel.predict(question, names.spoken)
        val matches = aliases.filterValues { names -> names.any { it in text } }.keys
        val bills = fixedBills.filterKeys { it in text }
        if (matches.size + bills.size + own.names.size > 1) return Reply("항목을 하나씩 알려주세요", "서비스 한 곳씩 확인해야 결제처와 날짜를 정확하게 안내할 수 있어요.")
        val id = matches.singleOrNull()
        val service = subscriptionServices.find { it.id == id }
        if (!demo && samples != null) {
            editGuide(text, id)?.let { return it }
            if (editRequest.containsMatchIn(text)) return Reply("무엇을 어떻게 바꿀지 알려 주세요",
                "이름과 바꿀 내용을 함께 말하면 확인한 뒤 바꿔 드려요. 예를 들면 ‘넷플릭스 17,000원으로 바꿔줘’예요.")
        }
        val duplicate = text.isDuplicate()
        val draft = text.includes("문의", "초안", "문구", "고객센터", "환불")
        val recharge = text.includes("해지", "재결제", "재청구", "추가결제")
        val period = QueryPeriod.requested(text)
        // 알림을 읽지 않는 앱은 해지한 뒤의 재청구를 직접 적은 해지 기록으로 답한다.
        val fromRecords = access == DetectionAccess.NONE && period == QueryPeriod.DEFAULT
        val detection = intent == QuestionIntent.INSIGHTS ||
            (intent == QuestionIntent.INQUIRY && (duplicate || !draft && !fromRecords))
        val supportsPeriod = when (period) {
            QueryPeriod.DEFAULT -> true
            QueryPeriod.UNSUPPORTED -> false
            QueryPeriod.TODAY -> detection || intent == QuestionIntent.REVIEW
            QueryPeriod.THIS_MONTH -> detection || intent !in listOf(QuestionIntent.INQUIRY, QuestionIntent.REVIEW)
            QueryPeriod.LAST_MONTH -> detection || (demo && intent == QuestionIntent.FIXED && "지난달보다" in text)
        }
        if (!supportsPeriod && (intent != QuestionIntent.UNKNOWN || text.includes("지출", "구독", "고정비", "결제", "감지"))) {
            return Reply(WRONG_PERIOD, if (access == DetectionAccess.NONE) "정기지출은 이번 달 기준으로만 계산해요."
                else "정기지출은 이번 달 기준이에요. 감지 내역은 오늘, 이번 달 또는 지난달로 물어보세요.")
        }
        if (intent != QuestionIntent.UNKNOWN && intent != QuestionIntent.HELP) {
            if (!IntentModel.supportsScope(question, names.spoken)) return Reply("조회할 대상을 확인하지 못했어요",
                "지원하는 서비스 이름이나 고정비 항목을 확인해 주세요. 전체 금액은 ‘이번 달 정기지출 합계’로 물어보세요.", understood = false)
            if (own.names.isNotEmpty() && intent == QuestionIntent.CANCEL) return Reply("결제처에서 해지 방법을 확인해 주세요",
                "직접 추가한 항목은 따로 안내가 없어요. 가입한 곳의 고객센터나 매장, 앱에서 신청해 주세요. 남은 기간과 위약금도 함께 물어보세요.", AssistantLink.Subscriptions,
                choices = listOfNotNull(own.names.singleOrNull()?.let { cancelChoice(it) }))
            if (own.names.isNotEmpty() && !detection && intent in listOf(QuestionIntent.INQUIRY, QuestionIntent.REVIEW)) {
                return Reply("직접 추가한 항목은 해지 기록이 없어요",
                    (if (access == DetectionAccess.NONE) "등록한 금액과 날짜만 알려드려요." else "등록한 금액과 날짜, 저장한 결제 알림만 알려드려요.") +
                        " 실제 청구 내역은 명세서에서 확인해 주세요.", AssistantLink.Monthly)
            }
            if (duplicate && recharge) return Reply("어떤 결제인지 알려주세요", "중복 결제와 해지 후 재청구를 나눠서 물어보세요.")
            if (intent == QuestionIntent.INQUIRY && draft && !duplicate && !recharge) {
                return Reply("어떤 문의를 준비할까요?", "‘중복 결제 확인’ 또는 ‘해지 후 재청구 문의 문구’로 물어보세요.")
            }
            if ((bills.isNotEmpty() || "고정비" in text) && !detection &&
                intent in listOf(QuestionIntent.CANCEL, QuestionIntent.INQUIRY, QuestionIntent.REVIEW)
            ) return Reply("구독 기록만 확인할 수 있어요", "고정비의 납부와 해지는 해당 결제처에서 확인해 주세요.")
        }
        val selected = records.filter { id == null || it.serviceId == id }.forReview(today)
        val hasDetection = signals.isNotEmpty() || hiddenSignals.isNotEmpty() || (!demo && samples != null)
        if (hasDetection && (detection || intent == QuestionIntent.SAVINGS)) {
            insightReply(intent, text, id, now, signals, hiddenSignals, access, period, own.merchants)?.let { return it }
        }
        return when (intent) {
            QuestionIntent.HELP -> Reply("묻거나, 말로 기록하면 돼요", when {
                samples == null -> "내 기록에서 확인할 구독을 찾거나 결제처별 해지 방법과 재청구 문의를 안내해요."
                demo -> "예시 내역으로 이달 지출과 다음 결제일, 해지 방법을 알려드려요. ‘넷플릭스 17,000원으로 바꿔줘’처럼 말하면 확인한 뒤 바꿔요."
                else -> "정기지출, 월급과 적금, 자산, 목표를 물어보세요. ‘넷플릭스 17,000원 매달 5일’처럼 말하면 확인한 뒤 기록해요. 해지 방법과 먼저 챙길 일도 알려드려요."
            })
            QuestionIntent.INSIGHTS -> access.takeIf { it == DetectionAccess.NONE }?.settingsPrompt() ?: Reply("감지 내역은 내 기록에서 확인할 수 있어요",
                "저장한 결제 알림으로 가격 인상이나 정기결제 후보를 찾아요. 실제 내역은 명세서에서 확인해 주세요.")
            QuestionIntent.UNKNOWN -> Reply("그 질문은 답하기 어려워요",
                "구독과 고정비, 월급과 저축, 자산, 목표에 대해 답해요. 실제 계좌 잔액과 거래는 은행에서 확인해 주세요.", understood = false)
            QuestionIntent.CANCEL -> if (service == null) {
                Reply("어떤 구독인지 선택해 주세요", "영수증에서 결제처를 확인하면 해지할 곳을 찾을 수 있어요.", AssistantLink.Services)
            } else {
                val channel = selected.singleOrNull()?.channel?.label
                Reply("${service.name} 해지 방법",
                    (channel?.let { "기록한 결제처는 ${it}예요. " } ?: "영수증에서 결제처를 먼저 확인해 주세요. ") +
                        "해당 결제처에서 직접 해지하고 완료 안내를 확인하세요. 앱 삭제만으로는 해지되지 않아요.",
                    AssistantLink.Guide(service.id))
            }
            QuestionIntent.INQUIRY -> if (duplicate || (detection && period != QueryPeriod.DEFAULT)) {
                Reply("감지 내역을 확인할 수 없어요", "중복 결제나 재청구 여부를 카드 또는 계좌 명세서에서 확인해 주세요.",
                    AssistantLink.Records)
            } else inquiry(selected)
            QuestionIntent.REVIEW -> {
                if ("오늘" in text || "확인할" in text || "명세서" in text) {
                    val due = selected.filter { record ->
                        record.stage(today) == Stage.DUE || signals.any { it.reviewId == record.id }
                    }
                    if (due.isEmpty()) Reply("오늘 확인할 구독이 없어요",
                        "직접 기록한 해지 일정 중 확인일이 된 미확인 기록을 살펴봤어요.",
                        if (selected.isEmpty()) AssistantLink.Services else AssistantLink.Records, usesDetection = true)
                    else reviews(due, "기록", onlyDue = true)
                } else reviews(selected, "기록")
            }
            QuestionIntent.UPCOMING -> {
                val waiting = selected.filter { it.outcome == Outcome.WAITING }
                val reviewOnly = !demo && waiting.isNotEmpty() && "고정비" !in text &&
                    fixedBills.keys.none { it in text } && samples.orEmpty().none { id == null || it.service == id }
                if (samples == null || reviewOnly) reviews(waiting.sortedBy { it.dueDay }, "확인 일정")
                else spending(intent, id, text)
            }
            else -> spending(intent, id, text)
        }
    }

    /** 기록한 결제처가 하나뿐일 때만 그 결제처로 안내한다. */
    internal fun recorded(service: String) = records.filter { it.serviceId == service }.map { it.channel }.distinct().singleOrNull()

    internal val planned get() = monthlyPlan(samples.orEmpty(), plans)
    internal val heaviest get() = samples.orEmpty().filterNot { it.fixed || it.included }.bySize().firstOrNull()

    /** 등록한 기록을 한 줄씩. 적지 않은 것은 쓰지 않는다. */
    internal fun overview(): List<String> = buildList {
        val month = "${now.monthValue}월"
        val billed = samples.orEmpty().filter { it.billed }
        if (billed.isNotEmpty()) {
            val left = billed.filter { if (demo) it.day > now.dayOfMonth else it.day >= now.dayOfMonth }
            add("$month 정기지출 ${billed.sums().text()}" + if (left.isEmpty()) "" else " · 남은 결제 ${left.sums().text()}")
        }
        val plan = planned
        if (plan != null) add("월급 ${won(plan.salary)}에서 등록한 지출과 저축을 빼면 " +
            if (plan.unallocated < 0) "${won(-plan.unallocated)} 모자라요" else "${won(plan.unallocated)} 남아요. 생활비는 빼지 않았어요")
        else plans.filter { it.kind == BankKind.SALARY }.takeIf { it.isNotEmpty() }?.let { add("월급 ${won(it.sumOf { plan -> plan.amount })}") }
        if (assets.any { it.amount > 0 }) {
            val owed = assets.filter { it.kind.debt }.sumOf { it.amount }
            add((if (owed > 0) "순자산 " else "자산 ") + won(assets.filterNot { it.kind.debt }.sumOf { it.amount } - owed))
        }
        goals.take(2).forEach { add("${it.title} 목표 · ${it.detail.substringAfterLast("\n")}") }
    }

    private fun inquiry(selected: List<FollowUp>): Reply {
        val charged = selected.filter { it.outcome == Outcome.CHARGED }
        val charge = charged.singleOrNull()
        return when {
            charge != null -> Reply("${charge.service.name} 문의 초안",
                "기록한 날짜와 명세서가 맞는지 확인해 주세요. 자동으로 보내지 않아요.",
                AssistantLink.Review(charge.id), charge.inquiryDraft(::date))
            charged.isNotEmpty() -> Reply("추가 결제 기록이 ${charged.size}건 있어요",
                "문의할 기록을 선택해 주세요.", AssistantLink.Records)
            else -> Reply("명세서부터 확인해 주세요",
                "해지 신청 뒤 실제로 청구됐다면 해당 기록에서 ‘결제 내역이 있어요’를 선택하세요. 문의 초안을 볼 수 있어요.",
                selected.singleOrNull()?.let { AssistantLink.Review(it.id) } ?: AssistantLink.Records)
        }
    }

    private fun reviews(selected: List<FollowUp>, kind: String, onlyDue: Boolean = false): Reply {
        if (selected.isEmpty()) return Reply("해당 ${kind}이 없어요",
            "해지 신청일과 다음 결제 예정일을 기록하면 확인할 날짜를 알려드려요.", AssistantLink.Services)
        val linked = signals.filter { it.reviewId != null }.associateBy { it.reviewId }
        val due = selected.count { it.stage(today) == Stage.DUE || it.id in linked }
        val title = if (due == selected.size) "명세서를 확인할 구독 ${due}건" else "구독 $kind ${selected.size}건"
        val detail = selected.take(4).joinToString("\n") {
            val state = when (it.stage(today)) {
                Stage.DUE -> "확인 필요"
                Stage.UPCOMING -> "확인 예정"
                Stage.CHARGED -> "추가 결제 기록"
                Stage.NO_CHARGE -> "확인 시점까지 청구 없음으로 기록"
                Stage.RESOLVED -> "문의 해결"
            }
            val alert = if (it.id in linked) " · 승인 알림 재확인 필요" else ""
            "${it.service.name} · ${date(it.dueDay)} · $state$alert"
        }
        return Reply(title, detail + if (selected.size > 4) "\n외 ${selected.size - 4}건" else "",
            selected.singleOrNull()?.let { AssistantLink.Review(it.id) } ?: AssistantLink.Records,
            usesDetection = onlyDue || selected.any { it.id in linked })
    }

    private fun spending(intent: QuestionIntent, id: String?, text: String): Reply {
        val charges = samples ?: return noAmounts
        val bill = fixedBills.entries.singleOrNull { it.key in text }
        val items = charges.filter {
            when {
                bill != null -> it.fixed && (it.name == bill.key || it.service == bill.value)
                id != null -> !it.fixed && it.service == id
                else -> true
            }
        }.let(names.mentioned(text)::select)
        if (id != null && items.isEmpty()) {
            if (intent == QuestionIntent.SAVINGS) access.settingsPrompt()?.let { return it }
            val name = subscriptionServices.first { it.id == id }.name
            return Reply("등록한 $name 일정이 없어요", "구독 → 정기지출 추가에서 금액과 결제일을 등록해 주세요.",
                AssistantLink.Subscriptions)
        }
        val absent = items.filterNot { it.billed }
        // 이름을 말한 항목이 이번 달에 나가지 않으면 0원이라고 하지 않고 다음 결제일을 알려 준다.
        val asked = id != null || bill != null || items.size < charges.size
        if (asked && items.isNotEmpty() && absent.size == items.size && intent != QuestionIntent.SAVINGS) {
            return Reply("이번 달에는 ${items.singleOrNull()?.title ?: items.first().name} 결제가 없어요",
                absent.joinToString("\n") { it.absence() } + "\n직접 등록한 일정 기준이에요.",
                if (items.all { it.fixed }) AssistantLink.Fixed else AssistantLink.Subscriptions)
        }
        return spending(intent, if (intent == QuestionIntent.SAVINGS) items.filterNot { it.included } else items.filter { it.billed }, absent, text, asked)
    }

    private fun spending(intent: QuestionIntent, items: List<SampleCharge>, absent: List<SampleCharge>, text: String, asked: Boolean): Reply {
        if (!demo) return schedule(intent, items, absent, text, asked)
        if (items.isEmpty()) return Reply("추적 중인 지출이 없어요",
            (if (access == DetectionAccess.NONE) "" else "아직 추적하지 않은 후보와 ") + "금액이 없는 해지 기록은 합계에서 제외해요.",
            AssistantLink.Subscriptions)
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
                val selected = items.filter { it.fixed }
                if (selected.isEmpty()) return Reply("고정비 항목이 없어요", "등록한 고정비를 확인해 주세요.", AssistantLink.Fixed)
                val reason = selected.filter { it.amount != it.previous }.joinToString("\n") {
                    "${it.name}  ${won(it.previous)} → ${won(it.amount)}"
                }
                val delta = monthChange(selected.sumOf { it.amount }, selected.sumOf { it.previous }) + "."
                Reply("$month ${selected.singleOrNull()?.name ?: "고정비"} ${selected.total()}",
                    listOf(delta, reason).filter { it.isNotEmpty() }.joinToString("\n"), AssistantLink.Fixed)
            }
            QuestionIntent.SAVINGS -> Reply("사용 빈도가 낮은 구독부터 살펴보세요",
                subscriptions.bySize().rates().ifEmpty { "추적 중인 구독이 없어요." },
                AssistantLink.Subscriptions)
            else -> error("지출 질문만 처리해요")
        }
    }

    // Manual schedules say nothing about whether a debit succeeded, even after the due date.
    private fun schedule(intent: QuestionIntent, items: List<SampleCharge>, absent: List<SampleCharge>, text: String, asked: Boolean): Reply {
        val bills = fixedBills.filterKeys { it in text }
        val fixed = intent == QuestionIntent.FIXED || "고정비" in text || bills.isNotEmpty()
        val subscriptions = intent == QuestionIntent.SUBSCRIPTIONS || "구독" in text
        val link = if (fixed) AssistantLink.Fixed else AssistantLink.Subscriptions
        fun matches(item: SampleCharge) = when {
            bills.isNotEmpty() -> item.fixed && (item.service in bills.values || item.name in bills)
            intent == QuestionIntent.SUBSCRIPTIONS -> !item.fixed
            intent == QuestionIntent.FIXED -> item.fixed
            subscriptions && !fixed -> !item.fixed
            fixed && !subscriptions -> item.fixed
            else -> true
        }
        val selected = items.filter(::matches).sortedBy { it.day }
        val left = absent.filter(::matches).sortedBy { it.next ?: Long.MAX_VALUE }
        val coming = (selected + left).filter { it.next != null }.minByOrNull { it.next!! }
        if (selected.isEmpty() && left.isNotEmpty()) return Reply("이번 달에 나갈 정기지출이 없어요",
            left.take(5).joinToString("\n") { it.absence() } + (if (left.size > 5) "\n외 ${left.size - 5}건" else "") + "\n직접 등록한 일정 기준이에요.", link)
        val note = if (left.isEmpty()) "" else "\n이번 달에 나가지 않는 ${left.size}건은 뺐어요. 연간 결제나 무료 체험, 다른 요금에 포함된 항목이에요."
        if (selected.isEmpty()) {
            // 처음 쓰는 사람에게는 다른 화면을 거치지 않고 바로 등록하는 길을 보여 준다.
            if (samples.isNullOrEmpty()) return if (intent == QuestionIntent.SAVINGS) Reply("아직 살펴볼 지출이 없어요",
                "정기지출을 등록하${if (access == DetectionAccess.NONE) "면" else "거나 결제 자동 감지를 켜면"} 먼저 확인할 항목을 알려드려요.", AssistantLink.AddExpense)
            else Reply("등록한 정기지출이 없어요",
                "정기지출 추가에서 금액과 결제일을 등록하면 이번 달 합계와 다음 결제일을 알려드려요.", AssistantLink.AddExpense)
            if (intent == QuestionIntent.SAVINGS) access.settingsPrompt()?.let { return it }
            // 다른 지출은 있으므로 무엇이 없는지 이름을 말한다.
            return Reply("적어 둔 ${(bills.keys.singleOrNull() ?: if (fixed) "고정비" else "구독").let { "$it${subjectMark(it)}" }} 없어요",
                "${if (fixed) "고정비" else "구독 또는 고정비"} → 정기지출 추가에서 금액과 결제일을 등록해 주세요.", link)
        }

        val month = "${now.monthValue}월"
        val upcoming = selected.filter { it.day >= now.dayOfMonth }
        // "넷플릭스 얼마야"에 "구독료 예정"이라고만 하면 구독 전체의 금액으로 읽힌다.
        val only = if (asked) selected.map { it.name }.distinct().singleOrNull()?.let { "$it " }.orEmpty() else ""
        return when (intent) {
            QuestionIntent.TOTAL -> Reply("$month 정기지출 예정 ${selected.total()}",
                "구독료 ${selected.filterNot { it.fixed }.total()} · 고정비 ${selected.filter { it.fixed }.total()}\n" +
                    "오늘부터 말일까지 예정 ${upcoming.total()}\n직접 등록한 일정으로 계산했어요.$note", AssistantLink.Monthly)
            QuestionIntent.PAID -> Reply("실제 결제 여부는 알 수 없어요",
                "등록한 날짜와 금액은 예정 내역이에요. 실제로 낸 금액은 카드나 계좌 명세서에서 확인해 주세요.", AssistantLink.Monthly)
            QuestionIntent.UPCOMING -> if (upcoming.isEmpty()) {
                Reply("이번 달에 남은 결제 일정이 없어요",
                    (coming?.let { "다음 예정은 ${date(it.next!!)} ${it.title} ${it.price}이에요.\n" } ?: "") +
                        "등록한 결제 예정일이 모두 지났어요. 실제 출금 여부는 명세서에서 확인해 주세요.", AssistantLink.Monthly)
            } else Reply("$month 남은 결제 예정 ${upcoming.total()}", "오늘부터 말일까지\n${upcoming.lines()}", AssistantLink.Monthly)
            QuestionIntent.SUBSCRIPTIONS -> Reply("$month ${only}구독료 예정 ${selected.total()}", selected.lines() + note, AssistantLink.Subscriptions)
            QuestionIntent.FIXED -> Reply("$month ${bills.keys.singleOrNull() ?: names.mentioned(text).names.singleOrNull() ?: "고정비"} 예정 ${selected.total()}",
                selected.lines() + "\n지난달 청구 내역이 없어 변동 금액은 알 수 없어요.$note", AssistantLink.Fixed)
            QuestionIntent.SAVINGS -> {
                val warning = access.stopped?.let { "$it. 직접 등록한 일정만 비교했어요.\n" }.orEmpty()
                Reply("예정 금액이 큰 항목부터 살펴보세요",
                    warning + savingsAdvice(emptyList(), selected) + "\n" + selected.bySize().rates(),
                    if (selected.all { it.fixed }) AssistantLink.Fixed
                    else if (selected.none { it.fixed }) AssistantLink.Subscriptions else AssistantLink.Monthly,
                    usesDetection = true)
            }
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
        return Reply("정기지출 수정 방법", "여기에 ‘넷플릭스 17,000원으로 바꿔줘’처럼 말해도 돼요. $section 화면에서 등록한 항목을 눌러 직접 고칠 수도 있어요.",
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
