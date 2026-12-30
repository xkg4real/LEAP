package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 정기지출, 자산, 입출금 일정에서 무엇을 어떤 차례와 말로 묻는지. 두 앱의 화면이 이대로 묻는다. */
class FormQuestionsTest {
    private val today = LocalDate.of(2026, 12, 29).toEpochDay()
    private val month = YearMonth.of(2026, 12)

    /** 확인 화면에만 있는 줄에는 "-", 묻기만 하는 질문에는 "+"를 붙인다. */
    private fun List<FormQuestion>.order() = joinToString(" ") { it.key + (if (it.asked) "" else "-") + if (it.listed) "" else "+" }
    private operator fun List<FormQuestion>.get(key: String) = single { it.key == key }
    private fun FormQuestion.words() = listOf(ask, name, answer)

    private fun expense(
        service: String = "netflix", name: String = "", label: String = "", fixed: Boolean = false, currency: Currency = Currency.KRW,
        amount: String = "", day: String = "", every: Int = 1, included: Boolean = false, trial: Boolean = false, next: Long? = null, trialDate: Long? = null,
        existing: Expense? = null, expenses: List<Expense> = emptyList(), alarms: Boolean = true, remind: Boolean = false, reminders: Boolean = true,
    ) = ExpenseInput(service, name, label, fixed, currency, amount, day, every, included, trial, next,
        existing?.let { ExpenseInput.shownDate(it, today) }, existing, expenses, today, trialDate).questions(existing == null, alarms, remind, reminders)

    private fun asset(
        kind: AssetKind, name: String = "", amount: String = "", maturity: Long? = null, existing: Holding? = null, holdings: List<Holding> = listOfNotNull(existing),
        alarms: Boolean = true, remind: Boolean = false, reminders: Boolean = true,
    ) = HoldingInput(kind, name, amount, maturity != null, maturity, existing, holdings).questions(alarms, remind, reminders)

    private fun bank(kind: BankKind, label: String = "", amount: String = "", day: String = "", alarms: Boolean = true, remind: Boolean = false, reminders: Boolean = true) =
        BankPlanInput(kind, label, amount, day).questions(alarms, remind, reminders)

    @Test
    fun anExpenseAsksOnlyWhatItsAnswersNeed() {
        assertEquals("service amount cycle day label- extras+ trial- alarm-", expense().order())
        assertEquals("service amount cycle day label- extras+ trial- alarm-", expense("").order())
        assertEquals("service name sort amount cycle day extras+ trial- alarm-", expense(CUSTOM_SERVICE).order())
        // 고정비에는 무료 체험이 없고, 포함된 구독은 금액과 날짜와 알림이 없다.
        assertEquals("service name sort amount cycle day extras+ alarm-", expense(CUSTOM_SERVICE, "월세", fixed = true).order())
        assertEquals("service amount cycle day label- extras+ alarm-", expense("mobile").order())
        assertEquals("service cycle label-", expense(included = true).order())
        assertEquals("service amount cycle date label- extras+ trial- alarm-", expense(every = 12).order())
        assertEquals("service amount cycle date label- extras+ trial- alarm-", expense(trial = true).order())
        // 예시나 합계에서 빠지는 일정에는 알림이 없다.
        assertEquals("service amount cycle day label- extras+ trial-", expense(alarms = false).order())
        assertEquals("service amount cycle day label-", expense("mobile", alarms = false).order())
        val saved = Expense("netflix", "넷플릭스", 17_000, 5)
        assertEquals("service amount cycle day label extras+ trial- alarm-", expense(expenses = listOf(saved)).order())
        // 고칠 때는 무엇을 내는지 묻지 않고, 자기 자신은 같은 서비스로 세지 않는다.
        val again = expense(existing = saved, expenses = listOf(saved))
        assertEquals("amount cycle day label- extras+ trial- alarm-", again.order())
        assertTrue(again["label"].skips)
    }

    @Test
    fun anExpenseSaysWhatWasAnswered() {
        assertEquals(listOf("무엇을 내고 있나요?", "항목", null), expense("")["service"].words())
        assertFalse(expense("")["service"].ready)
        assertEquals("receipt", expense("")["service"].mark)
        assertEquals(listOf("무엇을 내고 있나요?", "항목", "넷플릭스"), expense()["service"].words())
        assertEquals("직접 입력", expense(CUSTOM_SERVICE, "동네 헬스장")["service"].answer)
        assertEquals("월세", expense(CUSTOM_SERVICE, "월세", fixed = true)["service"].answer)
        assertEquals("직접 입력", expense(CUSTOM_SERVICE, "월세")["service"].answer)

        val named = expense(CUSTOM_SERVICE, " 새봄헬스 ")
        assertEquals(listOf("이름이 무엇인가요?", "이름", "새봄헬스"), named["name"].words())
        assertEquals("동네 헬스장" to "명세서에서 알아볼 수 있는 이름으로 적어 주세요.", named["name"].run { placeholder to hint })
        assertFalse(expense(CUSTOM_SERVICE)["name"].ready)
        expense(CUSTOM_SERVICE, "계좌 1234-56-789012")["name"].run { assertFalse(ready || problem == null) }
        assertEquals(listOf("구독인가요, 고정비인가요?", "구분", "구독"), named["sort"].words())
        assertEquals("고정비", expense(CUSTOM_SERVICE, fixed = true)["sort"].answer)

        val paid = expense(amount = "17000", day = "5")
        assertEquals(listOf("얼마를 내나요?", "금액", "17,000원"), paid["amount"].words())
        assertEquals(listOf(null, "1만 7,000원", "한 번 결제할 때 나가는 금액을 적어 주세요."), paid["amount"].run { listOf(problem, reading, hint) })
        assertEquals(listOf("얼마나 자주 내나요?", "결제 주기", "매월"), paid["cycle"].words())
        assertEquals("결제되는 달에만 합계에 넣어요.", paid["cycle"].hint)
        assertEquals(listOf("매월 며칠에 나가나요?", "결제일", "5일"), paid["day"].words())
        assertFalse(expense()["amount"].ready || expense()["day"].ready || expense(day = "32")["day"].ready)
        assertEquals("1원부터 1억 원까지 숫자로 입력해 주세요.", expense(amount = "0")["amount"].problem)
        val abroad = expense(currency = Currency.USD, amount = "120.5", every = 12)
        assertEquals(listOf("얼마를 내나요?", "한 번에 내는 금액", "USD 120.50"), abroad["amount"].words())
        assertEquals(null to "환율을 조회하지 않아요. 원화 합계와 나란히 표시해요.", abroad["amount"].run { reading to hint })
        assertEquals("매년", abroad["cycle"].answer)
        assertEquals("따로 내지 않음", expense(included = true)["cycle"].answer)
    }

    @Test
    fun datesFollowTheTrial() {
        val day = LocalDate.of(2027, 3, 5).toEpochDay()
        val yearly = expense(every = 12, next = day)["date"]
        assertEquals(listOf("결제일이 언제인가요?", "결제일", "2027년 3월 5일"), yearly.words())
        assertEquals("지난 결제일이나 다음 결제일을 고르세요.", yearly.hint)
        assertFalse(expense(every = 12)["date"].ready)
        val trial = expense(trial = true, next = today, trialDate = day)["date"]
        assertEquals(listOf("처음 결제되는 날이 언제인가요?", "첫 결제일", "2027년 3월 5일"), trial.words())
        assertEquals("가입 확인 메일이나 결제처의 구독 관리에서 볼 수 있어요.", trial.hint)
        assertTrue(trial.ready)
        val late = expense(trial = true, next = today)["date"]
        assertFalse(late.ready)
        assertEquals("체험이 끝나고 처음 결제되는 날은 내일 이후여야 해요.", late.problem)
    }

    @Test
    fun aSecondAccountNeedsAName() {
        val first = Expense("netflix", "넷플릭스", 17_000, 5)
        val alone = expense()["label"]
        assertEquals(listOf("어느 계정의 결제인가요?", "계정 이름", null), alone.words())
        assertEquals("부모님 계정" to "같은 서비스를 여러 계정으로 쓸 때 구별하는 이름이에요.", alone.run { placeholder to hint })
        assertTrue(alone.skips)
        // 적기 전에는 왜 필요한지만 알리고, 적은 이름이 틀렸을 때만 문제라고 한다.
        val blank = expense(expenses = listOf(first))["label"]
        assertFalse(blank.skips || blank.ready)
        assertEquals(null to "이미 등록한 서비스예요. 구분할 이름을 붙여 주세요.", blank.run { problem to hint })
        val named = first.copy(id = "netflix-2", label = "부모님")
        assertEquals("같은 이름의 정기지출이 있어요.", expense(label = "부모님", expenses = listOf(first, named))["label"].problem)
        assertTrue(expense(expenses = listOf(named))["label"].run { skips && ready && asked })
        assertEquals("동생", expense(label = " 동생 ", expenses = listOf(first))["label"].answer)
    }

    @Test
    fun theLastQuestionOffersWhatIsLeft() {
        assertEquals("더 챙길 게 있나요?", expense()["extras"].ask)
        assertEquals("무료 체험 중인가요?", expense(alarms = false)["extras"].ask)
        assertEquals("결제일에 알려드릴까요?", expense("mobile")["extras"].ask)
        // 하나라도 켜면 건너뛰지 않고 다음으로 간다.
        assertEquals(listOf(true to null, false to "다음", false to "다음"),
            listOf(expense(), expense(trial = true), expense(remind = true)).map { it["extras"].run { skips to action } })
        assertEquals(SwitchText("무료 체험 중", "체험이 끝날 때까지 합계에 넣지 않고, 결제되기 전에 알려드려요."), expense()["trial"].row)
        assertEquals(SwitchText("매월 결제일 알림", "결제 예정일 오전 9시 무렵에 알려드려요."), expense(remind = true)["alarm"].row)
        assertEquals(SwitchText("결제 전 알림", "결제 일주일 전과 결제일 오전 9시 무렵에 알려드려요."), expense(every = 12)["alarm"].row)
        assertEquals("전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요.", expense(remind = true, reminders = false)["alarm"].row?.note)
        assertEquals("결제 예정일 오전 9시 무렵에 알려드려요.", expense(reminders = false)["alarm"].row?.note)
    }

    @Test
    fun billsAreGuessedFromTheName() {
        fun input(name: String, fixed: Boolean, service: String = CUSTOM_SERVICE) =
            ExpenseInput(service, name, "", fixed, Currency.KRW, "", "", 1, false, false, null, null, null, emptyList(), today)
        assertEquals(listOf(true, true, true, true, false), listOf("통신비", "전기요금", "보험료", "대출 이자", "동네 헬스장").map { input(it, false).seemsBill })
        assertEquals("관리비", input("관리비", true).housing)
        assertNull(input("관리비", false).housing)
        assertNull(input("동네 헬스장", true).housing)
        // 월세를 골랐다가 구독으로 바꾸면 이름이 초안에 남아 있다.
        assertNull(input("월세", true, "netflix").housing)
    }

    @Test
    fun servicesAreListedByKind() {
        fun shown(list: ServiceList) = list.sections.associate { it.title to it.tiles.map { tile -> listOfNotNull(tile.name, tile.note).joinToString(" ") } }
        val rent = Expense("custom-1", "월세", 500_000, 1, fixed = true, service = CUSTOM_SERVICE)
        val paused = Expense("mobile", "통신비", 50_000, 1, fixed = true, excludedFrom = month)
        val later = Expense("power", "전기요금", 30_000, 1, fixed = true, excludedFrom = month.plusMonths(1))
        val netflix = Expense("netflix", "넷플릭스", 17_000, 5)
        val old = netflix.copy(id = "netflix-3", label = "동생", excludedFrom = month)
        val all = serviceList(" ", listOf(rent, paused, later, netflix, netflix.copy(id = "netflix-2", label = "부모님"), old), month)
        assertEquals(listOf("구독", "고정비"), all.sections.map { it.title })
        assertEquals("직접 입력", all.custom)
        assertTrue("넷플릭스 2개 등록됨" in shown(all).getValue("구독"))
        assertEquals(listOf("전기요금 1개 등록됨", "보험료", "월세 등록됨", "관리비"), shown(all)["고정비"])
        assertEquals(listOf(listOf(old), listOf(paused)), all.sections.map { it.excluded })
        assertEquals(listOf(CUSTOM_SERVICE to true, CUSTOM_SERVICE to true), all.sections.last().tiles.takeLast(2).map { it.service to it.housing })
        assertEquals(mapOf("고정비" to listOf("월세")), shown(serviceList("월세", emptyList(), month)))
        val none = serviceList(" 동네 헬스장 ", emptyList(), month)
        assertTrue(none.none)
        assertEquals("동네 헬스장" to "‘동네 헬스장’ 직접 입력", none.typed to none.custom)
    }

    @Test
    fun anAssetAsksForItsMaturityOnlyWhenItHasOne() {
        assertEquals("kind amount name maturity", asset(AssetKind.DEPOSIT).order())
        assertEquals("kind amount name maturity alarm-", asset(AssetKind.LOAN, maturity = today + 30).order())
        assertEquals("kind amount name maturity", asset(AssetKind.LOAN, maturity = today + 30, alarms = false).order())
        for (kind in AssetKind.entries.filterNot { it.matures }) assertEquals("kind amount name", asset(kind).order())

        assertEquals(listOf("무엇을 적을까요?", "종류", "예금"), asset(AssetKind.DEPOSIT)["kind"].words())
        assertEquals("deposit", asset(AssetKind.DEPOSIT)["kind"].mark)
        val end = LocalDate.of(2027, 6, 29).toEpochDay()
        val deposit = asset(AssetKind.DEPOSIT, maturity = end)["maturity"]
        assertEquals(listOf("만기가 언제인가요?", "만기일", "2027년 6월 29일"), deposit.words())
        assertEquals("만기 뒤에는 이자가 줄 수 있어 미리 알려요.", deposit.hint)
        val loan = asset(AssetKind.LOAN)["maturity"]
        assertEquals(listOf("언제까지 갚나요?", "만기일", null), loan.words())
        assertEquals("연장이나 상환을 준비할 수 있게 알려드려요.", loan.hint)
        assertTrue(loan.skips && !loan.ready)
        assertEquals(SwitchText("만기 알림", "일주일 전과 만기일 오전 9시 무렵에 알려드려요."), asset(AssetKind.LOAN, maturity = end)["alarm"].row)
        assertEquals("전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요.", asset(AssetKind.LOAN, maturity = end, remind = true, reminders = false)["alarm"].row?.note)
        assertEquals("일주일 전과 만기일 오전 9시 무렵에 알려드려요.", asset(AssetKind.LOAN, maturity = end, reminders = false)["alarm"].row?.note)
        // 적겠다고 켜지 않은 만기일은 없는 것이다.
        val off = HoldingInput(AssetKind.DEPOSIT, "", "", false, end, null, emptyList()).questions(true, true, true)
        assertEquals("kind amount name maturity", off.order())
        assertNull(off["maturity"].answer)
    }

    @Test
    fun assetAmountsAreAskedInTheWordsOfTheKind() {
        assertEquals(listOf("얼마가 들어 있나요?" to "잔액", "얼마가 들어 있나요?" to "잔액", "얼마가 들어 있나요?" to "잔액", "지금 얼마가 됐나요?" to "평가액",
            "얼마가 들어 있나요?" to "잔액", "지금 얼마인가요?" to "잔액", "얼마가 남았나요?" to "남은 대출금"),
            AssetKind.entries.map { kind -> asset(kind)["amount"].run { ask to name } })
        val new = asset(AssetKind.CASH, amount = "3000000")["amount"]
        assertEquals(listOf("3,000,000원", null, "300만 원", "금융사 앱에서 본 금액을 원화로 적어 주세요."), new.run { listOf(answer, problem, reading, hint) })
        assertEquals("1원부터 1조 원 미만까지 숫자로 적어 주세요.", asset(AssetKind.CASH, amount = "0")["amount"].problem)

        val old = Holding("h", AssetKind.CASH, "지갑", mapOf(month to 2_500_000), today)
        fun reading(amount: String) = asset(AssetKind.CASH, "지갑", amount, existing = old)["amount"].reading
        assertEquals("300만 원 · 적어 둔 금액보다 +500,000원", reading("3000000"))
        assertEquals("250만 원", reading("2500000"))
        assertEquals("적어 둔 금액보다 −2,491,000원", reading("9000"))
        assertNull(reading(""))
        val emptied = asset(AssetKind.CASH, "지갑", "0", existing = old)["amount"]
        assertTrue(emptied.ready)
        assertEquals(null to "정리한 항목으로 옮기고 지난 기록은 남겨요.", emptied.run { reading to hint })
    }

    /** 이름을 비우면 종류의 이름이 된다. 그 이름이 이미 있으면 꼭 적어야 한다. */
    @Test
    fun anAssetCanBeCalledByItsKindOnce() {
        val first = asset(AssetKind.DEPOSIT)["name"]
        assertEquals(listOf("어떤 이름으로 부를까요?", "이름", "예금"), first.words())
        assertEquals("예금" to "예: 청년 적금, 비상금. 계좌번호는 적지 마세요.", first.run { placeholder to hint })
        assertTrue(first.skips && first.ready)
        val old = Holding("h", AssetKind.DEPOSIT, "예금", mapOf(month to 1_000), today)
        val second = asset(AssetKind.DEPOSIT, holdings = listOf(old))["name"]
        assertFalse(second.skips || second.ready)
        assertNull(second.answer)
        assertEquals("같은 이름의 자산이 있어요. 구분할 이름을 적어 주세요.", second.problem)
        assertTrue(asset(AssetKind.DEPOSIT, existing = old)["name"].run { skips && ready })
        val renamed = asset(AssetKind.DEPOSIT, " 비상금 ", holdings = listOf(old))["name"]
        assertEquals("비상금" to false, renamed.run { answer to skips })
    }

    @Test
    fun aBankPlanChecksTheMonthBeforeAskingAboutAlarms() {
        assertEquals("kind amount day label checked- askAlarm+ alarm-", bank(BankKind.SALARY).order())
        assertEquals("kind amount day label checked-", bank(BankKind.SALARY, alarms = false).order())
        val inward = "얼마가 들어오나요?"; val saving = "얼마를 넣나요?"; val outward = "얼마가 나가나요?"
        assertEquals(listOf(inward, saving, saving, outward, inward, outward), BankKind.entries.map { bank(it)["amount"].ask })

        val pay = bank(BankKind.SALARY, amount = "3000000", day = "25")
        assertEquals(listOf("무엇을 적을까요?", "종류", "월급"), pay["kind"].words())
        assertEquals("income", pay["kind"].mark)
        assertEquals(listOf(inward, "금액", "3,000,000원"), pay["amount"].words())
        assertEquals("300만 원" to "매월 오가는 금액을 적어 주세요.", pay["amount"].run { reading to hint })
        assertEquals(listOf("매월 며칠인가요?", "날짜", "매월 25일"), pay["day"].words())
        assertEquals(listOf("어떤 이름으로 부를까요?", "이름", "월급"), pay["label"].words())
        assertEquals(listOf("월급", "계좌번호나 실명은 입력하지 마세요.", null), pay["label"].run { listOf(placeholder, hint, problem) })
        assertEquals("회사" to true, bank(BankKind.SALARY, " 회사 ")["label"].run { answer to skips })
        assertFalse(bank(BankKind.SALARY, "110-123-456789")["label"].ready || bank(BankKind.SALARY)["amount"].ready || bank(BankKind.SALARY)["day"].ready)
        assertEquals("1원부터 9,999,999,999원까지 숫자로 입력하세요.", bank(BankKind.SALARY, amount = "0")["amount"].problem)

        assertEquals(SwitchText("이번 달 확인 완료", "직접 확인하면 이번 달 알림은 건너뛰어요."), pay["checked"].row)
        assertEquals(listOf("예정일에 알려드릴까요?", "알림 받기", "예정일 오전 9시 무렵에 알려드려요."), pay["askAlarm"].run { listOf(ask, action, hint) })
        assertEquals("전체 알림이 꺼져 있어요. 받으려면 내 정보에서 결제 알림도 켜세요.", bank(BankKind.CMA, reminders = false)["askAlarm"].hint)
        assertEquals(SwitchText("매월 일정 알림", "예정일 오전 9시 무렵에 알려드려요."), bank(BankKind.CMA, reminders = false)["alarm"].row)
        assertEquals("내 정보에서 결제 알림을 켜세요.", bank(BankKind.CMA, remind = true, reminders = false)["alarm"].row?.note)
    }

    @Test
    fun chipsFitTheKind() {
        fun labels(kind: AssetKind) = kind.chips.map { it.label } to kind.maturityChips.map { it.label }
        assertEquals(listOf("+10만", "+100만", "+1,000만") to listOf("+1개월", "+6개월", "+1년"), labels(AssetKind.DEPOSIT))
        assertEquals(listOf("+1만", "+10만", "+100만"), labels(AssetKind.CASH).first)
        assertEquals(listOf("+100만", "+1,000만", "+1억") to listOf("+1년", "+5년", "+10년"), labels(AssetKind.LOAN))
        assertEquals(listOf("+1만", "+10만", "+100만"), BANK_CHIPS.map { it.label })
    }

    /** 받침이 있는 이름에도 없는 이름에도 맞게 조사를 붙이지 않는다. */
    @Test
    fun savingIsToldWithTheName() {
        assertEquals(listOf("넷플릭스 · 부모님 지출을 저장했어요.", "월세 지출을 수정했어요.", "월세 일정을 다시 포함했어요.", "월세 지출을 삭제했어요."),
            listOf(savedExpense("넷플릭스 · 부모님", true, false), savedExpense("월세", false, false), savedExpense("월세", false, true), removedExpense("월세")))
        assertEquals(listOf("비상금, 자산에 적었어요.", "비상금 금액을 저장했어요.", "비상금 자산을 삭제했어요."),
            listOf(savedAsset("비상금", true), savedAsset("비상금", false), removedAsset("비상금")))
        assertEquals(listOf("월급 일정을 저장했어요.", "월급 일정을 수정했어요.", "월급 일정을 삭제했어요."),
            listOf(savedPlan("월급", true), savedPlan("월급", false), removedPlan("월급")))
        assertEquals(listOf("정기지출 변경 되돌리기", "자산 변경 되돌리기", "입출금 변경 되돌리기"), listOf(EXPENSE_UNDONE, ASSET_UNDONE, PLAN_UNDONE))
    }
}
