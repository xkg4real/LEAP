package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.CustomSpace
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.Ledger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 목표, 점검, 맞춤 공간, 해지 신청, 백업을 하나씩 묻는 차례와 글. 두 앱이 이 글을 그대로 보여 준다. */
class PlanQuestionsTest {
    private val today = LocalDate.of(2026, 12, 20)
    private val now = today.toEpochDay()
    private val month = YearMonth.from(today)
    private val savings = BankPlan("a", BankKind.SAVINGS, "휴가 적금", 500_000, 5)
    private val cma = BankPlan("b", BankKind.CMA, "생활비 통장", 300_000, 14)
    private val salary = BankPlan("c", BankKind.SALARY, "월급", 3_000_000, 25)
    private val plans = listOf(salary, savings, cma)

    /** 한 줄에 "열쇠 | 묻는 말 | 이름 | 답 | 단추". 아직 답할 수 없으면 앞에 !, 건너뛸 수 있으면 ?가 붙는다. */
    private fun List<FormQuestion>.lines() = filter { it.asked }.map {
        listOf((if (it.skips) "?" else if (it.ready) "" else "!") + it.key, it.ask, it.name, it.answer, it.action).joinToString(" | ")
    }
    private fun List<FormQuestion>.under(key: String) = first { it.key == key }.let { it.problem ?: it.reading ?: it.hint }
    /** 나타나면 자판이 올라오는 질문. */
    private fun List<FormQuestion>.typed() = filter { it.typing }.map { it.key }
    private fun List<FormQuestion>.switches() = filter { it.row != null }.map { it.key to it.row }

    private fun goal(
        kind: GoalKind = GoalKind.COMBINED, title: String = "", amount: String = "", months: String = "12", existing: Goal? = null,
        plans: List<BankPlan> = this.plans, picked: Set<String> = emptySet(), fromPlan: Boolean = false,
    ) = GoalInput(kind, title, amount, months, existing, month).questions(plans, picked, fromPlan)

    @Test
    fun aGoalAsksItsKindFirstAndItsNameLast() {
        assertEquals(listOf(
            "kind | 어떤 목표를 세울까요? | 종류 | 통합 저축 | null",
            "!amount | 얼마를 모을까요? | 목표 금액 | null | 다음",
            "months | 언제까지 모을까요? | 기간 | 2027년 11월 말까지 | 다음",
            "?plans | 어떤 일정으로 모으나요? | 연결할 일정 | null | 다음",
            "!title | 목표에 이름을 붙여 주세요 | 이름 | null | 다음",
        ), goal().lines())
        val filled = goal(title = " 여행 ", amount = "1200000", picked = setOf("a", "b", "c"))
        // 종류가 받아들이지 않는 월급은 세지 않는다.
        assertEquals(listOf("통합 저축", "1,200,000원", "2027년 11월 말까지", "휴가 적금 외 1건", "여행"), filled.map { it.answer })
        assertEquals("together", filled.first().mark)
        assertTrue(filled.all { it.ready && it.listed })
        assertEquals(listOf("amount", "months", "title"), filled.typed())
        assertEquals("120만 원", filled.under("amount"))
        assertEquals("2027년 11월 말까지", filled.under("months"))
        assertEquals("직접 확인한 일정만 매월 한 번 반영해요. 같은 이체는 한쪽만 연결하세요. 지난달까지의 확인액은 유지돼요.", filled.under("plans"))
        assertEquals("24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요." to "여행 자금", filled.last().hint to filled.last().placeholder)
        // 연결할 일정이 없으면 묻지 않는다.
        assertEquals(listOf("kind", "amount", "months", "title"), goal(plans = listOf(salary)).map { it.key })
        assertEquals("휴가 적금", goal(GoalKind.SAVINGS, picked = setOf("a", "b")).first { it.key == "plans" }.answer)
    }

    @Test
    fun capsAskOnlyForTheLimit() {
        assertEquals(listOf(
            "kind | 어떤 목표를 세울까요? | 종류 | 정기지출 상한 | null",
            "amount | 한 달에 얼마까지 쓸까요? | 매월 상한 | 300,000원 | 다음",
            "!title | 목표에 이름을 붙여 주세요 | 이름 | null | 다음",
        ), goal(GoalKind.EXPENSE_CAP, amount = "300000").lines())
        assertEquals(listOf(
            "kind | 어떤 목표를 세울까요? | 종류 | 구독 개수 상한 | null",
            "amount | 구독을 몇 개까지 둘까요? | 매월 상한 | 3개 | 다음",
            "title | 목표에 이름을 붙여 주세요 | 이름 | 구독 정리 | 다음",
        ), goal(GoalKind.SUBSCRIPTION_CAP, "구독 정리", "3").lines())
        assertEquals("매달 등록된 구독료와 고정비 합계를 기준으로 비교해요.", goal(GoalKind.EXPENSE_CAP).under("amount"))
        assertEquals("매달 등록된 구독 수를 기준으로 비교해요.", goal(GoalKind.SUBSCRIPTION_CAP, amount = "3").under("amount"))
        assertEquals("이번 달 지출 관리", goal(GoalKind.EXPENSE_CAP).last().placeholder)
    }

    @Test
    fun aGoalExplainsWhatIsWrong() {
        assertEquals("이미 모은 돈까지 더한 전체 금액을 적어 주세요.", goal().under("amount"))
        assertEquals("자금 계획의 적금과 CMA 일정을 미리 선택했어요. 생활비를 빼기 전 금액은 목표로 잡지 않아요.", goal(fromPlan = true).under("amount"))
        assertEquals("1~999,999,999,999원으로 입력하세요.", goal(amount = "0").under("amount"))
        assertEquals("1~99개로 입력하세요.", goal(GoalKind.SUBSCRIPTION_CAP, amount = "100").under("amount"))
        assertEquals("1~120개월로 입력하세요.", goal(months = "").under("months"))
        assertEquals("번호와 이메일을 빼고 입력하세요.", goal(title = "a@b.com").under("title"))
        assertEquals(listOf("!amount", "!months", "?plans", "!title"),
            goal(amount = "0", months = "0", title = "a@b.com").lines().drop(1).map { it.substringBefore(' ') })
        // 종류는 만들 때만 정한다.
        val old = Goal("g", "여행", GoalKind.CMA, 100, month, month.plusMonths(2), setOf("b"))
        assertEquals(listOf("amount", "months", "plans", "title"), goal(GoalKind.CMA, "여행", "100", "3", old, picked = setOf("b")).map { it.key })
    }

    @Test
    fun changingTheKindKeepsOnlyWhatStillFits() {
        val all = setOf("a", "b", "gone")
        assertEquals(listOf(setOf("a", "b"), setOf("a"), setOf("b"), emptySet(), emptySet()), GoalKind.entries.map { GoalQuestions.keep(it, all, plans) })
        // 고르지 않았던 일정이 따라 들어오지 않는다.
        assertEquals(setOf("b"), GoalQuestions.keep(GoalKind.COMBINED, setOf("b"), plans))
        assertTrue(GoalQuestions.keepsAmount(GoalKind.CMA, GoalKind.EXPENSE_CAP))
        assertFalse(GoalQuestions.keepsAmount(GoalKind.SUBSCRIPTION_CAP, GoalKind.CMA) || GoalQuestions.keepsAmount(GoalKind.CMA, GoalKind.SUBSCRIPTION_CAP))
        assertEquals(listOf("원", "개"), listOf(GoalKind.EXPENSE_CAP, GoalKind.SUBSCRIPTION_CAP).map(GoalQuestions::unit))
    }

    @Test
    fun goalButtonsAddAndName() {
        fun List<AmountChip>.words() = map { listOf(it.label, it.spoken, it.size) }
        assertEquals(listOf(listOf("+10만", "10만 원 더하기", 100_000L), listOf("+100만", "100만 원 더하기", 1_000_000L),
            listOf("+1,000만", "1,000만 원 더하기", 10_000_000L)), GoalQuestions.chips(GoalKind.CMA).words())
        assertEquals(listOf("+1만", "+5만", "+10만"), GoalQuestions.chips(GoalKind.EXPENSE_CAP).map { it.label })
        assertEquals(emptyList(), GoalQuestions.chips(GoalKind.SUBSCRIPTION_CAP))
        assertEquals(listOf(listOf("+1개월", "1개월 더하기", 1L), listOf("+6개월", "6개월 더하기", 6L), listOf("+1년", "1년 더하기", 12L)),
            GoalQuestions.monthChips.words())
        assertEquals(listOf("18", "6", "999"), listOf("12", "", "998").map { GoalQuestions.monthsAdded(it, 6) })
        assertEquals(listOf("여행 자금", "비상금", "내 집 마련"), GoalQuestions.names(GoalKind.SAVINGS))
        assertEquals(listOf("지출 줄이기", "구독 정리"), GoalQuestions.names(GoalKind.SUBSCRIPTION_CAP))
    }

    @Test
    fun aCheckAsksTheNameTheDayAndWhetherToRepeat() {
        val due = LocalDate.of(2027, 1, 31).toEpochDay()
        fun ask(
            title: String = "", day: Long = due, monthly: Boolean = false, alarms: Boolean = true, remind: Boolean = false, reminders: Boolean = true,
            space: String? = null, existing: CheckTask? = null,
        ) = TaskInput(title, day, monthly, existing, now).questions(alarms, remind, reminders, space)
        assertEquals(listOf(
            "!title | 무엇을 점검할까요? | 이름 | null | 다음",
            "due | 언제 확인할까요? | 다음 점검일 | 2027년 1월 31일 | 다음",
            "monthly | 매월 반복할까요? | 반복 | 한 번만 | null",
            "?askAlarm | 점검일에 알려드릴까요? | 알림 | null | 알림 받기",
        ), ask().lines())
        assertEquals(listOf("title"), ask().typed())
        val note = "점검일 오전 9시 무렵에 알려드려요."
        assertEquals("실명이나 계좌번호를 빼고 32자 이내로 입력하세요." to "카드 명세서 확인", ask().first().hint to ask().first().placeholder)
        assertEquals("정한 날에 ‘오늘’에서 확인해요. 결제나 이체는 실행하지 않아요.", ask().under("due"))
        assertEquals(note, ask().under("askAlarm"))
        assertEquals("전체 알림이 꺼져 있어요. 받으려면 내 정보에서 결제 알림도 켜세요.", ask(reminders = false).under("askAlarm"))
        assertEquals("오늘 이후, 마지막 점검보다 늦은 날짜를 선택하세요.", ask(day = now - 1).under("due"))
        assertFalse(ask(day = now - 1).first { it.key == "due" }.ready)
        assertEquals("번호와 이메일을 빼고 이름을 입력해 주세요.", ask("a@b.com").under("title"))
        assertEquals(listOf("카드 명세서", "12월 25일", "매월"), ask(" 카드 명세서 ", LocalDate.of(2026, 12, 25).toEpochDay(), true).take(3).map { it.answer })

        // 스위치가 대신하는 질문은 확인 화면에 줄로 나오지 않는다.
        assertEquals(listOf("monthly", "askAlarm"), ask().filterNot { it.listed }.map { it.key })
        assertEquals(listOf("repeat" to SwitchText("매월 반복", "선택한 날짜에 한 번만 확인해요."), "alarm" to SwitchText("점검 알림", note)), ask().switches())
        // 이 점검의 알림을 켜지 않았으면 전체 알림이 꺼져 있어도 탓하지 않는다.
        assertEquals(ask().switches(), ask(reminders = false).switches())
        assertEquals(listOf(
            "repeat" to SwitchText("매월 반복", "매월 31일에 확인해요. 해당 날짜가 없으면 말일로 조정해요."),
            "alarm" to SwitchText("점검 알림", "내 정보에서 결제 알림을 켜세요."),
            "plan" to SwitchText("자금 계획도 공간에 보관", "보관할 공간 · 가족 여행"),
        ), ask(monthly = true, remind = true, reminders = false, space = "가족 여행").switches())
        // 예시에서는 알림을 묻지 않는다.
        assertEquals(listOf("title", "due", "monthly", "repeat"), ask(alarms = false).map { it.key })
        // 이미 지난 점검은 날짜를 그대로 두고 고칠 수 있다.
        assertTrue(ask("점검", now - 1, existing = CheckTask("t", "점검", now - 1)).all { it.ready })
    }

    private val trip = Goal("g", "여행", GoalKind.SAVINGS, 100, month)
    private val home = trip.copy("h", "이사")
    private val kept = CustomSpace("s", "가족 여행")
    private val book = Ledger(emptyList(), emptyList(), plans, listOf(trip, home), spaces = listOf(kept))

    @Test
    fun aSpaceAsksOnlyWhatCanBeGathered() {
        fun ask(title: String, goals: Set<String> = emptySet(), linked: Set<String> = emptySet(), book: Ledger = this.book) =
            SpaceInput(title, null, book).questions(goals, linked)
        assertEquals(listOf(
            "!title | 공간에 이름을 붙여 주세요 | 공간 이름 | null | 다음",
            "?goals | 어떤 목표를 모아 볼까요? | 목표 | null | 다음",
            "?plans | 어떤 일정을 모아 볼까요? | 입출금 일정 | null | 다음",
        ), ask("").lines())
        assertEquals(listOf("title"), ask("").typed())
        // 목표에 연결한 일정은 "건", 공간에 모은 항목은 "개"로 센다.
        assertEquals(listOf("이사 준비", "여행 외 1개", "생활비 통장"), ask(" 이사 준비 ", setOf("h", "g"), setOf("b")).map { it.answer })
        val first = ask("").first()
        assertEquals("24자 이내로 입력하세요. 실명과 계좌번호는 빼 주세요." to "가족 여행", first.hint to first.placeholder)
        assertEquals("이미 사용 중인 공간 이름이에요.", ask("가족 여행").under("title"))
        assertFalse(ask("가족 여행").first().ready)
        for (key in listOf("goals", "plans"))
            assertEquals("같은 항목을 여러 공간에 표시할 수 있어요. 연결을 바꿔도 원래 금액과 기록은 유지돼요.", ask("").under(key))
        assertEquals(listOf("title"), ask("", book = Ledger(emptyList(), emptyList())).map { it.key })
    }

    @Test
    fun aPlanIsKeptInAChosenOrNewSpace() {
        fun ask(title: String, into: CustomSpace? = null, fixed: Boolean = false, book: Ledger = this.book) = SpaceInput(title, null, book).planQuestions(into, fixed)
        assertEquals(listOf(
            "space | 어느 공간에 저장할까요? | 저장할 공간 | 새 공간 | null",
            "!title | 새 공간에 이름을 붙여 주세요 | 공간 이름 | null | 다음",
        ), ask("").lines())
        assertEquals("space", ask("").first().mark)
        assertEquals(listOf("space | 어느 공간에 저장할까요? | 저장할 공간 | 가족 여행 | null"), ask("", kept).lines())
        assertEquals(emptyList(), ask("", kept, fixed = true))
        assertEquals(listOf("title | 새 공간에 이름을 붙여 주세요 | 공간 이름 | 여행 | 다음"), ask("여행", book = Ledger(emptyList(), emptyList())).lines())
    }

    @Test
    fun aCancellationAsksBothDaysAndTheAlarmEvenInTheExample() {
        fun ask(requested: Long = now, due: Long? = null, demo: Boolean = false, remind: Boolean = false, reminders: Boolean = true) =
            FollowUpInput("netflix", BillingChannel.WEB, requested, due, now).questions(demo, remind, reminders)
        assertEquals(listOf(
            "requested | 언제 해지를 신청했나요? | 해지 신청일 | 2026년 12월 20일 | 다음",
            "!due | 다음 결제 예정일이 언제인가요? | 다음 결제 예정일 | null | null",
            "?askAlarm | 결제일에 알려드릴까요? | 알림 | null | 알림 받기",
        ), ask().lines())
        assertEquals(listOf("오늘 · 2026년 12월 20일", "체험 기준일 · 2026년 12월 20일"), listOf(false, true).map { ask(demo = it).under("requested") })
        assertEquals("해지 전에 예정돼 있던 다음 결제일을 선택해 주세요. 지난 날짜도 선택할 수 있어요.", ask().under("due"))
        assertEquals("2027년 1월 5일", ask(due = LocalDate.of(2027, 1, 5).toEpochDay())[1].answer)
        // 잘못한 칸만 그 까닭을 말하고 그 칸에서만 멈춘다.
        val late = ask(now + 1, now)
        assertEquals("신청일은 오늘까지 선택할 수 있어요.", late.under("requested"))
        assertNull(late[1].problem)
        assertEquals(listOf(false, true), late.take(2).map { it.ready })
        val early = ask(due = now - 1)
        assertEquals("결제 예정일은 신청일과 같거나 늦어야 해요.", early.under("due"))
        assertEquals(listOf(true, false), early.take(2).map { it.ready })

        val note = "확인일 오전 9시 무렵에 한 번 알려드려요. 기기 상태에 따라 늦어질 수 있어요."
        assertEquals(note, ask().under("askAlarm"))
        for (on in listOf(true, false)) assertEquals(listOf("alarm" to SwitchText("결제일 알림", note)), ask(reminders = on).switches())
        assertEquals("체험용 설정으로 실제 알림은 울리지 않아요.", ask(demo = true).switches().single().second?.note)
        assertEquals("전체 알림이 꺼져 있어요. 내 정보에서 결제 알림을 켜세요.", ask(remind = true, reminders = false).switches().single().second?.note)
    }

    @Test
    fun aBackupNeverShowsThePassword() {
        assertEquals(listOf(
            "!password | 파일을 열 비밀번호를 정해 주세요 | 비밀번호 | null | 다음",
            "!again | 비밀번호를\n한 번 더 적어 주세요 | 한 번 더 | null | 다음",
        ), backupQuestions(8, chosen = false, matches = false, differs = false).lines())
        val (password, again) = backupQuestions(8, chosen = true, matches = true, differs = false)
        assertEquals("정했어요" to null, password.answer to again.answer)
        assertTrue(password.ready && again.ready && password.listed && !again.listed)
        assertEquals("8자 이상이에요. 잊으면 아무도 되찾아 줄 수 없으니 따로 적어 두세요." to "8자 이상", password.hint to password.placeholder)
        assertEquals("잘못 적은 채로 잠그지 않게 확인해요." to "같은 비밀번호", again.hint to again.placeholder)
        assertEquals(listOf("password", "again"), listOf(password, again).typed())
        assertEquals("앞에 적은 비밀번호와 달라요.", backupQuestions(8, chosen = true, matches = false, differs = true).under("again"))
        // 아직 덜 적었을 뿐이면 틀렸다고 하지 않는다.
        assertNull(backupQuestions(8, chosen = true, matches = false, differs = false).last().problem)
    }

    @Test
    fun savingAndRemovingAreTold() {
        assertEquals(listOf("목표를 만들었어요.", "목표를 수정했어요.", "목표를 삭제했어요."), listOf(GoalQuestions.saved(true), GoalQuestions.saved(false), GoalQuestions.REMOVED))
        assertEquals(listOf("12월 25일 점검을 저장했어요.", "점검 일정을 저장하고 계획을 보관했어요."), listOf(false, true).map { TaskQuestions.saved(now + 5, now, it) })
        assertEquals(listOf("점검을 취소했어요.", "점검 기록을 삭제했어요."), listOf(false, true).map(TaskQuestions::removed))
        assertEquals(listOf("공간을 만들었어요.", "공간을 수정했어요.", "자금 계획을 저장했어요."),
            listOf(SpaceQuestions.saved(true), SpaceQuestions.saved(false), SpaceQuestions.PLAN_SAVED))
        assertEquals(listOf("해지 신청을 기록했어요.", "확인 일정을 수정했어요.", "기록을 삭제했어요."),
            listOf(FollowUpQuestions.saved(true), FollowUpQuestions.saved(false), FollowUpQuestions.REMOVED))
    }

    @Test
    fun fieldsRefuseWhatDoesNotFit() {
        assertEquals(listOf(24, 32, 12, 3), EntryLimits.run { listOf(NAME, TASK, AMOUNT, MONTHS) })
        assertTrue(acceptsName("가".repeat(EntryLimits.NAME), EntryLimits.NAME))
        assertFalse(acceptsName("가".repeat(EntryLimits.TASK + 1), EntryLimits.TASK) || acceptsName("여행\n", EntryLimits.NAME))
        assertTrue(acceptsDigits("999999999999", EntryLimits.AMOUNT) && acceptsDigits("", EntryLimits.MONTHS))
        assertFalse(acceptsDigits("1000", EntryLimits.MONTHS) || acceptsDigits("1.5", EntryLimits.AMOUNT) || acceptsDigits("１", EntryLimits.AMOUNT))
        assertNull(firstOf(emptyList(), "개"))
    }
}
