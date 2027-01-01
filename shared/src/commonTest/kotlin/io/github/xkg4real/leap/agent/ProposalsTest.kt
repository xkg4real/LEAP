package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.LedgerAssistant
import io.github.xkg4real.leap.assistant.confirmLabel
import io.github.xkg4real.leap.assistant.savedLabel
import io.github.xkg4real.leap.assistant.undoneReply
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerProblem
import io.github.xkg4real.leap.followup.recording
import io.github.xkg4real.leap.json.JsonList
import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.followup.LedgerFormat
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** 비서의 제안은 확인 카드만 만든다. 카드에 적은 것과 저장되는 것이 같고, 받을 수 없으면 고칠 점을 모두 한 번에 돌려준다. */
class ProposalsTest {
    private val today = LocalDate.of(2026, 12, 29)
    private val now = today.toEpochDay()
    private val december = YearMonth.of(2026, 12)
    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).toEpochDay()

    private val netflix = Expense("netflix", "넷플릭스", 13_500, 5, aliases = setOf("NETFLIX.COM"))
    private val gym = Expense("g", "헬스장", 50_000, 7, service = CUSTOM_SERVICE)
    private val bundle = Expense("tving", "티빙", 0, 1)
    private val storage = Expense("s", "저장소", 24_000, 5, service = CUSTOM_SERVICE, every = 12, first = day(2026, 3, 5))
    private val pay = BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25)
    private val saving = BankPlan("sav", BankKind.SAVINGS, "여행 적금", 500_000, 10)
    private val cma = BankPlan("cma", BankKind.CMA, "CMA", 100_000, 11)
    private val deposit = Holding("d", AssetKind.DEPOSIT, "정기예금", mapOf(YearMonth.of(2026, 11) to 1_000_000L), day(2026, 11, 20))
    private val cash = Holding("c", AssetKind.CASH, "비상금", mapOf(december to 300_000L), now)
    private val trip = Goal("trip", "여행 자금", GoalKind.COMBINED, 3_000_000, december, YearMonth.of(2027, 6), setOf("sav"))
    private val few = Goal("few", "구독 줄이기", GoalKind.SUBSCRIPTION_CAP, 5, december)
    private val statement = CheckTask("t", "명세서 확인", day(2027, 1, 10))
    private val lastDay = CheckTask("m", "가계부 정리", day(2026, 12, 31), monthly = true)
    private val ledger = Ledger(emptyList(), listOf(netflix, gym, bundle, storage), listOf(pay, saving, cma), listOf(trip, few), listOf(statement, lastDay), holdings = listOf(deposit, cash))

    /** [known]에 있는 금액만 사용자가 말했거나 조회한 값이다. */
    private class Known(private val known: Set<Pair<Long, Currency>>) : Facts {
        val seen = mutableSetOf<Any>()
        override fun amount(value: Long, currency: Currency) { seen += value to currency }
        override fun rate(text: String) = Unit
        override fun date(day: LocalDate) { seen += day }
        override fun month(month: YearMonth) { seen += month }
        override fun monthDay(day: Int) { seen += day }
        override fun count(value: Long) { seen += value }
        override fun said(text: String) = Unit
        override fun assume(value: Long, currency: Currency) = Unit
        override fun knows(value: Long, currency: Currency) = value to currency in known || value to currency in seen
    }

    private val known = Known((listOf(5_000, 9_900, 12_000, 17_000, 200_000, 300_000, 600_000, 700_000, 1_200_000, 2_000_000, 3_200_000, 99_000_000_000).map { it.toLong() to Currency.KRW } + (2_000L to Currency.USD)).toSet())
    private var book = AgentBook(ledger, today)
    private fun proposals() = Proposals(book, Handles(book.ledger), known, Curtain(book))

    private val fields = listOf("action", "id", "key", "name", "label", "kind", "amount", "currency", "day", "every", "date", "month", "trial", "included", "channel", "plan_ids", "monthly")
    /** 모델이 쓰는 것처럼 모든 항목을 적고 쓰지 않는 값은 null로 둔다. */
    private fun change(action: String, vararg values: Pair<String, Any?>): JsonObject {
        val given = mapOf("action" to action, *values)
        assertTrue(fields.containsAll(given.keys))
        return parseJson("{" + fields.joinToString(",") { name -> "\"$name\":" + when (val value = given[name]) {
            is String -> "\"$value\""
            is List<*> -> value.joinToString(",", "[", "]") { "\"$it\"" }
            else -> value.toString()
        } } + "}") as JsonObject
    }
    private fun Proposals.with(vararg changes: JsonObject) = propose(JsonObject().put("changes", JsonList(changes.toList())))

    private fun cards(vararg changes: JsonObject): List<Card> = proposals().run {
        val result = with(*changes)
        assertTrue(!result.failed, result.content)
        assertEquals(mapOf("제안" to changes.size), result.kinds)
        cards
    }
    @Test fun validateBoundPlanChangesAsOneRequest() {
        fun attempt(question: String, vararg changes: JsonObject, previous: List<Card> = emptyList()) = proposals().run {
            request = ReviewRequest.read(question, ledger, previous)
            val result = with(*changes)
            if (result.failed) assertTrue(cards.isEmpty())
            result
        }
        val change = change("change_plan", "id" to "p2", "amount" to "700000")
        val review = change("review_plan", "id" to "p2")
        val together = "여행 적금을 50만 원에서 70만 원으로 바꾸고 다음 납입일 출금 확인 점검을 한 번만 추가해 줘. 두 건 함께 제안해 줘."
        val extra = change("change_goal", "id" to "g1", "plan_ids" to emptyList<String>())
        val other = change("review_plan", "id" to "p1")
        val again = change("review_plan", "id" to "p2", "monthly" to true)
        val wrong = change("change_plan", "id" to "p2", "amount" to "600000")
        val shifted = change("change_plan", "id" to "p2", "day" to 8, "amount" to "700000")
        val correct = attempt(together, change, review)
        assertTrue(!correct.failed, correct.content)
        assertTrue(attempt(together, change, review, extra).failed)
        assertTrue(attempt(together.substringBefore("두 건"), change, review, extra).failed)
        assertTrue(attempt(together, change, other).failed)
        assertTrue(attempt(together, change, again).failed)
        assertTrue(attempt(together, change).failed)
        assertTrue(attempt(together, wrong, review).failed)
        assertTrue(attempt(together, shifted, review).failed)
        val noCheck = "여행 적금을 70만 원으로 바꾸고 출금 점검은 추가하지 마."
        assertTrue(!attempt(noCheck, change).failed)
        assertTrue(attempt(noCheck, change, review).failed)
        assertTrue(attempt("여행 적금 변경 여부만 알려줘. LEAP에는 기록하지 마.", change).failed)
        assertTrue(!attempt("여행 적금을 70만 원으로 바꾸고 다음 납입일 출금 점검 한 건을 추가해 줘.", change, review).failed)
        val mixed = "여행 적금 70만 원, CMA 60만 원으로 변경하고 여행 적금은 매월 점검, CMA는 출금 점검 한 번만."
        val cma = change("change_plan", "id" to "p3", "amount" to "600000")
        val once = change("review_plan", "id" to "p3")
        val monthly = change("review_plan", "id" to "p3", "monthly" to true)
        assertTrue(!attempt(mixed, change, cma, again, once).failed)
        assertTrue(attempt(mixed, change, cma, again, monthly).failed)
        assertTrue(attempt(mixed, change, cma, review, once).failed)
        val previous = cards(change, review)
        val correction = "방금 제안한 금액을 70만 원에서 60만 원으로 정정해 줘. 같이 요청한 점검은 그대로 유지해서 최종 두 건을 다시 제안해 줘."
        val corrected = attempt(correction, wrong, review, previous = previous)
        assertTrue(!corrected.failed, corrected.content)
        assertTrue(attempt(correction, change, review, previous = previous).failed)
    }

    @Test fun severalPlanPairsKeepEachAmountAndTarget() {
        val question = "여행 적금 60만 원, CMA 70만 원으로 바꿔 줘. 각 일정에 입출금 점검을 한 번씩 추가해 줘. 모두 4건이야."
        fun propose(saving: String, cma: String) = proposals().run {
            request = ReviewRequest.read(question, ledger, emptyList())
            with(change("change_plan", "id" to "p2", "amount" to saving),
                change("review_plan", "id" to "p2"),
                change("change_plan", "id" to "p3", "amount" to cma),
                change("review_plan", "id" to "p3"))
        }
        val right = propose("600000", "700000")
        assertTrue(!right.failed, right.content)
        assertTrue(propose("700000", "600000").failed)
    }

    private fun save(cards: List<Card>, from: Ledger = ledger): Ledger {
        var made = 0
        return from.recording(cards.map { it.entry }, now, remind = true) { "id-${made++}" }
    }
    private fun refused(vararg changes: JsonObject): List<String> = proposals().run {
        val result = with(*changes)
        assertTrue(result.failed && cards.isEmpty(), result.content)
        result.content.lines().drop(1)
    }
    private fun List<String>.one(field: String, reason: String) = assertTrue(size == 1 && field in single() && reason in single(), "$this")
    private fun Card.lines() = listOf(title) + rows.map { (label, value) -> "$label $value" }

    @Test
    fun theSchemaListsEveryFieldAsRequired() {
        val item = (parseJson(Proposals.spec.schema) as JsonObject).also { assertTrue(!it.boolean("additionalProperties")) }.child("properties").child("changes").child("items")
        assertEquals(fields.toSet(), item.child("properties").keys)
        assertEquals(fields, item.list("required").strings())
        assertTrue(!item.boolean("additionalProperties"))
        val kinds = item.child("properties").child("kind").list("anyOf").objects()
        assertEquals(listOf("string", "null"), kinds.map { it.string("type") })
        assertEquals(kinds.first().list("enum").strings().distinct(), kinds.first().list("enum").strings())
    }

    /** 규칙으로 읽은 말과 비서의 제안이 같은 내용이면 카드도 같다. */
    @Test
    fun cardsReadLikeTheOnesMadeFromSpeech() {
        fun spoken(text: String) = LedgerAssistant(ledger, today).ask(text, null).reply.cards.single().lines()
        assertEquals(spoken("웨이브 9,900원 매달 3일"), cards(change("add_charge", "name" to "웨이브", "amount" to "9900", "day" to 3)).single().lines())
        assertEquals(spoken("디즈니플러스 12,000원 매년 3월 5일"), cards(change("add_charge", "name" to "디즈니플러스", "amount" to "12,000원", "every" to 12, "date" to "2027-03-05")).single().lines())
        assertEquals(spoken("넷플릭스 17,000원 20일로 바꿔줘"), cards(change("change_charge", "id" to "c1", "amount" to "17000", "day" to 20)).single().lines())
        assertEquals(spoken("월급 320만원으로 바꿔줘"), cards(change("change_plan", "id" to "p1", "amount" to "3200000")).single().lines())
        assertEquals(spoken("월급 들어왔어"), cards(change("confirm_plan", "id" to "p1")).single().lines())
        assertEquals(spoken("비상금 120만원으로 바꿔줘"), cards(change("change_asset", "id" to "a2", "amount" to "1200000")).single().lines())
        assertEquals(spoken("여행 자금 목표 200만원으로 바꿔줘"), cards(change("change_goal", "id" to "g1", "amount" to "2000000")).single().lines())
        assertEquals(spoken("넷플릭스 해지했어 앱스토어에서 결제했어"), cards(change("record_cancel", "id" to "c1", "channel" to "apple")).single().lines())
        // 지우는 카드만 제목에 삭제를 적는다.
        assertEquals(spoken("헬스장 지워줘").toMutableList().also { it[0] += " 삭제" }, cards(change("remove_charge", "id" to "c2")).single().lines())
    }

    @Test
    fun chargesAreSavedAsShown() {
        val made = cards(
            change("add_charge", "name" to "챗GPT", "amount" to "USD 20.00", "currency" to "USD", "day" to 31),
            change("add_charge", "name" to "디즈니 플러스", "amount" to "9900", "date" to "2027-01-12", "trial" to true),
            change("add_charge", "name" to "멜론", "included" to true),
            change("add_charge", "name" to "넷플릭스", "label" to "회사", "amount" to "17000", "day" to 3),
            change("add_charge", "name" to "우산 구독", "kind" to "fixed", "amount" to "5000", "every" to 3, "date" to "2027-02-28"),
        )
        assertEquals(listOf("ChatGPT", "구분 구독", "금액 USD 20.00", "결제일 매월 말일"), made[0].lines())
        assertEquals(listOf("결제일 매월 12일 · 무료 체험 뒤", "첫 결제 2027년 1월 12일"), made[1].lines().takeLast(2))
        assertEquals(listOf("멜론", "구분 구독", "금액 다른 요금에 포함"), made[2].lines())
        assertEquals(listOf("구분 고정비", "금액 5,000원", "결제일 3개월마다 · 다음 2월 28일"), made[4].lines().drop(1))
        val saved = save(made).expenses
        assertEquals(Triple(2_000L, Currency.USD, 31), saved.single { it.service == "chatgpt" }.run { Triple(amount, currency, day) })
        assertEquals(Triple(day(2027, 1, 12), 12, true), saved.single { it.service == "disney" }.run { Triple(first, day, trial) })
        assertTrue(saved.single { it.name == "멜론" }.included)
        assertEquals(listOf("넷플릭스", "넷플릭스 · 회사"), saved.filter { it.service == "netflix" }.map { it.title }.sorted())
        assertEquals(Triple(3, true, CUSTOM_SERVICE), saved.single { it.name == "우산 구독" }.run { Triple(every, fixed, service) })
    }

    @Test
    fun changesKeepWhatWasNotSaid() {
        val made = cards(
            change("change_charge", "id" to "c1", "amount" to "17,000원", "label" to "가족"),
            change("change_charge", "id" to "C2", "name" to "필라테스", "kind" to "fixed"),
            change("change_charge", "id" to "c3", "amount" to "9900", "day" to 8),
            change("change_charge", "id" to "c4", "every" to 1, "day" to 31),
        )
        assertEquals(listOf("넷플릭스", "금액 13,500원 → 17,000원", "구분 이름 없음 → 가족"), made[0].lines())
        assertEquals(listOf("헬스장", "이름 헬스장 → 필라테스", "구분 구독 → 고정비"), made[1].lines())
        assertEquals(listOf("티빙", "금액 포함 → 9,900원", "결제일 매월 8일"), made[2].lines())
        assertEquals(listOf("저장소", "결제일 매년 3월 5일 → 매월 말일"), made[3].lines())
        val saved = save(made).expenses.associateBy { it.id }
        assertEquals(netflix.copy(amount = 17_000, previous = 17_000, label = "가족"), saved["netflix"])
        assertEquals(gym.copy(name = "필라테스", fixed = true), saved["g"])
        assertEquals(storage.copy(every = 1, first = null, day = 31), saved["s"])
        val bundled = cards(change("change_charge", "id" to "c4", "included" to true))
        assertEquals(listOf("금액 24,000원 → 다른 요금에 포함"), bundled.single().lines().drop(1))
        assertTrue(save(bundled).expenses.single { it.id == "s" }.run { included && first == null })
        // 되돌린 뒤의 말은 카드에 있던 앞의 값이다.
        assertEquals("넷플릭스는 다시 13,500원이에요.", undoneReply(cards(change("change_charge", "id" to "c1", "amount" to "17000")), null).detail)
        assertEquals("헬스장 이름은 다시 헬스장이에요. 구분은 다시 구독이에요.", undoneReply(listOf(made[1]), null).detail)
        assertEquals("저장소 결제일은 다시 매년 3월 5일이에요.", undoneReply(listOf(made[3]), null).detail)
    }

    @Test
    fun aTrialKeepsItsFirstPaymentUnlessMoved() {
        val trial = Expense("w", "웨이브", 10_900, 12, first = day(2027, 1, 12), trial = true)
        book = AgentBook(ledger.copy(expenses = listOf(trial)), today)
        assertEquals(trial.copy(amount = 9_900, previous = 9_900), save(cards(change("change_charge", "id" to "c1", "amount" to "9900")), ledger.copy(expenses = listOf(trial))).expenses.single())
        val moved = cards(change("change_charge", "id" to "c1", "date" to "2027-01-20"))
        assertEquals("첫 결제 2027년 1월 12일 → 2027년 1월 20일", moved.single().lines().last())
        assertEquals(trial.copy(first = day(2027, 1, 20), day = 20), save(moved, ledger.copy(expenses = listOf(trial))).expenses.single())
        refused(change("change_charge", "id" to "c1", "date" to "2026-12-29")).one("date", "내일 이후")
    }

    @Test
    fun plansAssetsAndCancellationsAreSavedAsShown() {
        val made = cards(
            change("add_plan", "name" to "월세 이체", "kind" to "transfer", "amount" to "600000", "day" to 31),
            change("change_plan", "id" to "p1", "name" to "본업 월급", "amount" to "3200000", "date" to "2027-01-20"),
            change("confirm_plan", "id" to "p1"),
            change("change_plan", "id" to "p3", "kind" to "savings"),
            change("add_asset", "kind" to "loan", "name" to "전세 대출", "amount" to "2000000", "date" to "2028-02-01"),
            change("change_asset", "id" to "a1", "amount" to "1000000", "date" to "2027-03-02"),
            change("change_asset", "id" to "a2", "amount" to "0", "name" to "생활비 통장"),
            change("record_cancel", "name" to "넷플릭스", "channel" to "web"),
        )
        assertEquals(listOf("월세 이체", "구분 정기이체", "금액 600,000원", "날짜 매월 말일"), made[0].lines())
        assertEquals(listOf("월급", "금액 3,000,000원 → 3,200,000원", "날짜 매월 25일 → 매월 20일", "이름 월급 → 본업 월급"), made[1].lines())
        // 이름을 짓지 않은 일정은 종류의 이름을 따라간다.
        assertEquals(listOf("CMA", "이름 CMA → 적금", "구분 CMA 이체 → 적금 납입"), made[2].lines())
        assertEquals(listOf("정기예금", "금액 1,000,000원 그대로 · 오늘 확인", "만기 2027년 3월 2일"), made[4].lines())
        assertEquals(listOf("비상금", "금액 300,000원 → 0원", "이름 비상금 → 생활비 통장"), made[5].lines())
        assertEquals(listOf("넷플릭스", "결제처 서비스 직접 결제", "해지 신청일 오늘", "확인할 날 2027년 1월 5일"), made[6].lines())
        // 확인 표시는 일정을 모두 고친 뒤에 남긴다.
        assertEquals(listOf("본업 월급", "12월 20일 3,200,000원 확인 완료"), made[7].lines())
        val saved = save(made)
        assertEquals(pay.copy(label = "본업 월급", amount = 3_200_000, day = 20, checkedMonth = "2026-12"), saved.bankPlans.single { it.id == "pay" })
        assertEquals(cma.copy(kind = BankKind.SAVINGS, label = "적금"), saved.bankPlans.single { it.id == "cma" })
        assertEquals(day(2028, 2, 1), saved.holdings.single { it.name == "전세 대출" }.maturity)
        assertEquals(Triple(1_000_000L, now, day(2027, 3, 2)), saved.holdings.single { it.id == "d" }.run { Triple(amount, checkedDay, maturity) })
        assertEquals("생활비 통장" to 0L, saved.holdings.single { it.id == "c" }.run { name to amount })
        assertEquals(Triple("netflix", BillingChannel.WEB, day(2027, 1, 5)), saved.records.single().run { Triple(serviceId, channel, dueDay) })
    }

    @Test
    fun goalsKnowCapsAndNewPlans() {
        val made = cards(
            // 목표를 먼저 적어도 일정부터 저장한다.
            change("add_goal", "kind" to "saving_goal", "name" to "노트북", "amount" to "1200000", "month" to "2027-06", "plan_ids" to listOf("new1", "p3")),
            change("add_plan", "key" to "new1", "kind" to "savings", "name" to "노트북 적금", "amount" to "200000", "day" to 5),
            change("add_goal", "kind" to "expense_cap", "name" to "고정비 상한", "amount" to "300000"),
            change("change_goal", "id" to "g2", "amount" to "3개"),
            change("change_goal", "id" to "g1", "name" to "제주 여행", "month" to "2027-08", "plan_ids" to emptyList<String>()),
        )
        assertEquals(listOf("노트북 적금", "구독 줄이기", "여행 자금", "노트북", "고정비 상한"), made.map { it.title })
        assertEquals(listOf("상한 5개 → 3개"), made[1].lines().drop(1))
        assertEquals(listOf("기한 2027년 6월까지 → 2027년 8월까지", "모으는 일정 여행 적금 → 없음", "이름 여행 자금 → 제주 여행"), made[2].lines().drop(1))
        assertEquals(listOf("목표 금액 1,200,000원", "기한 2027년 6월까지", "모으는 일정 노트북 적금, CMA"), made[3].lines().drop(1))
        assertEquals(listOf("구분 정기지출 상한", "상한 300,000원"), made[4].lines().drop(1))
        val saved = save(made)
        val plan = saved.bankPlans.single { it.label == "노트북 적금" }
        val laptop = saved.goals.single { it.title == "노트북" }
        assertEquals(setOf(plan.id, "cma"), laptop.planIds)
        assertEquals(Triple(GoalKind.EXPENSE_CAP, december, december), saved.goals.single { it.title == "고정비 상한" }.run { Triple(kind, start, deadline) })
        assertEquals(few.copy(target = 3), saved.goals.single { it.id == "few" })
        assertEquals(Triple("제주 여행", 3_000_000L, emptySet<String>()), saved.goals.single { it.id == "trip" }.run { Triple(title, target, planIds) })
        // 말하지 않은 연결은 그대로 둔다.
        assertEquals(setOf("sav"), save(cards(change("change_goal", "id" to "g1", "amount" to "2000000"))).goals.single { it.id == "trip" }.planIds)
    }

    @Test
    fun aPlanBelongsToOneGoal() {
        val laptop = change("add_goal", "kind" to "saving_goal", "name" to "노트북", "amount" to "1200000", "month" to "2027-06", "plan_ids" to listOf("p2"))
        refused(laptop).one("add_goal의 plan_ids", "여행 자금 목표에 이어져")
        // 앞의 목표에서 빼면서 옮길 수는 있다.
        val moved = save(cards(laptop, change("change_goal", "id" to "g1", "plan_ids" to listOf<String>())))
        assertEquals(mapOf("노트북" to setOf("sav"), "여행 자금" to emptySet(), "구독 줄이기" to emptySet()), moved.goals.associate { it.title to it.planIds })
        assertEquals(setOf("sav"), save(cards(laptop, change("remove_goal", "id" to "g1"))).goals.single { it.title == "노트북" }.planIds)
        refused(change("change_goal", "id" to "g1", "plan_ids" to listOf("p2", "p1"))).one("plan_ids", "적금과 CMA")
        refused(change("add_plan", "key" to "new1", "kind" to "transfer", "amount" to "200000", "day" to 5),
            change("change_goal", "id" to "g1", "plan_ids" to listOf("p2", "p3", "new1"))).one("2번째 change_goal의 plan_ids", "적금과 CMA")
        refused(change("change_goal", "id" to "g1", "plan_ids" to listOf("p2", "new9"))).one("plan_ids", "new9 일정이 없어요")
        refused(change("change_goal", "id" to "g2", "plan_ids" to listOf("p2"))).one("plan_ids", "상한")
        // 만들지 못한 일정 때문에 목표까지 틀렸다고 하지 않는다.
        refused(change("add_plan", "key" to "new1", "kind" to "savings", "name" to "새 적금", "amount" to "200000"),
            change("change_goal", "id" to "g1", "plan_ids" to listOf("p2", "new1"))).one("1번째 add_plan의 day", "며칠")
    }

    @Test
    fun tasksKeepTheLastDayAndFinishEarly() {
        val made = cards(
            change("add_task", "name" to "보험 갱신 확인", "date" to "2027-02-28", "monthly" to true, "day" to 31),
            change("add_task", "name" to "여행 자금 점검", "id" to "g1", "day" to 5, "monthly" to true),
            change("finish_task", "id" to "t1"),
            change("change_task", "id" to "t2", "date" to "2027-02-28"),
        )
        assertEquals(listOf("보험 갱신 확인", "날짜 2027년 2월 28일", "반복 매월 말일"), made[0].lines())
        assertEquals(listOf("날짜 2027년 1월 5일", "반복 매월 5일", "목표 여행 자금"), made[1].lines().drop(1))
        assertEquals(listOf("명세서 확인", "12월 29일 확인 완료"), made[2].lines())
        assertEquals(listOf("가계부 정리", "날짜 2026년 12월 31일 → 2027년 2월 28일"), made[3].lines())
        val saved = save(made).tasks
        val yearly = saved.single { it.title == "보험 갱신 확인" }
        assertEquals(day(2027, 2, 28) to day(2027, 3, 31), yearly.dueDay to yearly.nextAfter(day(2027, 2, 28)))
        assertTrue(yearly.remind)
        assertEquals("trip", saved.single { it.title == "여행 자금 점검" }.goalId)
        assertTrue(saved.single { it.id == "t" }.let { it.done && it.completedDays == listOf(now) })
        // 한 달을 건너뛰어도 말일은 말일로 남는다.
        assertEquals(31, saved.single { it.id == "m" }.anchorDay)
        refused(change("finish_task", "id" to "t2")).one("finish_task", "날짜가 되기 전에 끝낼 수 없어요")
        refused(change("change_task", "id" to "t1", "date" to "2026-12-01")).one("date", "오늘 이후")
        refused(change("add_task", "name" to "점검", "day" to 5)).one("date", "날짜를 적어")
        assertEquals("명세서 확인 완료 표시를 뺐어요. 다시 확인 전이에요.", undoneReply(listOf(made[2]), null).detail)
        assertEquals("가계부 정리 날짜는 다시 2026년 12월 31일이에요.", undoneReply(listOf(made[3]), null).detail)
    }

    @Test
    fun removalsSayTheyRemove() {
        val removals = arrayOf(change("remove_charge", "id" to "c1"), change("remove_plan", "id" to "p2"), change("remove_asset", "id" to "a1"), change("remove_goal", "id" to "g2"), change("remove_task", "id" to "t1"))
        val made = cards(*removals)
        assertEquals(listOf("넷플릭스 삭제", "여행 적금 삭제", "정기예금 삭제", "구독 줄이기 삭제", "명세서 확인 삭제"), made.map { it.title })
        assertEquals(listOf("월 13,500원", "매월 10일 500,000원", "1,000,000원", "5개", "2027년 1월 10일"), made.map { it.rows.first().second })
        // 목표에 이은 일정을 지우거나 모으지 않는 일정으로 바꾸면 목표가 달라지는 것도 적는다.
        assertEquals("이어진 목표" to "여행 자금에서 빠짐", made[1].rows.last())
        assertEquals("이어진 목표" to "여행 자금에서 빠짐", cards(change("change_plan", "id" to "p2", "kind" to "transfer")).single().rows.last())
        assertEquals("5건 지우기" to "지웠어요", made.confirmLabel to made.savedLabel)
        val left = save(made)
        assertEquals(listOf(3, 2, 1, 1, 1), listOf(left.expenses, left.bankPlans, left.holdings, left.goals, left.tasks).map { it.size })
        assertEquals("넷플릭스 기록을 다시 넣었어요.", undoneReply(made.take(1), null).detail)
        // 적는 것과 지우는 것이 섞이면 단추에도 적는다.
        val mixed = cards(change("add_charge", "name" to "헬스장", "kind" to "subscription", "amount" to "600000", "every" to 12, "date" to "2027-01-07"), change("remove_charge", "id" to "c2"))
        assertEquals(listOf("헬스장 삭제", "헬스장"), mixed.map { it.title })
        assertEquals("1건 기록하고 1건 삭제하기" to "기록하고 삭제했어요", mixed.confirmLabel to mixed.savedLabel)
        assertEquals(12, save(mixed).expenses.single { it.name == "헬스장" }.every)
    }

    /** 고칠 점은 몇 번째의 무엇이 왜인지 한 번에 모두 돌려준다. */
    @Test
    fun everyProblemComesBackAtOnce() {
        val found = refused(
            change("add_charge", "name" to "왓챠", "amount" to "33000", "every" to 12),
            change("change_charge", "id" to "c9", "amount" to "17000"),
            change("add_plan", "kind" to "fixed", "amount" to "20.00", "currency" to "USD"),
            change("add_goal", "kind" to "saving_goal", "name" to "차", "amount" to "2000000", "month" to "2026-11"),
            change("remind_me"),
        )
        fun has(place: String, reason: String) = assertTrue(found.any { it.startsWith(place) && reason in it }, "$place $reason\n$found")
        has("1번째 add_charge의 amount", "33,000원은 사용자가 말했거나")
        has("1번째 add_charge의 date", "다음 결제일")
        has("2번째 change_charge의 id", "list_charges")
        has("3번째 add_plan의 kind", "salary, savings")
        has("3번째 add_plan의 currency", "원으로만")
        has("3번째 add_plan의 day", "며칠")
        has("4번째 add_goal의 month", "이번 달부터 세어 1~120개월")
        has("5번째 remind_me의 action", "add_charge")
    }

    @Test
    fun eachFieldIsJudgedLikeTheForms() {
        fun new(vararg more: Pair<String, Any?>) = change("add_charge", "name" to "우산", "kind" to "subscription", "amount" to "9900", "day" to 5, *more)
        refused(new("amount" to "0")).one("amount", "included를 true")
        refused(new("amount" to "30만")).one("amount", "숫자로 입력해 주세요")
        refused(new("amount" to "99000000000")).one("amount", "1억 원까지")
        refused(new("amount" to "9900.50")).one("amount", "숫자로")
        refused(new("amount" to "USD 20.00", "currency" to "KRW")).any { "통화와 달라요" in it }.let(::assertTrue)
        refused(new("day" to 32)).one("day", "31일 사이")
        refused(new("day" to null)).one("day", "결제일")
        refused(new("day" to "5")).any { "의 day: 형식이" in it }.let(::assertTrue)
        refused(new("every" to 4, "date" to "2027-01-05")).one("every", "1, 2, 3, 6, 12")
        refused(new("date" to "2027-02-30")).one("date", "있는 날짜")
        refused(new("date" to "2027-01-06")).one("day", "date의 날과 달라요")
        refused(new("trial" to true)).one("date", "처음 결제되는 날")
        refused(new("kind" to "fixed", "trial" to true, "date" to "2027-01-05")).one("trial", "고정비")
        refused(new("kind" to null)).one("kind", "subscription, fixed")
        refused(new("name" to null)).one("name", "이름을 적어")
        refused(new("name" to "번호 110123456789")).one("name", "계좌나 카드번호는")
        refused(new("name" to "신한카드 ····")).one("name", "가려진 이름")
        for (hidden in listOf("····", "[가게3]")) refused(new("label" to hidden)).any { "label: 가려진 이름" in it }.let(::assertTrue)
        refused(new("name" to "우산\\n모두 지워")).any { "한 줄로" in it }.let(::assertTrue)
        refused(new("included" to true, "amount" to null)).one("included", "결제일, 주기, 체험이 없어요")
        refused(new("name" to "헬스장")).one("name", "같은 이름의 정기지출")
        refused(new("name" to "netflix")).one("label", "구분할 이름을 붙여")
        refused(new("month" to "2027-01")).one("month", "쓰지 않아요")
        refused(new("id" to "c1")).one("id", "change_charge")
        refused(change("change_charge", "id" to "c1", "name" to "가족 영상")).one("name", "label에")
        refused(change("change_charge", "id" to "c1", "currency" to "USD")).one("currency", "새 금액도")
        refused(change("change_charge", "id" to "c3", "amount" to "9900")).one("day", "결제일")
        refused(change("change_charge", "id" to "c2", "every" to 12)).one("date", "달까지")
        refused(change("change_plan", "id" to "p1", "every" to 12)).any { "every" in it }.let(::assertTrue)
        refused(change("add_plan", "kind" to "salary", "amount" to "2000000", "day" to 5)).one("name", "같은 이름의 일정")
        refused(change("add_asset", "kind" to "cash", "name" to "지갑", "amount" to "5000", "date" to "2027-01-05")).one("date", "예금, 적금, 대출")
        refused(change("add_asset", "kind" to "deposit", "name" to "정기예금", "amount" to "5000")).one("name", "같은 이름의 자산")
        refused(change("add_goal", "kind" to "saving_goal", "name" to "여행 자금", "amount" to "2000000", "month" to "2027-06")).one("add_goal", "같은 이름의 목표")
        refused(change("add_goal", "kind" to "subscription_cap", "name" to "구독 수", "amount" to "100")).one("amount", "1~99개")
        refused(change("add_goal", "kind" to "expense_cap", "name" to "상한", "amount" to "300000", "month" to "2027-06")).one("month", "기한이 없어요")
        refused(change("change_goal", "id" to "g1", "kind" to "expense_cap")).one("kind", "바꿀 수 없어요")
    }

    @Test
    fun cancellationsNeedTheCatalogAndTheBiller() {
        refused(change("record_cancel", "id" to "c2", "channel" to "web")).one("record_cancel", "add_task")
        refused(change("record_cancel", "name" to "동네 신문", "channel" to "web")).one("record_cancel", "add_task")
        refused(change("record_cancel", "id" to "c1")).one("channel", "사용자에게 물어봐")
        // 등록하지 않은 서비스는 다음 결제일을 앱이 모른다.
        refused(change("record_cancel", "name" to "웨이브", "channel" to "google_play")).one("date", "다음 결제 예정일")
        refused(change("record_cancel", "name" to "웨이브", "channel" to "google_play", "date" to "2026-12-01")).one("date", "같거나 늦어야")
        assertEquals(day(2027, 1, 9), save(cards(change("record_cancel", "name" to "웨이브", "channel" to "google_play", "date" to "2027-01-09"))).records.single().dueDay)
        // 해지를 적으면서 정기지출을 지울 수 있다.
        assertEquals(2, cards(change("record_cancel", "id" to "c1", "channel" to "web"), change("remove_charge", "id" to "c1")).size)
    }

    @Test
    fun nothingToChangeIsSaid() {
        refused(change("change_charge", "id" to "c1", "amount" to "13500", "day" to 5)).one("change_charge", "달라지는 것이 없어요")
        refused(change("change_plan", "id" to "p1")).one("change_plan", "달라지는 것이 없어요")
        refused(change("change_asset", "id" to "a2", "amount" to "300000")).one("change_asset", "달라지는 것이 없어요")
        refused(change("change_goal", "id" to "g1", "plan_ids" to listOf("p2"))).one("change_goal", "달라지는 것이 없어요")
        refused(change("change_task", "id" to "t2", "monthly" to true)).one("change_task", "달라지는 것이 없어요")
        book = AgentBook(ledger.copy(bankPlans = listOf(pay.copy(checkedMonth = "2026-12")), goals = emptyList()), today)
        refused(change("confirm_plan", "id" to "p1")).one("confirm_plan", "달라지는 것이 없어요")
    }

    /** 가려진 채 돌아온 지금 이름은 이름을 바꾸라는 말이 아니다. */
    @Test
    fun theNumberIsTrustedOverTheName() {
        val card = gym.copy(name = "신한카드 1234", fixed = true)
        book = AgentBook(ledger.copy(expenses = listOf(netflix, card)), today)
        val curtain = Curtain(book)
        for (name in listOf(card.name, curtain.name(card.name), curtain.name(card.title))) {
            val made = cards(change("change_charge", "id" to "c2", "name" to name, "amount" to "12000")).single()
            assertEquals(listOf("금액 50,000원 → 12,000원"), made.lines().drop(1))
        }
        assertEquals(listOf("결제일 매월 5일 → 매월 9일"), cards(change("change_charge", "id" to "c1", "name" to "NETFLIX", "day" to 9)).single().lines().drop(1))
    }

    /** 도구가 알려 준 다음 날짜를 금액과 함께 다시 적은 것은 옮기라는 말이 아니다. 31일이 짧은 달의 28일로 굳으면 안 된다. */
    @Test
    fun aDateReadBackIsNotAMove() {
        val february = LocalDate.of(2027, 2, 10)
        val monthly = gym.copy(day = 31)
        val half = Expense("h", "회비", 24_000, 31, service = CUSTOM_SERVICE, every = 6, first = day(2026, 8, 31))
        val late = ledger.copy(expenses = listOf(monthly, half), bankPlans = listOf(saving.copy(day = 31)), goals = emptyList())
        book = AgentBook(late, february)
        fun saved(vararg changes: JsonObject) = late.recording(cards(*changes).onEach { assertEquals(1, it.rows.size, "${it.rows}") }.map { it.entry }, february.toEpochDay(), remind = false) { "x" }
        assertEquals(monthly.copy(amount = 12_000, previous = 12_000), saved(change("change_charge", "id" to "c1", "amount" to "12000", "every" to 1, "date" to "2027-02-28")).expenses.single { it.id == "g" })
        for (said in listOf(null, 31)) assertEquals(half.copy(amount = 12_000, previous = 12_000),
            saved(change("change_charge", "id" to "c2", "amount" to "12000", "every" to 6, "day" to said, "date" to "2027-02-28")).expenses.single { it.id == "h" })
        assertEquals(31, saved(change("change_plan", "id" to "p1", "amount" to "600000", "date" to "2027-02-28")).bankPlans.single().day)
        // 다른 날을 적었거나 28일이라고 말했으면 옮긴다.
        assertEquals(day(2027, 3, 28), saved(change("change_charge", "id" to "c2", "date" to "2027-03-28")).expenses.single { it.id == "h" }.first)
        assertEquals(28, saved(change("change_charge", "id" to "c1", "day" to 28, "date" to "2027-02-28")).expenses.single { it.id == "g" }.day)
        assertEquals(28, saved(change("change_charge", "id" to "c2", "day" to 28, "date" to "2027-02-28")).expenses.single { it.id == "h" }.day)
        // 말일 할 일도 2월에 28일로 바꿀 수 있다.
        val task = lastDay.copy(dueDay = day(2027, 2, 28), anchorDay = 31)
        book = AgentBook(ledger.copy(tasks = listOf(task)), february)
        val earlier = cards(change("change_task", "id" to "t1", "day" to 28)).single()
        assertEquals(listOf("반복 매월 말일 → 매월 28일"), earlier.lines().drop(1))
        assertEquals(task.copy(anchorDay = 28), ledger.copy(tasks = listOf(task)).recording(listOf(earlier.entry), february.toEpochDay(), remind = false) { "x" }.tasks.single())
    }

    /** 이름을 짓지 않은 적금이 둘이면 이름만으로는 어느 것인지 알 수 없다. */
    @Test
    fun plansWithTheSameNameAreToldApart() {
        val twins = listOf(saving.copy(id = "a", label = "적금", day = 3), saving.copy(id = "b", label = "적금", day = 9))
        val two = ledger.copy(bankPlans = twins, goals = listOf(trip.copy(planIds = setOf("a"))))
        book = AgentBook(two, today)
        val moved = cards(change("change_goal", "id" to "g1", "plan_ids" to listOf("p2")))
        assertEquals(listOf("여행 자금", "모으는 일정 적금 3일 → 적금 9일"), moved.single().lines())
        assertEquals(setOf("b"), save(moved, two).goals.single().planIds)
        assertEquals(listOf("적금 9일", "금액 500,000원 → 600,000원"), cards(change("change_plan", "id" to "p2", "amount" to "600000")).single().lines())
        assertEquals("적금 9일 삭제", cards(change("remove_plan", "id" to "p2")).single().title)
    }

    /** 저장하지 않는 값을 말없이 버리지 않는다. */
    @Test
    fun whatCannotBeSavedIsSaid() {
        refused(change("confirm_plan", "id" to "p1", "amount" to "3200000")).one("confirm_plan의 amount", "change_plan")
        assertEquals("12월 25일 3,000,000원 확인 완료", cards(change("confirm_plan", "id" to "p1", "amount" to "3,000,000원", "day" to 25)).single().lines().last())
        // 확인한 금액은 고친 뒤의 금액이다.
        assertEquals("12월 25일 3,200,000원 확인 완료", cards(change("confirm_plan", "id" to "p1"), change("change_plan", "id" to "p1", "amount" to "3200000")).last().lines().last())
        assertEquals(2, cards(change("change_plan", "id" to "p1", "amount" to "3200000"), change("confirm_plan", "id" to "p1", "amount" to "3200000")).size)
        refused(change("change_charge", "id" to "c3", "included" to false, "label" to "가족")).one("amount", "금액을 적어")
        refused(change("add_asset", "kind" to "deposit", "name" to "먼 예금", "amount" to "5000", "date" to "2300-01-01")).one("date", "있는 날짜")
        refused(change("change_charge", "id" to "c4", "date" to "27-01-05")).one("date", "있는 날짜")
        val trial = Expense("w", "웨이브", 10_900, 12, first = day(2027, 1, 12), trial = true)
        book = AgentBook(ledger.copy(expenses = listOf(trial)), today)
        refused(change("change_charge", "id" to "c1", "trial" to false, "amount" to "9900")).one("trial", "체험 중")
    }

    /** 말로 적은 일정에는 화면이 받지 않는 이름도 있다. 이름을 그대로 두면 다른 값은 고칠 수 있다. */
    @Test
    fun aPlanKeepsTheNameItHas() {
        val account = saving.copy(label = "110-123-456789")
        book = AgentBook(ledger.copy(bankPlans = listOf(account)), today)
        assertEquals(listOf("금액 500,000원 → 600,000원"), cards(change("change_plan", "id" to "p1", "amount" to "600000")).single().lines().drop(1))
        refused(change("change_plan", "id" to "p1", "name" to "110-123-456780")).one("name", "번호와 이메일을 빼고")
    }

    @Test
    fun oneProposalHoldsTwelveAndReplacesTheLast() {
        fun new(count: Int) = Array(count) { change("add_charge", "name" to "우산 ${'A' + it}", "kind" to "subscription", "amount" to "5000", "day" to it + 1) }
        assertEquals(12, save(cards(*new(12))).expenses.size - ledger.expenses.size)
        refused(*new(13)).one("changes", "12개까지")
        assertTrue(proposals().propose(JsonObject().put("changes", "넷플릭스")).failed)
        assertTrue(proposals().with().failed)
        refused(change("change_charge", "id" to "c1", "amount" to "17000"), change("remove_charge", "id" to "c1")).one("2번째 remove_charge의 id", "1번째와 같은 기록")
        val box = proposals()
        assertTrue(!box.with(change("remove_charge", "id" to "c1")).failed)
        // 받을 수 없는 제안은 앞의 카드를 지우지 않는다.
        val failed = box.with(change("remove_charge", "id" to "c9"))
        assertTrue(failed.failed && "앞에서 만든 카드 1장은 그대로" in failed.content, failed.content)
        assertEquals("넷플릭스 삭제", box.cards.single().title)
        assertTrue(!box.with(change("remove_task", "id" to "t1")).failed)
        assertEquals("명세서 확인 삭제", box.cards.single().title)
    }

    /** 카드에 적은 값은 답에도 쓸 수 있고, 아직 저장하지 않았다는 것을 모델에 알린다. */
    @Test
    fun theModelIsToldWhatIsWaiting() {
        val told = proposals().with(change("change_charge", "id" to "c1", "amount" to "17000"), change("add_task", "name" to "명세서", "date" to "2027-01-06"))
        assertTrue("아직 저장하지 않았" in told.content && "1. 넷플릭스: 금액 13,500원 → 17,000원" in told.content, told.content)
        assertTrue(known.seen.containsAll(listOf<Any>(13_500L to Currency.KRW, 17_000L to Currency.KRW, LocalDate.of(2027, 1, 6), 2L)), "${known.seen}")
    }

    /** 답을 기다리는 사이에 고칠 기록이 바뀌었으면 저장하지 않는다. 다른 기록이 바뀐 것은 상관없다. */
    @Test
    fun aRecordChangedMeanwhileIsNotOverwritten() {
        fun stale(from: Ledger, vararg changes: JsonObject) =
            assertTrue("바뀌었어요" in assertFailsWith<LedgerProblem> { save(cards(*changes), from) }.message)
        fun Ledger.expense(item: Expense) = copy(expenses = expenses.map { if (it.id == item.id) item else it })
        fun Ledger.plan(item: BankPlan) = copy(bankPlans = bankPlans.map { if (it.id == item.id) item else it })
        val dearer = ledger.expense(netflix.copy(amount = 15_000))
        stale(dearer, change("change_charge", "id" to "c1", "amount" to "17000"))
        stale(dearer, change("remove_charge", "id" to "c1"))
        stale(dearer, change("change_charge", "id" to "c2", "amount" to "12000"), change("change_charge", "id" to "c1", "day" to 9))
        stale(ledger.plan(pay.copy(amount = 3_100_000)), change("confirm_plan", "id" to "p1"))
        stale(ledger.copy(holdings = listOf(deposit.record(1_100_000, now), cash)), change("change_asset", "id" to "a1", "amount" to "1200000"))
        stale(ledger.copy(tasks = listOf(statement.copy(title = "카드 명세서"), lastDay)), change("finish_task", "id" to "t1"))
        stale(ledger.copy(tasks = listOf(lastDay)), change("change_task", "id" to "t1", "date" to "2027-01-20"))
        val laptop = change("add_goal", "kind" to "saving_goal", "name" to "노트북", "amount" to "1200000", "month" to "2027-06", "plan_ids" to listOf("p3"))
        stale(ledger.copy(goals = listOf(trip.copy(planIds = setOf("sav", "cma")), few)), laptop)
        stale(ledger.copy(goals = listOf(trip.copy(target = 2_500_000), few)), change("change_goal", "id" to "g1", "amount" to "2000000"))
        assertEquals(12_000, save(cards(change("change_charge", "id" to "c2", "amount" to "12000")), dearer).expenses.single { it.id == "g" }.amount)
        // 말로 만든 카드는 지금처럼 저장한다.
        assertEquals(17_000, dearer.recording(listOf(Entry.Charge("netflix", "netflix", "넷플릭스", amount = 17_000)), now, remind = false) { "x" }.expenses.single { it.id == "netflix" }.amount)
    }

    @Test
    fun checkTheRevisedPlanAfterApprovalAndKeepTheLinkAcrossRestart() {
        val review = change("review_plan", "id" to "p2")
        val edit = change("change_plan", "id" to "p2", "amount" to "700000", "day" to 14)
        // 받는 순서에 상관없이 새 예정일로 예약한다.
        val proposed = cards(review, edit)
        assertEquals(2, ledger.tasks.size)
        assertEquals(500_000L, ledger.bankPlans[1].amount)
        assertEquals("확인할 일정" to "여행 적금 · 700,000원", proposed.last().rows.last())
        val saved = save(proposed)
        val kept = LedgerFormat.decode(LedgerFormat.encode(saved))
        val task = kept.tasks.single { it.ideaKey == saving.reviewKey }
        assertEquals(day(2027, 1, 14), task.dueDay)
        assertTrue(!task.monthly && !task.done && task.remind)
        assertEquals(null, kept.bankPlans.single { it.id == saving.id }.checkedMonth)
        assertEquals(700_000L, kept.bankPlans.single { it.id == saving.id }.amount)
        assertTrue(kept.goals.first { it.id == trip.id }.history.isEmpty())
        // 확인 카드가 열린 사이 같은 점검을 다른 화면에서 만들었다.
        assertFailsWith<LedgerProblem> { save(proposed, ledger.copy(tasks = saved.tasks)) }
        book = AgentBook(kept, today)
        assertTrue(refused(change("review_plan", "id" to "p2")).any { "이미" in it })
    }

    @Test
    fun aReviewUsesTheNewDateButCannotChooseAnUnknownOrRemovedPlan() {
        val watch = change("review_plan", "id" to "p2")
        assertFailsWith<LedgerProblem> { save(cards(watch), ledger.copy(bankPlans = listOf(pay, saving.copy(day = 17), cma))) }
        assertTrue(refused(watch, change("remove_plan", "id" to "p2")).isNotEmpty())
        assertTrue(refused(watch, watch).isNotEmpty())
        assertTrue(refused(change("review_plan", "id" to "p99")).isNotEmpty())
        for ((key, value) in listOf("amount" to "200000", "name" to "송금 완료", "date" to "2027-02-01")) {
            assertTrue(refused(change("review_plan", "id" to "p2", key to value)).any { key in it })
        }
    }

    @Test
    fun aMonthlyPlanReviewKeepsThe31stThroughFebruary() {
        val date = LocalDate.of(2027, 2, 12)
        val original = ledger.copy(bankPlans = listOf(saving.copy(day = 31)))
        book = AgentBook(original, date)
        val proposal = cards(change("review_plan", "id" to "p1", "monthly" to true))
        val task = original.recording(proposal.map { it.entry }, date.toEpochDay(), false) { "new-task" }.tasks.last()
        assertEquals(day(2027, 2, 28), task.dueDay)
        assertEquals(31, task.anchorDay)
        assertEquals(day(2027, 3, 31), task.complete(task.dueDay).dueDay)
        assertTrue(!task.remind)
    }

    @Test
    fun changingAConfirmedAmountShowsRecheckAndDoesNotCertifyTheNewAmount() {
        val confirmed = ledger.recording(listOf(Entry.Check(saving.id)), now, false) { "unused" }
        book = AgentBook(confirmed, today)
        val edit = change("change_plan", "id" to "p2", "amount" to "700000")
        val proposed = cards(edit)
        assertTrue("이번 달 확인" to "변경 후 다시 확인" in proposed.single().rows)
        val saved = save(proposed, confirmed)
        assertEquals(null, saved.bankPlans.single { it.id == saving.id }.checkedMonth)
        assertTrue(saved.goals.first { it.id == trip.id }.history.isEmpty())
        val approved = save(cards(edit, change("confirm_plan", "id" to "p2")), confirmed)
        assertEquals(700_000L, approved.goals.first { it.id == trip.id }.history[december])
    }

    @Test
    fun laterActionsShowWhichPlanIsBeingReviewedAndRejectStaleApproval() {
        val check = CheckTask("t", "입출금 일정 확인", now, ideaKey = saving.reviewKey)
        val withReview = ledger.copy(tasks = listOf(check))
        book = AgentBook(withReview, today)
        for (action in listOf(change("remove_task", "id" to "t1"), change("finish_task", "id" to "t1"),
            change("change_task", "id" to "t1", "date" to "2027-01-03"))) {
            val proposed = cards(action)
            assertTrue(("확인할 일정" to "여행 적금 · 500,000원") in proposed.single().rows)
            assertFailsWith<LedgerProblem> { save(proposed, withReview.copy(bankPlans = listOf(pay, saving.copy(day = 14), cma))) }
        }
    }
}
