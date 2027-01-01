package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.AssistantLink
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.IntentModel
import io.github.xkg4real.leap.assistant.SpendKind
import io.github.xkg4real.leap.assistant.SpendPeriod
import io.github.xkg4real.leap.assistant.SpendingReport
import io.github.xkg4real.leap.assistant.changeText
import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.automation.payeeCategory
import io.github.xkg4real.leap.automation.sameShop
import io.github.xkg4real.leap.automation.shopBrand
import io.github.xkg4real.leap.automation.sumByCurrency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.cancelAsk
import io.github.xkg4real.leap.concept.CALENDAR_MONTHS
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Idea
import io.github.xkg4real.leap.concept.IdeaPage
import io.github.xkg4real.leap.concept.MonthCalendar
import io.github.xkg4real.leap.concept.MonthSchedule
import io.github.xkg4real.leap.concept.TodayBoard
import io.github.xkg4real.leap.concept.absence
import io.github.xkg4real.leap.concept.asShown
import io.github.xkg4real.leap.concept.change
import io.github.xkg4real.leap.concept.context
import io.github.xkg4real.leap.concept.foreign
import io.github.xkg4real.leap.concept.ideas
import io.github.xkg4real.leap.concept.monthlyAverage
import io.github.xkg4real.leap.concept.net
import io.github.xkg4real.leap.concept.nextPayment
import io.github.xkg4real.leap.concept.on
import io.github.xkg4real.leap.concept.past
import io.github.xkg4real.leap.concept.pendingTasks
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.concept.planSnapshot
import io.github.xkg4real.leap.concept.progress
import io.github.xkg4real.leap.concept.shares
import io.github.xkg4real.leap.concept.status
import io.github.xkg4real.leap.concept.sums
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.shortDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.CancelRoute
import io.github.xkg4real.leap.followup.Outcome
import io.github.xkg4real.leap.followup.forReview
import io.github.xkg4real.leap.followup.storeRoute
import io.github.xkg4real.leap.followup.subscriptionServices
import io.github.xkg4real.leap.json.JsonList
import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson
import kotlin.math.abs

/** 도구 하나가 돌려주는 글의 길이. 넘으면 뒤의 항목을 뺀다. */
private const val MAX_LENGTH = 12_000
/** 답 아래에 펼쳐 볼 확인한 기록의 줄. */
private const val SHOWN_LINES = 8
/** 가게를 말하지 않았을 때 보여 줄 많이 쓴 곳. 이번 달과 지난달을 함께 물어도 [SHOWN_LINES]에 든다. */
private const val TOP_PLACES = 3
private const val MAX_DAYS = 62L
private const val MAX_TODAY = 3
private const val UNKNOWN = "모름"
private const val NO_SALARY = "월급 일정이 없어요"
/** 선택 항목을 끈 사람에게는 합계가 곧 결제 한 건의 금액이거나, 함께 보낸 값에서 빼면 그 금액이 나올 때 이렇게 적는다. */
private const val ALONE = "한 건의 금액을 알 수 있어 보내지 않음"

// 보낸 내역에 적는 기록의 종류.
private const val CHARGES = "정기지출"
private const val PLANS = "입출금 일정"
private const val ASSETS = "자산"
private const val GOALS = "목표"
private const val TASKS = "할 일"
private const val RECORDS = "해지 기록"
private const val SUMS = "결제 합계"
private const val PAYMENTS = "결제한 곳과 금액"
private const val IDEAS = "앱의 제안"

private const val DATE = "2026-12-29처럼 적은 날짜"
private const val MONTH = "2026-12처럼 적은 달"

/** 업종의 이름. 그림 설명(pictograms/categories.json)과 같은 말을 쓴다. */
private val categories = mapOf(
    PayeeCategory.AI to "AI", PayeeCategory.VIDEO to "영상", PayeeCategory.MUSIC to "음악", PayeeCategory.BOOK to "책·뉴스", PayeeCategory.GAME to "게임",
    PayeeCategory.TICKET to "공연·영화", PayeeCategory.CLOUD to "앱·저장 공간", PayeeCategory.SHOPPING to "쇼핑", PayeeCategory.GROCERY to "장보기",
    PayeeCategory.CONVENIENCE to "편의점", PayeeCategory.CAFE to "카페·간식", PayeeCategory.DINING to "음식점", PayeeCategory.DELIVERY to "배달",
    PayeeCategory.FASHION to "옷·잡화", PayeeCategory.BEAUTY to "미용", PayeeCategory.HOME to "가구·생활", PayeeCategory.ELECTRONICS to "전자제품",
    PayeeCategory.KIDS to "육아·장난감", PayeeCategory.PET to "반려동물", PayeeCategory.HOBBY to "취미·문구", PayeeCategory.SPORTS to "운동",
    PayeeCategory.TRANSIT to "대중교통·택시", PayeeCategory.CAR to "주유·주차·자동차", PayeeCategory.TRAVEL to "여행·숙박", PayeeCategory.HEALTH to "병원·약국",
    PayeeCategory.WASH to "세탁·청소", PayeeCategory.TELECOM to "통신", PayeeCategory.UTILITY to "공과금·관리비", PayeeCategory.INSURANCE to "보험",
    PayeeCategory.FINANCE to "금융", PayeeCategory.EDUCATION to "교육", PayeeCategory.GIVING to "기부·모임", PayeeCategory.BUSINESS to "사업·사무",
    PayeeCategory.OTHER to "그 밖",
)

/** 결제 신호의 종류. 선택 항목을 끈 사람에게는 이 이름과 건수만 보낸다. */
private val signalNames = mapOf(
    SignalKind.RECHARGE to "해지 신청 뒤에 결제된 것", SignalKind.DUPLICATE to "같은 결제가 두 번 잡힌 것", SignalKind.SEPARATE to "다른 요금에 포함된 구독이 따로 결제된 것",
    SignalKind.INCREASE to "금액이 오른 것", SignalKind.RECURRING to "정기결제로 보이는 것",
)

private const val FROM_IDEA = "suggestion"
/** `report_today`에서 고를 수 있는 화면. 앱 안의 정해진 경로만 허용한다. */
private val screens = mapOf(
    "charges" to AssistantLink.Monthly, "subscriptions" to AssistantLink.Subscriptions, "fixed" to AssistantLink.Fixed, "plans" to AssistantLink.BankPlans,
    "assets" to AssistantLink.Assets, "goals" to AssistantLink.Goals, "tasks" to AssistantLink.Tasks, "cancellations" to AssistantLink.Records, "compare" to AssistantLink.Compare,
    "payment_signals" to AssistantLink.Insights, FROM_IDEA to null, "none" to null,
)

/** 서비스를 부르는 이름과 그 번호. */
private val serviceNames = IntentModel.serviceAliases.flatMap { (id, names) -> names.map { it to id } }

/** 모델에 그대로 돌려줄 까닭. */
private fun wrong(why: String): Nothing = throw IllegalArgumentException(why)

// ---- 도구의 형식. 두 회사가 모두 받도록 모든 항목을 required에 적고, 비울 수 있으면 null을 허락한다. ----

private fun text(about: String, empty: Boolean = false) =
    JsonObject().put("type", if (empty) JsonList(listOf("string", "null")) else "string").put("description", about)
private fun choice(about: String, options: Collection<String>) = text(about).put("enum", JsonList(options.toList()))
private fun list(about: String, item: JsonObject) = JsonObject().put("type", "array").put("description", about).put("items", item)
private fun form(vararg fields: Pair<String, JsonObject>): JsonObject {
    val properties = JsonObject()
    for ((name, field) in fields) properties.put(name, field)
    return JsonObject().put("type", "object").put("properties", properties).put("required", JsonList(fields.map { it.first })).put("additionalProperties", false)
}

/**
 * 비서가 부르는 도구. 값은 모두 앱의 화면이 쓰는 계산기에서 얻고, 돌려준 금액과 날짜는 [facts]에 적는다.
 * [daily]는 매일 먼저 살펴볼 때만 참이다.
 */
internal class AgentTools(private val book: AgentBook, private val handles: Handles, private val facts: Facts, private val curtain: Curtain, daily: Boolean) : Toolbox {
    private class Tool(val spec: ToolSpec, val doing: String, val run: (JsonObject) -> ToolText)
    /** 결과의 항목 하나. [kind]가 있으면 보낸 내역에 센다. */
    private class Row(val kind: String?, val data: JsonObject, val value: ItemValue? = null)
    private class Rows(val name: String, val items: List<Row>)

    private val ledger = book.ledger
    private val now = book.today.toEpochDay()
    private val thisMonth = YearMonth.from(book.today)
    private val proposals = Proposals(book, handles, facts, curtain)
    private val seen = linkedMapOf<String, LinkedHashSet<String>>()
    private val categoryOf = mutableMapOf<String, PayeeCategory>()
    /** 이 답에서 보낸 합계마다 그 안의 결제. [telling]은 지금 하는 조회의 것이다. */
    private val told = mutableListOf<Pair<Currency, Set<Payment>>>()
    private val telling = mutableListOf<Pair<Currency, Set<Payment>>>()
    private var ideas = emptyList<Idea>()
    /** 해지 카드의 구독을 밖으로 적는 이름. */
    private var cardName = ""
    private var opened: AssistantLink? = null
    private var guide: AssistantLink? = null
    override val today: List<TodayItem>? get() = maskedToday?.map {
        it.copy(title = curtain.reveal(it.title), reason = curtain.reveal(it.reason))
    }
    override var maskedToday: List<TodayItem>? = null
        private set
    override var cancel: CancelOffer? = null
        private set

    private var question = ""
    override fun asked(question: String, previous: List<Card>) {
        this.question = question
        proposals.request = ReviewRequest.read(question, book.ledger, previous)
    }
    override fun amountBatch(question: String, previous: Said?): AmountBatch? =
        proposals.request?.batch(question, previous, handles)

    override var budget: BudgetDraft? = null
        private set

    private fun tool(name: String, doing: String, about: String, vararg fields: Pair<String, JsonObject>, run: (JsonObject) -> ToolText) =
        Tool(ToolSpec(name, about, form(*fields).toString()), doing, run)

    private val tools = listOfNotNull(
        tool("overview", "이번 달 상황을 확인하고 있어요", "지금 상황을 한눈에 봐요. 오늘 날짜와 요일, 이번 달 정기지출과 남은 결제, 다음 결제, 월급에서 남는 돈, 순자산. 계획을 세우거나 무엇부터 볼지 모를 때 먼저 부르세요.") { overview() },
        tool("list_charges", "정기지출을 확인하고 있어요", "구독과 고정비의 이름, 금액, 결제일, 주기, 다음 결제일, 월평균과 합계. 구독이나 매달 나가는 돈을 물으면 부르세요. 실제로 결제된 돈은 spending이에요.",
            "month" to text("$MONTH. 이번 달부터 12개월 뒤까지. 이번 달이면 null", empty = true),
            "query" to text("이름의 일부. 전부 보려면 null", empty = true),
            "kind" to choice("all은 모두, subscription은 구독, fixed는 고정비", listOf("all", "subscription", "fixed"))) { charges(it) },
        tool("calendar", "날짜별 일정을 확인하고 있어요", "날짜별 결제, 들어올 돈, 저축과 이체, 만기, 할 일, 해지 확인일. 며칠에 무엇이 있는지, 어느 기간에 얼마가 나가는지 물으면 부르세요.",
            "from" to text("$DATE. 이번 달 1일부터"), "to" to text("$DATE. from부터 62일 안")) { calendar(it) },
        tool("list_plans", "입출금 일정을 확인하고 있어요", "등록한 월급, 적금, CMA, 이체 일정과 이번 달에 확인했는지, 어느 목표에 이었는지. 월급이나 매달 넣는 돈을 물을 때, 일정을 고치기 전에 부르세요.") { plans() },
        tool("list_assets", "자산을 확인하고 있어요", "직접 적은 예금, 적금, 투자, 현금, 대출의 금액과 만기, 순자산, 지난달과 달라진 금액, 비중. 모아 둔 돈, 빚, 만기를 물으면 부르세요.") { assets() },
        tool("list_goals", "목표를 확인하고 있어요", "모으는 목표와 지출 상한의 지금 값. 모은 금액, 남은 금액, 기한, 달마다 필요한 금액. 목표를 물을 때와 what_if에 넣을 번호가 필요할 때 부르세요.") { goals() },
        tool("list_tasks", "할 일과 해지 기록을 확인하고 있어요", "확인할 일과 이미 해지를 신청한 구독의 기록. 해지가 잘 됐는지 물을 때와 할 일이나 해지 기록을 고치기 전에 부르세요.") { tasks() },
        tool("spending", "결제 합계를 확인하고 있어요", "알림으로 읽은 실제 결제의 합계와 지난달 같은 날짜까지의 비교. 얼마 썼는지, 어디에 많이 썼는지, 지난달보다 늘었는지 물으면 부르세요. 예정된 금액은 list_charges예요.",
            "month" to text("$MONTH. 이번 달과 지난달만 돼요. 이번 달이면 null", empty = true),
            "place" to text("한 결제처만 볼 때 그 이름. 질문에 [가게1]이 있으면 그대로 적어요. 전부 보려면 null", empty = true)) { spending(it) },
        tool("suggestions", "앱의 제안을 살펴보고 있어요", "앱의 규칙이 기록에서 찾은 챙길 일과 그 까닭. 무엇을 줄일지, 무엇을 챙길지 물으면 부르세요.") { suggestions() },
        tool("cancel_guide", "해지 방법을 찾고 있어요", "구독을 해지하는 공식 순서를 결제한 곳별로 알려 줘요. 해지 방법을 물으면 부르세요. 해지 화면을 여는 단추는 앱이 답 아래에 붙이니 주소를 적지 마세요.",
            "service" to text("서비스 이름. 질문에 [가게1]이 있으면 그대로 적어요")) { cancelGuide(it) },
        // 매일 살펴보기에는 답이 없어 카드를 붙일 자리가 없다.
        if (daily) null else tool("offer_cancel", "해지할지 묻는 카드를 만들고 있어요", "사용자가 구독을 해지해 달라고 하면 해지할지 묻는 카드를 답 아래에 띄워요. 묻기만 하고, 해지는 사용자가 카드에서 고른 뒤에 시작해요. 한 번에 하나만 돼요. 어느 구독인지 모르면 먼저 물어보세요.",
            "subscription" to text("등록한 정기지출이면 c1 같은 번호, 아니면 서비스 이름. 질문에 [가게1]이 있으면 그대로 적어요")) { offerCancel(it) },
        tool("what_if", "바꿨을 때를 계산하고 있어요", "정기지출을 빼거나 더 모으거나 더 쓰면 어떻게 달라지는지 앞뒤를 견줘요. 해지하면 얼마 아끼는지, 더 모을 수 있는지, 목표를 이룰 수 있는지 물으면 부르세요. left는 월급에서 정기지출 월평균, 적금, CMA, 정기이체, more_saving, more_spending을 뺀 값이고, short는 목표에 달마다 모자란 금액이에요.",
            "remove" to list("뺄 정기지출의 번호. 없으면 빈 목록", text("c1 같은 번호")),
            "more_saving" to text("매달 더 모을 원화 금액. \"300,000\"처럼 적어요. 없으면 null", empty = true),
            "more_spending" to text("매달 더 쓸 원화 금액. 없으면 null", empty = true),
            "goal" to text("견줄 목표의 번호. g1처럼 적어요. 없으면 null", empty = true),
            "target" to text("모을 금액. goal과 함께 적으면 그 목표의 금액을 바꿔 봐요. 없으면 null", empty = true),
            "deadline" to text("$MONTH. 모을 기한. target을 goal 없이 적으면 꼭 필요해요. 없으면 null", empty = true)) { whatIf(it) },
        tool("calculate", "금액을 계산하고 있어요", "사칙연산을 해요. 합계, 차이, 나눗셈, 비율은 암산하지 말고 이 도구로 계산하세요. 금액에는 통화를 붙여요. 예: (17,000원 + 9,900원) * 12, USD 20.00 * 12.",
            "expression" to text("숫자, 금액, + - * / 와 괄호로 쓴 식"),
            "assume" to text("기록에 없고 사용자가 말하지도 않은 금액을 식에 쓸 때 그 금액. 없으면 null", empty = true)) { calculation(it) },
        Tool(Proposals.spec, "바꿀 내용을 정리하고 있어요") { proposals.propose(it) },
        if (daily) null else tool("draft_budget", "입력할 조건을 대조하고 있어요",
            "예측·구매 점검·저축 점검의 입력 화면을 요청하면 여러 화면을 한 번에 준비해요. 조회·계산·저장·실행은 하지 않아요.",
            "views" to list("요청한 화면만 한 번씩", choice("forecast 현금흐름 예측, purchase 구매 점검, watch 저축 자동 점검", listOf("forecast", "purchase", "watch"))),
            "amounts" to list("이번 질문의 모든 금액을 한 번씩, 없는 항목은 생략", form(
                "field" to choice("income 월 입금, living 월 생활비, price 일회성 구매, extra 매월 추가 지출, cash 현재 잔액, reserve 남길 돈, limit 월 저축 상한",
                    listOf("income", "living", "price", "extra", "cash", "reserve", "limit")),
                "source" to text("질문에서 원까지 그대로 옮긴 금액. 예: 90만 원"))),
            "months" to choice("예측 개월 수. 미지정 또는 예측이 없으면 unset", listOf("3", "6", "12", "unset"))) {
            require(book.draftOnly) { "입력 초안을 따로 요청해야 해요. 조건을 적고 입력 화면을 준비해 달라고 안내하세요." }
            budget = readBudget(question, it)
            ToolText("검토할 조건을 정리했어요.")
        },
        if (!daily) null else tool("report_today", "오늘 할 일을 고르고 있어요", "살펴본 뒤 마지막에 한 번 불러 오늘 할 일을 정해요. 중요한 것부터 세 개까지, 할 일이 없으면 빈 목록.",
            "items" to list("오늘 할 일", form(
                "title" to text("할 일. 20자 안팎"), "reason" to text("왜 오늘 해야 하는지 한 문장. 금액과 날짜는 조회한 값만"),
                "open" to choice("누르면 열 화면. suggestion은 idea에 적은 제안의 화면, none은 없음", screens.keys),
                "idea" to text("다룬 제안의 번호. i1처럼 적어요. 없으면 null", empty = true)))) { report(it) },
    )

    override val specs = tools.map { it.spec }
    override val cards: List<Card> get() = proposals.cards
    override val maskedCards: List<Card> get() = proposals.maskedCards
    override val link: AssistantLink? get() = guide ?: opened
    override val checked: List<Checked> get() = seen.map { (title, lines) ->
        Checked(title, if (lines.size <= SHOWN_LINES) lines.toList() else lines.take(SHOWN_LINES) + "외 ${lines.size - SHOWN_LINES}건")
    }

    override fun doing(name: String) = tools.find { it.spec.name == name }?.doing ?: "기록을 확인하고 있어요"

    override fun run(call: ToolCall): ToolResult {
        val result = try {
            val tool = tools.find { it.spec.name == call.name } ?: wrong("없는 도구예요. 쓸 수 있는 도구: ${specs.joinToString { it.name }}")
            val input = runCatching { parseJson(call.arguments.ifBlank { "{}" }) as JsonObject }
                .getOrElse { wrong("인자를 JSON 객체로 읽지 못했어요. 금액은 소수가 아니라 문자열로 적으세요.") }
            tool.run(input)
        } catch (problem: IllegalArgumentException) {
            ToolText(problem.message?.takeUnless { it.startsWith("Failed") } ?: "다룰 수 없는 값이에요.", failed = true)
        } catch (_: Exception) {
            ToolText("이 도구를 실행하지 못했어요. 다른 도구로 확인하거나 모른다고 답하세요.", failed = true)
        }
        return ToolResult(call.id, call.name, curtain.result(result.content), result.failed, if (result.failed) emptyMap() else result.kinds)
    }

    // ---- 조회 ----

    private fun overview(): ToolText {
        val schedule = MonthSchedule(ledger.expenses, book.today)
        val board = TodayBoard(ledger, book.today, book.signals.mapNotNullTo(mutableSetOf()) { it.reviewId }, book.demo)
        val next = ledger.nextPayment(book.today)
        val plan = ledger.planSnapshot(now)
        val moves = ledger.bankPlans.filter { it.kind == BankKind.TRANSFER || it.kind == BankKind.WITHDRAWAL }
        val foreign = schedule.billed.filter { it.currency != Currency.KRW }
        val waiting = ledger.pendingTasks(now)
        val head = JsonObject().put("today", day(now)).put("weekday", weekday(now)).put("month", month(thisMonth))
            .put("charges_count", number(schedule.active.size)).sums("month_total", schedule.billed.sums())
            .sums("still_to_pay", board.upcoming.sums()).put("still_to_pay_count", number(board.upcoming.size))
        if (next == null) head.put("next_charge_why", "예정된 결제가 없어요") else head.on("next_charge", next.date.toEpochDay())
        if (plan == null) head.put("left_this_month", UNKNOWN).put("left_why", if (total(BankKind.SALARY) == 0L) NO_SALARY else "이번 달에 나가는 원화 정기지출이 없어요")
        else {
            head.put("salary", money(plan.salary)).put("savings", money(plan.savings ?: 0)).put("cma", money(plan.cma ?: 0))
                .put("left_this_month", money(plan.unallocated)).put("left_note", "월급에서 이번 달 정기지출, 적금, CMA를 뺀 값이에요. 생활비는 빼지 않았어요")
            if (moves.isNotEmpty()) head.put("left_after_transfers", money(plan.unallocated - moves.sumOf { it.amount }))
        }
        head.netAssets()
        head.put("goals", number(ledger.goals.size)).put("tasks", number(waiting.size)).put("cancellations_to_check", number((board.due + board.charged).distinct().size))
        look("이번 달", listOfNotNull(
            "${thisMonth.monthValue}월 정기지출 ${schedule.billed.sums().text()}", "남은 결제 ${board.upcoming.sums().text()} · ${board.upcoming.size}건",
            next?.let { "다음 결제 ${shortDate(it.date.toEpochDay(), now)} · ${it.items.joinToString(", ") { item -> item.title }}" },
            plan?.let { "월급에서 남는 돈 ${won(it.unallocated)}" }, ledger.holdings.net(thisMonth)?.let { "순자산 ${won(it)}" }), AssistantLink.Monthly)
        return answer(head, Rows("not_counted", moves.map { Row(PLANS, it.brief(), ItemValue(it.amount)) } + foreign.map { it.briefRow() }),
            Rows("next_charge", next?.items?.map { it.briefRow(next.date) }.orEmpty()),
            counts = mapOf(CHARGES to schedule.active.size, PLANS to ledger.bankPlans.size, ASSETS to ledger.holdings.size))
    }

    private fun charges(input: JsonObject): ToolText {
        val month = input.month("month") ?: thisMonth
        if (month < thisMonth) wrong("지난 달의 정기지출은 언제 등록했는지 몰라 알 수 없어요. 실제로 결제한 금액은 spending으로 확인하세요.")
        if (month > thisMonth.plusMonths(CALENDAR_MONTHS)) wrong("month는 이번 달부터 ${CALENDAR_MONTHS}개월 뒤까지예요.")
        val kind = input.textOrNull("kind") ?: "all"
        if (kind !in listOf("all", "subscription", "fixed")) wrong("kind는 all, subscription, fixed 가운데 하나예요.")
        val query = input.filled("query")
        val picked = ledger.expenses.filter { (kind == "all" || it.fixed == (kind == "fixed")) && (query == null || it.isCalled(query)) }
        val schedule = MonthSchedule(picked, if (month == thisMonth) book.today else month.atDay(1))
        val out = picked - schedule.active.toSet()
        val head = JsonObject().put("month", month(month)).put("count", number(schedule.active.size)).sums("month_total", schedule.billed.sums())
            .sums("monthly_average", schedule.active.monthlyAverage())
        if (out.isNotEmpty()) head.put("excluded_count", number(out.size))
        if (kind != "all" || query != null) head.put("totals_note", "아래 목록만 더한 값이에요")
        val billed = schedule.billed.sortedBy { it.day }
        val items = (billed + schedule.absent + out).map { shown ->
            val item = picked.first { it.id == shown.id }
            val row = JsonObject().put("id", handles.of(HandleKind.CHARGE, item.id)).put("name", curtain.name(item.name))
            if (item.label.isNotEmpty()) row.put("label", curtain.name(item.label))
            row.put("kind", item.kind).put("amount", money(item.amount, item.currency)).put("cycle", item.cycle)
            val next = if (item.included) null else item.nextCharge(book.today)
            if (!item.included) {
                facts.monthDay(item.day)
                facts.count(item.every.toLong())
                item.first?.let(::day)
                row.put("monthly_average", money(listOf(item).monthlyAverage().getValue(item.currency), item.currency)).put("free_trial", item.inTrial(now))
                if (next == null) row.put("next_date", "예정 없음") else row.on("next", next.toEpochDay())
            }
            val due = if (shown in billed) month.atDay(shown.day) else null
            Row(CHARGES, when {
                due != null -> row.put("date_in_month", day(due.toEpochDay()))
                    .put("status", if (month == thisMonth) shown.status(book.today, book.demo) else "예정")
                shown in out -> row.put("status", "합계에서 뺀 항목이에요")
                else -> row.put("status", "이 달 합계에 없어요. ${read(item.absence(now))}")
            }, ItemValue(item.amount, item.currency, listOfNotNull(due, next), item.day.takeUnless { item.included }))
        }
        look(CHARGES, listOf("${month.monthValue}월 합계 ${schedule.billed.sums().text()}") + picked.map { if (it.included) "${it.title} · ${it.cycle}" else "${it.title} · ${it.price} · ${it.cycle}" },
            when (kind) { "fixed" -> AssistantLink.Fixed; "subscription" -> AssistantLink.Subscriptions; else -> AssistantLink.Monthly })
        return answer(head, Rows("charges", items))
    }

    private fun calendar(input: JsonObject): ToolText {
        val from = input.day("from")
        val to = input.day("to")
        val last = thisMonth.plusMonths(CALENDAR_MONTHS)
        if (from < thisMonth.atDay(1)) wrong("from은 이번 달 1일부터예요. 지난 달의 일정은 언제 등록했는지 몰라 알 수 없어요.")
        if (to < from) wrong("to가 from보다 빨라요.")
        if (to.toEpochDay() - from.toEpochDay() >= MAX_DAYS) wrong("한 번에 ${MAX_DAYS}일까지만 볼 수 있어요. 나눠서 부르세요.")
        if (YearMonth.from(to) > last) wrong("to는 ${last}까지예요.")
        val days = (0..YearMonth.from(from).monthsUntil(YearMonth.from(to))).flatMap { MonthCalendar(ledger, YearMonth.from(from).plusMonths(it), book.today, book.demo).days }
            .filter { it.date in from..to }
        val events = mutableListOf<Pair<Long, Row>>()
        val lines = mutableListOf<Pair<Long, String>>()
        fun add(at: Long, kind: String, type: String, name: String, data: JsonObject, amount: Long? = null, currency: Currency = Currency.KRW) {
            val row = JsonObject().on("", at).put("type", type)
            for (key in data.keys) row.put(key, data.string(key))
            events += at to Row(kind, row, amount?.let { ItemValue(it, currency, listOf(LocalDate.ofEpochDay(at))) })
            lines += at to listOfNotNull(shortDate(at, now), name, amount?.let(currency::format), type).joinToString(" · ")
        }
        for (day in days) {
            val at = day.date.toEpochDay()
            for (item in day.payments) add(at, CHARGES, "결제", item.title, item.brief(), item.amount, item.currency)
            for (plan in day.income) add(at, PLANS, "들어올 돈", plan.label, plan.brief(), plan.amount)
            for (plan in day.transfers) add(at, PLANS, "저축·이체", plan.label, plan.brief(), plan.amount)
            for (item in day.maturing) add(at, ASSETS, "만기", item.name, JsonObject().put("id", handles.of(HandleKind.ASSET, item.name)).put("name", curtain.name(item.name)).put("kind", item.kind.label).put("amount", money(item.amount)), item.amount)
        }
        for (task in ledger.pendingTasks(now)) {
            var at = task.nextDue(now)
            while (at <= to.toEpochDay()) {
                if (at >= from.toEpochDay()) add(at, TASKS, "할 일", task.title, JsonObject().put("id", handles.of(HandleKind.TASK, task.id)).put("name", curtain.name(task.title)))
                if (!task.monthly) break
                at = task.nextAfter(at)
            }
        }
        for (record in ledger.records) if (record.outcome == Outcome.WAITING && record.dueDay in from.toEpochDay()..to.toEpochDay())
            add(record.dueDay, RECORDS, "해지 확인", record.service.name, JsonObject().put("id", handles.of(HandleKind.RECORD, record.id)).put("name", record.service.name))
        val paid = days.flatMap { it.payments }
        val head = JsonObject().put("from", day(from.toEpochDay())).put("to", day(to.toEpochDay())).put("count", number(events.size))
            .sums("payments_total", paid.sums()).put("income_total", money(days.sumOf { day -> day.income.sumOf { it.amount } }))
            .put("saving_total", money(days.sumOf { day -> day.transfers.sumOf { it.amount } })).put("maturity_total", money(days.sumOf { day -> day.maturing.sumOf { it.amount } }))
        look("달력", listOf("${shortDate(from.toEpochDay(), now)}부터 ${shortDate(to.toEpochDay(), now)}까지 결제 ${paid.sums().text()}") + lines.sortedBy { it.first }.map { it.second }, AssistantLink.Monthly)
        return answer(head, Rows("events", events.sortedBy { it.first }.map { it.second }))
    }

    private fun plans(): ToolText {
        val (income, out) = ledger.bankPlans.partition { it.kind == BankKind.SALARY || it.kind == BankKind.DEPOSIT }
        val rows = ledger.bankPlans.sortedBy { it.day }.map { plan ->
            facts.monthDay(plan.day)
            val due = thisMonth.atDay(plan.on(thisMonth))
            Row(PLANS, plan.brief().put("monthly_day", "매월 ${plan.day}일").on("this_month", due.toEpochDay()).put("status", plan.status(book.today))
                .put("goals", JsonList(ledger.goals.filter { plan.id in it.planIds }.map { handles.of(HandleKind.GOAL, it.id) })),
                ItemValue(plan.amount, dates = listOf(due), day = plan.day))
        }
        look(PLANS, ledger.bankPlans.sortedBy { it.day }.map { "${it.label} · ${won(it.amount)} · 매월 ${it.day}일 · ${it.status(book.today)}" }, AssistantLink.BankPlans)
        return answer(JsonObject().put("month", month(thisMonth)).put("count", number(rows.size)).put("monthly_in", money(income.sumOf { it.amount })).put("monthly_out", money(out.sumOf { it.amount })),
            Rows("plans", rows))
    }

    private fun assets(): ToolText {
        val (debts, held) = ledger.holdings.partition { it.kind.debt }
        val rows = ledger.holdings.map { item ->
            val row = JsonObject().put("id", handles.of(HandleKind.ASSET, item.name)).put("name", curtain.name(item.name)).put("kind", item.kind.label)
                .put("amount", money(item.amount)).put("last_month", item.at(thisMonth.minusMonths(1))?.let(::money) ?: UNKNOWN).put("checked_date", day(item.checkedDay))
            if (item.stale(now)) row.put("checked_note", "한 달 넘게 확인하지 않은 금액이에요")
            if (item.maturity != null) row.on("maturity", item.maturity) else if (item.kind.matures) row.put("maturity_date", UNKNOWN)
            Row(ASSETS, row, ItemValue(item.amount, dates = listOfNotNull(item.maturity?.let(LocalDate::ofEpochDay))))
        }
        val shares = ledger.holdings.shares().map { part ->
            facts.rate(part.share.substringBefore(' '))
            Row(null, JsonObject().put("kind", part.kind.label).put("amount", money(part.amount)).put("share", part.share))
        }
        look(ASSETS, listOfNotNull(ledger.holdings.net(thisMonth)?.let { "순자산 ${won(it)}" }) + ledger.holdings.map { "${it.name} · ${won(it.amount)}" }, AssistantLink.Assets)
        return answer(JsonObject().put("count", number(rows.size)).netAssets().put("assets_total", money(held.sumOf { it.amount })).put("debts_total", money(debts.sumOf { it.amount })),
            Rows("shares", shares), Rows("assets", rows))
    }

    private fun goals(): ToolText {
        val lines = mutableListOf<String>()
        val rows = ledger.goals.map { goal ->
            val progress = goal.progress(thisMonth, ledger.bankPlans, ledger.expenses)
            fun value(amount: Long) = if (goal.kind == GoalKind.SUBSCRIPTION_CAP) "${number(amount.toInt())}개" else money(amount)
            val row = JsonObject().put("id", handles.of(HandleKind.GOAL, goal.id)).put("name", curtain.name(goal.title)).put("kind", goal.kind.label)
                .put("target", value(goal.target)).put("current", value(progress.value)).put("remaining", value(progress.remaining))
                .put("status", read(progress.status.substringBefore('\n')))
                .put("basis", read(goal.context(thisMonth, ledger.bankPlans, ledger.expenses).second.substringBefore('\n')))
            if (!goal.kind.cap) row.put("progress", rate("${progress.percent(goal)}%")).put("deadline", month(goal.deadline)).put("months_left", number(progress.months.toInt()))
                .put("needed_a_month", progress.monthly?.let(::money) ?: "없음").put("linked_plans_a_month", money(goal.planned()))
                .put("plans", JsonList(goal.planIds.map { handles.of(HandleKind.PLAN, it) }))
            lines += "${goal.title} · ${goal.kind.format(progress.value)} / ${goal.kind.format(goal.target)}"
            Row(GOALS, row)
        }
        look(GOALS, lines, ledger.goals.singleOrNull()?.let { AssistantLink.Goal(it.id) } ?: AssistantLink.Goals)
        return answer(JsonObject().put("count", number(rows.size)), Rows("goals", rows))
    }

    private fun tasks(): ToolText {
        val waiting = ledger.pendingTasks(now)
        val records = ledger.records.forReview(now)
        val plansByKey = if (waiting.any { it.ideaKey != null }) ledger.bankPlans.associateBy { it.reviewKey } else emptyMap()
        val tasks = waiting.map { task ->
            val row = JsonObject().put("id", handles.of(HandleKind.TASK, task.id)).put("name", curtain.name(task.title)).on("due", task.nextDue(now))
                .put("repeat", if (task.monthly) "매월 ${task.anchorDay}일".also { facts.monthDay(task.anchorDay) } else "한 번")
            task.goalId?.let { row.put("goal", handles.of(HandleKind.GOAL, it)) }
            plansByKey[task.ideaKey]?.let { row.put("plan", handles.of(HandleKind.PLAN, it.id)) }
            Row(TASKS, row)
        }
        val cancellations = records.map { record ->
            val row = JsonObject().put("id", handles.of(HandleKind.RECORD, record.id)).put("service", record.service.name).put("paid_through", record.channel.label)
                .put("requested_date", day(record.requestedDay)).on("check", record.dueDay).put("stage", record.stage(now).label)
            if (book.share.shops && book.signals.any { it.reviewId == record.id }) row.put("charge_notice", "해지를 신청한 뒤에 온 결제 알림이 있어요")
            Row(RECORDS, row)
        }
        look("할 일과 해지 기록", waiting.map { "${it.title} · ${shortDate(it.nextDue(now), now)}" } + records.map { "${it.service.name} 해지 · ${it.stage(now).label} · ${shortDate(it.dueDay, now)}" },
            when (records.size) {
                0 -> AssistantLink.Tasks.takeIf { waiting.isNotEmpty() }
                1 -> AssistantLink.Review(records.single().id)
                else -> AssistantLink.Records
            })
        return answer(JsonObject().put("tasks_count", number(tasks.size)).put("cancellations_count", number(cancellations.size)), Rows("tasks", tasks), Rows("cancellations", cancellations))
    }

    // ---- 알림에서 읽은 결제 ----

    private fun spending(input: JsonObject): ToolText {
        val month = input.month("month") ?: thisMonth
        val last = month == thisMonth.minusMonths(1)
        if (month != thisMonth && !last) wrong("month는 이번 달($thisMonth)과 지난달(${thisMonth.minusMonths(1)})만 돼요.")
        val asked = input.filled("place")
        val hidden = asked?.let(curtain::place)
        val place = hidden ?: asked
        val silent = !book.share.notices && !book.demo
        val report = SpendingReport(if (silent) book.kept else book.payments, ledger.expenses.map { it.charge(book.today) }, book.today)
        val whole = if (last) report.previous else report.current
        told += telling
        telling.clear()
        val head = JsonObject().put("month", month(month)).put("from", day(whole.from.toEpochDay())).put("until", day(whole.to.toEpochDay()))
        if (asked != null) head.put("place", asked)
        if (silent) {
            look(SUMS, onScreen(report, whole, place), AssistantLink.Compare)
            // 저장한 결제가 있는지도 알 수 없게, 찾았든 못 찾았든 같은 답을 돌려준다.
            return answer(head.put("total", UNKNOWN).put("total_why", "알림에서 읽은 결제는 보내지 않아요. 앱이 계산해 답 아래 확인한 기록에 보였으니, 금액과 건수를 말하지 말고 거기서 보라고 하세요"))
        }
        if (book.payments.isEmpty() && book.kept.isNotEmpty()) {
            return answer(head.put("total", UNKNOWN).put("total_why", "감지 중지를 확인하지 못해 지금은 합계를 알 수 없어요. 감지 설정에서 다시 확인하라고 안내하세요"))
        }
        // 첫 결제를 저장하기 전은 쓰지 않은 때가 아니라 모르는 때다.
        if (report.since == null || report.since > whole.to) return answer(head.put("total", UNKNOWN).put("total_why", "이 기간에 저장한 결제 알림이 없어요. 결제 자동 감지를 켠 때부터 쌓여요"))
        val match = (if (place == null) { _ -> true } else paidAt(place, book.payments, known = hidden != null || book.share.shops, all = book.share.shops)) ?: return answer(head.put("total", UNKNOWN)
            .put("total_why", "이 이름과 똑같은 결제처를 찾지 못했어요. 결제한 곳의 이름은 보내지 않아 비슷한 곳이 있는지 알려 주지 못해요. 쓰지 않았다고 답하지 말고 앱에서 확인하라고 안내하세요"))
        val period = whole.where(match)
        val same = report.same.where(match)
        val before = report.previous.where(match)
        head.paid("total", period)
        if (last) head.put("change", UNKNOWN).put("change_why", "이번 달을 넣으면 지난달 같은 날짜까지와 견줘요")
        else {
            // 월말에는 한 달 합계에서 같은 날짜까지의 합계를 빼면 한 건만 남기도 한다.
            for ((name, part) in listOf("last_month_same_days" to same, "last_month_total" to before))
                if (report.since <= part.to) head.paid(name, part, part.alone() + part.alone(besides = same)) else head.put(name, UNKNOWN)
            if (report.comparable && period.count + same.count > 0) head.put("change", change(period, same))
            else head.put("change", UNKNOWN).put("change_why", if (report.comparable) "견줄 결제가 없어요" else "지난달 같은 날짜까지의 결제 기록이 없어요")
        }
        // 저장을 시작한 날은 곧 첫 결제의 날짜라서 선택 항목을 끈 사람에게는 날짜를 적지 않는다.
        if (report.partial) head.put("records_since", if (book.share.shops) day(report.since.toEpochDay()) else "지난달 도중").put("records_note", "그 전 결제는 빠졌을 수 있어요")
        if (place != null && period.count == 0) head.put("place_note", "이 기간에 그 이름으로 저장한 결제가 없어요")
        head.put("total_note", "알림으로 읽은 결제에서 취소를 뺀 값이에요. 실제 청구액은 명세서로 확인해요")
        if (!book.share.shops) head.put("hidden_note", "결제한 곳의 이름과 한 건의 금액을 알 수 있는 합계는 보내지 않아요. 병원·약국, 기부·모임과 한 건뿐인 업종은 그 밖에 합쳤어요. 실제 금액은 답 아래 확인한 기록과 비교 화면에 있어요")
        val old = same.takeUnless { last || !report.comparable }
        val category = category(period, old)
        val lists = listOfNotNull(
            if (place == null) Rows("kinds", kinds(period, old, category)) else null, if (place == null) Rows("categories", categories(period, old, category)) else null,
            if (place == null && book.share.shops) Rows("places", period.places().map {
                Row(null, JsonObject().put("place", curtain.name(it.name)).put("kind", it.kind.label).put("amount", money(it.amount, it.currency)).put("count", number(it.count)))
            }) else null,
            if (book.share.shops) Rows("payments", period.payments().sortedByDescending { it.atMillis }.map {
                Row(PAYMENTS, JsonObject().put("date", day(it.day)).put("place", curtain.name(it.displayMerchant)).put("amount", money(it.amount, it.currency)))
            }) else null)
        look(SUMS, listOf("${listOfNotNull(place, period.label).joinToString(" · ")} · ${period.sums.text()} · ${period.count}건") +
            if (place != null) emptyList() else SpendKind.entries.map { it to period.of(it) }.filter { it.second.count > 0 }.map { (kind, part) -> "${kind.label} ${part.sums.text()} · ${part.count}건" }, AssistantLink.Compare)
        return answer(head, *lists.toTypedArray(), counts = mapOf(SUMS to if (last || before.count == 0) 1 else 2))
    }

    /** 보내지 않는 결제로 [whole] 동안 쓴 돈을 계산해 화면에만 보일 줄. 비서에게 돌려줄 글에는 넣지 않는다. */
    private fun onScreen(report: SpendingReport, whole: SpendPeriod, place: String?): List<String> {
        fun line(name: String?, what: String) = listOfNotNull(name, whole.label, what).joinToString(" · ")
        // 첫 결제를 저장하기 전은 쓰지 않은 때가 아니라 모르는 때다.
        if (report.since == null || report.since > whole.to) return listOf(line(place, "저장한 결제 알림이 없어요. 결제 자동 감지를 켠 때부터 쌓여요"))
        val part = place?.let { paidAt(it, book.kept, known = true, all = true) }?.let(whole::where) ?: whole
        return listOf(line(place, if (part.count == 0) "저장한 결제 없음" else "${part.sums.text()} · ${part.count}건")) +
            if (place != null) emptyList() else whole.places().take(TOP_PLACES).map { line(it.name, "${it.currency.format(it.amount)} · ${it.count}건") }
    }

    /**
     * 이름이 [name]인 결제처의 결제를 [payments]에서 찾는다. 선택 항목을 끈 사람은 등록한 항목과 스스로 말해 [known]이 된 곳만 찾고 나머지는 null이다.
     * 비서가 이름을 어림해 넣어 어디에 갔는지 알아낼 수 있어서다. [all]이면 이름의 일부로도 찾는다.
     */
    private fun paidAt(name: String, payments: List<Payment>, known: Boolean, all: Boolean): ((Payment) -> Boolean)? {
        val key = IntentModel.compactQuery(name)
        val own = ledger.expenses.firstOrNull { key == IntentModel.compactQuery(it.name) || key == IntentModel.compactQuery(it.title) }
        val service = if (own != null) own.service.takeIf { it != CUSTOM_SERVICE } else serviceNames.find { it.first == IntentModel.compactQuery(IntentModel.everyday(name)) }?.second
        if (service != null && (known || ledger.expenses.any { it.service == service })) return { it.merchantId == service }
        if (own != null) return { sameShop(own.merchant.ifEmpty { own.name }, it.shop) }
        val exact = { payment: Payment -> payment.shop != null && (sameShop(name, payment.shop) || key == IntentModel.compactQuery(shopBrand(payment.shop))) }
        return when {
            known && payments.any(exact) -> exact
            all -> { payment -> key.length >= 2 && key in IntentModel.compactQuery(payment.displayMerchant) }
            else -> null
        }
    }

    /** 종류별 합계. "구독 3건"에서 업종별 합계의 "영상 2건"을 빼도 한 건만 남지 않게 둘을 견주어 가린다. */
    private fun kinds(period: SpendPeriod, before: SpendPeriod?, category: (Payment) -> PayeeCategory): List<Row> =
        compared("kind", period, before, SpendKind.entries.map { Triple(it.label, period.of(it), before?.of(it)) }.filter { (_, part, old) -> part.count + (old?.count ?: 0) > 0 }) { part ->
            part.near() + part.payments().map(category).distinct().flatMap { name -> part.where { category(it) == name }.alone() }
        }

    /** 보낼 업종. 선택 항목을 끈 사람에게는 건강이나 신념을 짐작하게 하는 업종과 한 건뿐인 업종을 "그 밖"에 합친다. */
    private fun category(period: SpendPeriod, before: SpendPeriod?): (Payment) -> PayeeCategory {
        fun real(payment: Payment) = categoryOf.getOrPut(payment.displayMerchant) { payeeCategory(payment.displayMerchant) }
        val merged = if (book.share.shops) emptySet() else listOfNotNull(period, before)
            .flatMap { part -> part.payments().groupBy(::real).filterValues { it.size == 1 }.keys }.toSet() + PayeeCategory.HEALTH + PayeeCategory.GIVING
        return { payment -> real(payment).let { if (it in merged) PayeeCategory.OTHER else it } }
    }

    private fun categories(period: SpendPeriod, before: SpendPeriod?, category: (Payment) -> PayeeCategory): List<Row> =
        compared("category", period, before, (period.payments() + before?.payments().orEmpty()).map(category).distinct()
            .map { name -> Triple(name, period.where { category(it) == name }, before?.where { category(it) == name }) }
            .sortedWith(compareBy({ it.first == PayeeCategory.OTHER }, { -it.second.won }))
            .map { (name, part, old) -> Triple(categories.getValue(name), part, old) })

    /** 전체를 나눈 줄. 한 줄만 가리면 전체에서 나머지를 빼 그 금액을 알 수 있으므로, [alone]에 걸리는 줄이 있으면 같은 통화는 모든 줄에서 가린다. */
    private fun compared(name: String, whole: SpendPeriod, wholeBefore: SpendPeriod?, parts: List<Triple<String, SpendPeriod, SpendPeriod?>>, alone: (SpendPeriod) -> Collection<Currency> = { it.alone() }): List<Row> {
        val held = whole.near() + parts.flatMap { alone(it.second) }
        val heldBefore = wholeBefore?.near().orEmpty() + parts.flatMap { (_, _, before) -> before?.let(alone).orEmpty() }
        return parts.map { (label, part, before) ->
            val row = JsonObject().put(name, label).paid("amount", part, held)
            Row(null, if (before == null) row else row.paid("last_month_same_days", before, heldBefore).put("change", change(part, before, held + heldBefore)))
        }
    }

    private fun change(part: SpendPeriod, before: SpendPeriod, alone: Set<Currency> = part.alone() + before.alone()): String {
        val now = part.sums - alone
        val old = before.sums - alone
        return if (alone.isNotEmpty() && now.isEmpty() && old.isEmpty()) ALONE else read(changeText(now, old))
    }

    /** 결제가 한 건뿐이라 합계가 곧 그 결제의 금액인 통화. [besides]를 빼고 센다. 선택 항목을 끈 사람에게만 가린다. */
    private fun SpendPeriod.alone(besides: SpendPeriod? = null): Set<Currency> = if (book.share.shops) emptySet()
        else (payments() - besides?.payments().orEmpty().toSet()).groupBy { it.currency }.filterValues { it.size == 1 }.keys + if (besides == null) near() else emptySet()

    /** 이 답에서 먼저 부른 조회가 보낸 합계와 한 건만 달라, 빼면 그 한 건의 금액이 나오는 통화. */
    private fun SpendPeriod.near(): Set<Currency> = if (book.share.shops) emptySet() else payments().groupBy { it.currency }.filter { (currency, all) ->
        told.any { (other, sent) -> other == currency && (sent - all.toSet()).size + (all - sent).size == 1 }
    }.keys

    private fun JsonObject.paid(name: String, part: SpendPeriod, alone: Set<Currency> = part.alone()): JsonObject {
        val hidden = part.sums.keys intersect alone
        sums(name, part.sums - hidden)
        part.payments().groupBy { it.currency }.forEach { (currency, all) -> if (currency !in hidden) telling += currency to all.toSet() }
        if (Currency.KRW in hidden) put(name, ALONE)
        if ((hidden - Currency.KRW).isNotEmpty()) put("${name}_foreign", ALONE)
        return put("${name}_count", number(part.count))
    }

    private fun suggestions(): ToolText {
        val signals = if (book.share.shops) book.signals else emptyList()
        val rows = if (book.share.shops) book.rows else emptyList()
        // 지출이 늘었다는 제안에는 늘어난 금액이 있다. 이번 달이나 지난달이 한 건이면 그 금액을 알 수 있다.
        val report = SpendingReport(book.payments, ledger.expenses.map { it.charge(book.today) }, book.today)
        val payments = if (Currency.KRW in report.current.alone() + report.same.alone()) emptyList() else book.payments
        ideas = ledger.ideas(now, signals, rows, book.demo, payments = payments).asShown()
        val counted = if (book.share.shops) emptyList() else {
            val pay = ledger.ideas(now, emptyList(), book.rows, book.demo).count { it.page == IdeaPage.BANK_FORM && (it.id.startsWith("event:") || it.id.startsWith("match:")) }
            book.signals.groupBy { it.kind }.toList().sortedBy { it.first }.map { (kind, items) -> signalNames.getValue(kind) to items.size } + listOfNotNull(("급여로 추정되는 입금" to pay).takeIf { pay > 0 })
        }
        look(IDEAS, ideas.map { "${it.title} · ${it.reason}" } + counted.map { (what, count) -> "$what ${count}건" }, ideas.firstOrNull()?.let { AssistantLink.Suggestion(it.key, it.title) })
        val lists = listOfNotNull(
            if (book.share.shops || !book.share.notices) null else Rows("notice_signals", counted.map { (what, count) -> Row(IDEAS, JsonObject().put("what", what).put("count", number(count))) }),
            Rows("suggestions", ideas.map { idea ->
                val row = JsonObject().put("id", handles.of(HandleKind.IDEA, idea.key)).put("title", read(idea.title)).put("reason", read(idea.reason)).put("next_step", idea.action)
                idea.days?.let { if (it < 0) row.put("days_ago", number(-it.toInt())) else row.put("days_left", number(it.toInt())) }
                Row(IDEAS, row)
            }))
        return answer(JsonObject().put("count", number(ideas.size)), *lists.toTypedArray())
    }

    // ---- 안내와 계산 ----

    private fun cancelGuide(input: JsonObject): ToolText {
        val asked = input.string("service").ifBlank { wrong("service에 서비스 이름을 적으세요.") }
        val hidden = curtain.place(asked)
        val name = hidden ?: asked
        val shown = if (hidden == null) name else curtain.text(hidden)
        val own = ledger.expenses.filter { it.isCalled(asked) }
        val service = subscriptionServices.find { it.id == (serviceOf(name) ?: own.firstOrNull { item -> !item.custom }?.service) }
        val stores = listOf(BillingChannel.GOOGLE_PLAY, BillingChannel.APPLE).map { storeRoute(it, shown) }
        val routes = service?.routes ?: stores
        // 가린 이름으로 물었는데 서비스마다 다른 순서를 보내면 어디인지 드러난다.
        val told = if (hidden == null) routes else stores
        guide = if (service != null) AssistantLink.Guide(service.id) else AssistantLink.Services
        look("해지 방법", listOf((service?.name ?: name) + " · " + routes.filter { it.channel != BillingChannel.UNKNOWN }.joinToString(", ") { it.channel.label }), null)
        val head = JsonObject().put("service", if (hidden == null) service?.name ?: name else shown)
        if (service == null) head.put("guide_note", "이 서비스의 공식 안내는 앱에 없어요. 스토어 결제가 아니면 가입한 곳의 계정 화면에서 해지해요")
        else if (hidden != null) head.put("guide_note", "스토어 결제가 아니면 가입한 곳의 계정 화면에서 해지해요. 자세한 순서는 답 아래 단추로 볼 수 있어요")
        return answer(head.put("steps", JsonList(told.map { it.shown() })).put("cautions", JsonList(listOf(
            "해지는 결제처에서 직접 신청해야 해요. 앱을 지워도 구독은 남아요", "환불과 위약금은 약관에 따라 달라요. 해지하기 전에 결제처에서 확인해요",
            "해지를 신청한 뒤 다음 결제일에 청구가 없는지 확인해요"))),
            Rows("registered", (if (service == null) own else ledger.expenses.filter { it.service == service.id }).map { item ->
                val due = item.nextCharge(book.today)
                item.briefRow(due).also { if (due != null) it.data.on("next", due.toEpochDay()) }
            }))
    }

    private fun offerCancel(input: JsonObject): ToolText {
        val asked = input.string("subscription").trim().ifEmpty { wrong("subscription에 정기지출의 번호나 서비스 이름을 적으세요.") }
        val charge = if (Regex("[cC][0-9]+").matches(asked)) find(HandleKind.CHARGE, asked).let { id -> ledger.expenses.first { it.id == id } } else null
        // 가린 결제처는 해지 목록의 정식 이름으로 바뀌어도 가린 채로 둔다.
        val shop = if (charge == null) curtain.place(asked) else null
        val name = charge?.title ?: shop ?: asked
        val reply = cancelAsk(ledger, book.today, name, charge?.id)
        // 카드는 하나뿐이다. 앞의 것이 사라졌다고 알리지 않으면 비서가 없는 카드를 고르라고 답한다.
        val gone = cancel?.takeIf { it != reply.cancel }?.let { "앞의 $cardName 해지 카드는 거뒀어요. 지금 답 아래" +
            (reply.cancel?.let { now -> "의 해지 카드는 ${if (shop != null) asked else curtain.echo(now.name)}뿐이에요" } ?: "에는 해지 카드가 없어요") }
        cancel = reply.cancel
        cardName = reply.cancel?.let { if (shop != null) asked else curtain.echo(it.name) }.orEmpty()
        // 이미 신청했거나 끝난 상품, 보험 같은 약정이면 카드 대신 그 까닭을 돌려준다.
        val offer = reply.cancel ?: return answer(JsonObject().put("card", "띄우지 않았어요").put("why", if (shop != null) "까닭에 결제한 곳의 이름이 드러나 보내지 않아요. 앱의 해지 안내에서 확인하라고 답하세요" else read("${reply.title}\n${reply.detail}")).put("removed", gone))
        look("해지 카드", listOf(offer.name), null)
        return answer(JsonObject().put("card", "답 아래에 띄웠어요. 아직 해지하지 않았어요").put("removed", gone).put("subscription", cardName)
            .put("paid_through", offer.channel?.label ?: "카드에서 사용자가 골라요"))
    }

    private fun CancelRoute.shown() = JsonObject().put("paid_through", channel.label).put("steps", JsonList(steps))

    private fun whatIf(input: JsonObject): ToolText {
        val removed = input.textsOrNull("remove").orEmpty().map { handle -> find(HandleKind.CHARGE, handle).let { id -> ledger.expenses.first { it.id == id } } }.distinct()
        val saving = input.won("more_saving")
        val spending = input.won("more_spending")
        val goal = input.filled("goal")?.let { handle -> find(HandleKind.GOAL, handle).let { id -> ledger.goals.first { it.id == id } } }
        val target = input.won("target")
        val deadline = input.month("deadline")
        if (goal?.kind?.cap == true) wrong("${goal.title}은 모으는 목표가 아니라 상한이에요. 지금 값은 list_goals로 확인하세요.")
        if (goal == null && (target == null) != (deadline == null)) wrong("target과 deadline은 함께 적으세요.")
        if (target == 0L) wrong("target은 1원부터예요.")
        if (deadline != null && deadline < thisMonth) wrong("deadline은 이번 달부터예요.")
        val aim = goal?.let { runCatching { it.copy(target = target ?: it.target, deadline = deadline ?: it.deadline) }.getOrNull() ?: wrong("목표 금액이나 기한이 목표에 적을 수 있는 범위를 넘어요.") }
        // 비서가 정한 금액이면 가정이라고 적어 둔다. 아래의 계산 결과와 우연히 같을 수 있어 먼저 본다.
        for (value in listOfNotNull(saving, spending, target)) if (value > 0 && !facts.knows(value, Currency.KRW)) facts.assume(value, Currency.KRW)
        val rest = ledger.expenses - removed.toSet()
        val before = MonthSchedule(ledger.expenses, book.today)
        val after = MonthSchedule(rest, book.today)
        val head = JsonObject().sums("month_total_before", before.billed.sums()).sums("month_total_after", after.billed.sums())
            .sums("monthly_average_before", before.active.monthlyAverage()).sums("monthly_average_after", after.active.monthlyAverage())
        val gone = removed.filter { it in before.active }
        head.sums("saved_a_year", gone.sumByCurrency({ it.currency }, { it.amount * 12 / it.every }))
            .sums("already_paid_this_month", MonthSchedule(gone, book.today).billed.filter { it.past(book.today, book.demo) }.sums())
        saving?.let { head.put("more_saving", money(it)) }
        spending?.let { head.put("more_spending", money(it)) }
        val salary = total(BankKind.SALARY)
        fun left(charges: MonthSchedule) = salary - (charges.active.monthlyAverage()[Currency.KRW] ?: 0L) - total(BankKind.SAVINGS) - total(BankKind.CMA) - total(BankKind.TRANSFER)
        val left = if (salary == 0L) null else left(after) - (saving ?: 0L) - (spending ?: 0L)
        if (left == null) head.put("left_after", UNKNOWN).put("left_why", NO_SALARY)
        else head.put("left_before", money(left(before))).put("left_after", money(left))
        val withdrawals = ledger.bankPlans.filter { it.kind == BankKind.WITHDRAWAL }
        var needed: Long? = null
        var planned = 0L
        if (aim != null) {
            val progress = aim.progress(thisMonth, ledger.bankPlans, rest)
            head.put("goal", handles.of(HandleKind.GOAL, aim.id)).put("goal_name", curtain.name(aim.title))
            target?.let { head.put("target", money(it)) }
            head.put("deadline", month(aim.deadline)).put("remaining", money(progress.remaining)).put("months_left", number(progress.months.toInt()))
            needed = progress.monthly
            planned = aim.planned()
            if (needed == null) head.put("needed_a_month", "없음").put("needed_why", read(progress.status))
        } else if (target != null && deadline != null) {
            val months = thisMonth.monthsUntil(deadline) + 1
            head.put("target", money(target)).put("deadline", month(deadline)).put("months_left", number(months.toInt()))
            needed = (target + months - 1) / months
        }
        if (needed != null) {
            head.put("needed_a_month", money(needed)).put("linked_plans_a_month", money(planned))
            if (left == null) head.put("short_a_month", UNKNOWN).put("short_why", NO_SALARY) else head.put("short_a_month", money((needed - planned - left).coerceAtLeast(0L)))
        }
        look("바꿔 본 계산", listOfNotNull(
            gone.takeIf { it.isNotEmpty() }?.let { items -> "${items.joinToString(", ") { it.title }}${if (items.size > 1) " 모두" else ""} 빼면 월평균 ${after.active.monthlyAverage().text()}" },
            left?.let { "월급에서 남는 돈 ${won(it)}" }, needed?.let { "달마다 필요한 금액 ${won(it)}" }), goal?.let { AssistantLink.Goal(it.id) } ?: AssistantLink.Monthly)
        return answer(head, Rows("removed", gone.map { it.briefRow() }),
            Rows("not_counted", withdrawals.map { Row(PLANS, it.brief(), ItemValue(it.amount)) } + after.active.filter { it.currency != Currency.KRW }.map { it.briefRow() }),
            counts = mapOf(CHARGES to before.active.size, PLANS to ledger.bankPlans.size, GOALS to if (goal == null) 0 else 1))
    }

    private fun calculation(input: JsonObject): ToolText {
        val expression = input.string("expression")
        return calculate(expression, input.filled("assume"), facts).also {
            if (!it.failed) look("계산", listOf("${expression.trim()} = ${(parseJson(it.content) as JsonObject).run { stringOrNull("percent") ?: stringOrNull("down") ?: string("exact") }}"), null)
        }
    }

    private fun report(input: JsonObject): ToolText {
        val items = input.list("items").objects()
        if (items.size > MAX_TODAY) wrong("items는 ${MAX_TODAY}개까지예요. 중요한 것만 남기세요.")
        maskedToday = items.map { item ->
            val title = item.string("title").trim().ifEmpty { wrong("title이 비었어요.") }
            val open = item.string("open")
            if (open !in screens) wrong("open은 ${screens.keys.joinToString()} 가운데 하나예요.")
            val idea = item.filled("idea")?.let { handle ->
                find(HandleKind.IDEA, handle).let { key -> ideas.find { it.key == key } } ?: wrong("${handle}은 없는 제안이에요. suggestions를 먼저 부르세요.")
            }
            if (open == FROM_IDEA && idea == null) wrong("open이 suggestion이면 idea에 제안의 번호를 적으세요.")
            TodayItem(title, item.string("reason").trim(),
                if (open == FROM_IDEA && idea != null) AssistantLink.Suggestion(idea.key, idea.title) else screens[open], idea?.key)
        }
        return ToolText("적었어요.")
    }

    // ---- 결과 만들기 ----

    /** 길이를 넘으면 마지막 목록의 뒤에서부터 뺀다. 합계는 [head]에 이미 적혀 있다. [counts]는 목록에 없이 합계로만 보낸 기록의 수다. */
    private fun answer(head: JsonObject, vararg lists: Rows, counts: Map<String, Int> = emptyMap()): ToolText {
        val kept = lists.map { it.items.size }.toMutableList()
        while (true) {
            lists.forEachIndexed { at, list -> head.put(list.name, JsonList(list.items.take(kept[at]).map { it.data })) }
            val dropped = lists.indices.filter { kept[it] < lists[it].items.size }.joinToString { "${lists[it].name} ${lists[it].items.size - kept[it]}건" }
            if (dropped.isNotEmpty()) head.put("left_out", "길어서 뺀 항목: $dropped. 합계에는 들어 있어요")
            val content = curtain.result(head.toString())
            val at = kept.indexOfLast { it > 0 }
            if (content.length <= MAX_LENGTH || at < 0) {
                read(dropped)
                val shown = lists.flatMapIndexed { index, list -> list.items.take(kept[index]) }
                for (row in shown) row.value?.let { facts.item(row.data.string("id"), row.data.string("name"), it) }
                val sent = shown.filter { it.kind != null }.groupBy { it.kind!! }
                    .mapValues { (_, rows) -> rows.distinctBy { it.data.textOrNull("id") ?: it }.size }
                return ToolText(content, kinds = (sent + counts).filterValues { it > 0 })
            }
            kept[at] = (kept[at] - ((content.length - MAX_LENGTH) / lists[at].items.maxOf { it.data.toString().length }).coerceAtLeast(1)).coerceAtLeast(0)
        }
    }

    /** 화면에 보일 확인한 기록. 기기 안에서만 쓰므로 이름을 가리지 않는다. */
    private fun look(title: String, lines: List<String>, link: AssistantLink?) {
        if (lines.isNotEmpty()) seen.getOrPut(title) { linkedSetOf() } += lines
        if (link != null) opened = link
    }

    private fun money(value: Long, currency: Currency = Currency.KRW): String {
        facts.amount(abs(value), currency)
        return currency.format(value)
    }

    private fun day(epoch: Long): String = LocalDate.ofEpochDay(epoch).also(facts::date).toString()
    private fun month(month: YearMonth): String = month.also(facts::month).toString()
    private fun number(value: Int): Int = value.also { facts.count(it.toLong()) }
    private fun rate(text: String): String = text.also(facts::rate)
    // 1970년 1월 1일은 목요일이다.
    private fun weekday(epoch: Long) = "${"일월화수목금토"[(epoch + 4).mod(7L).toInt()]}요일"

    /** 원화와 외화는 더하지 않고 따로 적는다. */
    private fun JsonObject.sums(name: String, sums: Map<Currency, Long>): JsonObject {
        put(name, money(sums[Currency.KRW] ?: 0L))
        val foreign = sums.filter { it.key != Currency.KRW && it.value != 0L }
        for ((currency, sum) in foreign) money(sum, currency)
        return if (foreign.isEmpty()) this else put("${name}_foreign", foreign.text())
    }

    /** 날짜와 요일, 오늘부터 며칠인지. 모델이 세지 않게 앱이 적는다. */
    private fun JsonObject.on(name: String, epoch: Long): JsonObject {
        val start = if (name.isEmpty()) "" else "${name}_"
        val left = (epoch - now).toInt()
        put("${start}date", day(epoch)).put("${start}weekday", weekday(epoch))
        return if (left < 0) put("${start}days_ago", number(-left)) else put("${start}days_left", number(left))
    }

    private fun JsonObject.netAssets(): JsonObject {
        val net = ledger.holdings.net(thisMonth) ?: return put("net_assets", UNKNOWN).put("net_assets_why", "적어 둔 자산이 없어요")
        val change = ledger.holdings.change(thisMonth)
        put("net_assets", money(net))
        return if (change == null) put("net_assets_change", UNKNOWN).put("net_assets_change_why", "지난달 말에 적어 둔 금액이 없어요")
        else put("net_assets_change", "지난달 말보다 ${read(changeText(mapOf(Currency.KRW to change.amount), emptyMap()))}".replace("보다 같", "과 같"))
    }

    private fun Expense.briefRow(due: LocalDate? = null) = Row(CHARGES, brief(), ItemValue(amount, currency, listOfNotNull(due)))
    private fun Expense.brief() = JsonObject().put("id", handles.of(HandleKind.CHARGE, id)).put("name", curtain.name(title)).put("amount", money(amount, currency))
    private fun BankPlan.brief() = JsonObject().put("id", handles.of(HandleKind.PLAN, id)).put("name", curtain.name(label)).put("kind", kind.title).put("amount", money(amount))
    private val Expense.kind get() = if (fixed) "고정비" else "구독"
    private fun total(kind: BankKind) = ledger.bankPlans.filter { it.kind == kind }.sumOf { it.amount }
    private fun Goal.planned() = ledger.bankPlans.filter { it.id in planIds && kind.accepts(it) }.sumOf { it.amount }

    /** 등록한 항목을 [name]으로 불렀는지. 이름의 일부, 서비스의 다른 이름, 연결한 결제처로도 찾는다. */
    private fun Expense.isCalled(name: String): Boolean {
        val place = curtain.place(name)
        if (place != null && (aliases + merchant).any { sameShop(place, it) }) return true
        val key = IntentModel.compactQuery(place ?: name)
        return key.isNotEmpty() && key in IntentModel.compactQuery(title) || !custom && service == serviceOf(place ?: name)
    }

    /** 카탈로그의 서비스 번호. "유튜브 프리미엄 구독"처럼 다른 말이 붙어도 찾는다. */
    private fun serviceOf(name: String): String? {
        val key = IntentModel.compactQuery(IntentModel.everyday(name))
        return (serviceNames.find { it.first == key } ?: serviceNames.filter { it.first in key }.maxByOrNull { it.first.length })?.second
    }

    private fun find(kind: HandleKind, handle: String): String =
        handles.find(kind, handle) ?: wrong("${handle.take(12)}은 없는 번호예요. 목록을 조회해 번호를 확인하세요.")

    private fun JsonObject.filled(name: String): String? = textOrNull(name)?.ifBlank { null }
    private fun JsonObject.month(name: String): YearMonth? = filled(name)?.let {
        runCatching { YearMonth.parse(it.trim()) }.getOrNull() ?: wrong("${name}은 $MONTH 하나로 적으세요.")
    }
    private fun JsonObject.day(name: String): LocalDate = runCatching {
        val (year, month, day) = string(name).trim().split('-').map { it.toInt() }
        LocalDate.of(year, month, day)
    }.getOrNull() ?: wrong("${name}은 $DATE 하나로 적으세요.")
    private fun JsonObject.won(name: String): Long? = filled(name)?.let {
        Currency.KRW.parse(it.trim().removeSuffix("원").trim()) ?: wrong("${name}은 \"300,000\"처럼 원 단위 숫자로 적으세요.")
    }

    /** 앱이 쓴 문장에 든 금액, 날짜, 비율, 건수를 적어 둔다. 앱의 표기만 나오므로 글자를 차례로 읽는다. */
    private fun read(text: String): String {
        var at = 0
        var year = book.today.year
        var month = 0
        while (at < text.length) {
            val number = text.substring(at).takeWhile { it in '0'..'9' || it == ',' || it == '.' }.trimEnd(',', '.')
            if (number.isEmpty() || number[0] !in '0'..'9') {
                at++
                continue
            }
            val currency = Currency.entries.find { it != Currency.KRW && text.substring(0, at).endsWith("${it.name} ") }
            at += number.length
            val value = number.toIntOrNull()
            fun unit(vararg names: String) = names.any { text.startsWith(it, at) }
            when {
                currency != null -> currency.parse(number)?.let { facts.amount(it, currency) }
                unit("원") -> Currency.KRW.parse(number)?.let { facts.amount(it) }
                unit("%") -> facts.rate("$number%")
                value == null -> Unit
                unit("년 ") -> year = value
                unit("월 ") -> month = value
                unit("일") && month in 1..12 -> {
                    runCatching { LocalDate.of(year, month, value) }.getOrNull()?.let(facts::date)
                    year = book.today.year
                    month = 0
                }
                unit("일") -> {
                    if (value in 1..31) facts.monthDay(value)
                    facts.count(value.toLong())
                }
                unit("건", "개") -> facts.count(value.toLong())
            }
        }
        return text
    }
}

