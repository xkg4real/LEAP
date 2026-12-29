package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Outcome

/** 실제 기록 없이 둘러보는 예시. [detected]는 결제 알림을 읽는 기능이 있어야 볼 수 있는 예시다. */
enum class Scenario(val label: String, val detail: String, val detected: Boolean = false) {
    FIRST("처음 사용", "빈 화면에서 직접 구독을 기록해 봐요."),
    NORMAL("일반 사용", "이번 달 지출과 다음 결제일을 살펴봐요."),
    CHARGED("재결제 발생", "해지 후 결제된 건의 문의 초안을 확인해요."),
    DISCOVERY("새로 찾은 구독", "알림에서 찾은 구독을 추적할지 정해요.", detected = true),
    DETECTION("결제 감지 체험", "예시 알림으로 정기결제, 인상, 중복, 재청구와 AI 절약 제안을 살펴봐요.", detected = true),
    BANK("입출금 체험", "은행 알림에서 월급, 적금 납입과 CMA 이체 일정을 찾아 등록해 봐요.", detected = true),
    TRIP("가족 여행 자금 계획", "월급에서 남는 돈을 계산하고 여행 목표에 다음 점검을 예약해 봐요."),
}

/** 두 앱이 함께 쓰는 합성 기록. 같은 예시는 어느 날 열어도 똑같고, 실제 결제나 설정은 읽지 않는다. */
object Examples {
    val today = LocalDate.of(2026, 12, 20).toEpochDay()
    private val tracked = listOf(
        Expense("mobile", "통신비", 24_000, 5, fixed = true, previous = 26_000),
        Expense("youtube", "YouTube Premium", 18_000, 8),
        Expense("insurance", "보험료", 15_000, 14, fixed = true),
        Expense("power", "전기요금", 30_000, 22, fixed = true, previous = 24_000, autoDebit = Bank.HANA),
        Expense("claude", "Claude", 9_000, 25),
    )
    /** 새로 찾은 구독 예시에서 찾은 구독. */
    val candidate = Expense("spotify", "Spotify Premium", 10_900, 15)
    private val chat = FollowUp("review-chatgpt", "chatgpt", BillingChannel.GOOGLE_PLAY, today - 5, today, true)
    private val netflix = FollowUp("review-netflix", "netflix", BillingChannel.WEB, today - 7, today - 1, true)

    private val month = YearMonth.from(LocalDate.ofEpochDay(today))
    private val tripPlans = listOf(
        BankPlan("salary", BankKind.SALARY, "월급", 3_000_000, 10, checkedMonth = month.toString()),
        BankPlan("savings", BankKind.SAVINGS, "여행 적금", 500_000, 14, checkedMonth = month.toString()),
        BankPlan("cma", BankKind.CMA, "CMA 이체", 300_000, 16, checkedMonth = month.toString()),
    )
    private val trip = Goal("trip", "가족 여행", GoalKind.COMBINED, 1_250_000,
        month, month.plusMonths(3), setOf("savings", "cma")).reconcile(month, tripPlans)

    private fun months(vararg amounts: Long) =
        amounts.reversed().mapIndexed { back, amount -> month.minusMonths(back.toLong()) to amount }.toMap()
    private val holdings = listOf(
        Holding("deposit", AssetKind.DEPOSIT, "정기예금", months(5_000_000, 5_000_000, 5_000_000, 5_000_000, 5_000_000, 5_000_000), today - 1,
            LocalDate.of(2027, 1, 15).toEpochDay()),
        Holding("fund", AssetKind.SAVINGS, "여행 적금", months(500_000, 1_000_000, 1_500_000, 2_000_000, 2_500_000, 3_000_000), today - 1,
            LocalDate.of(2027, 6, 30).toEpochDay()),
        Holding("wallet", AssetKind.CMA, "비상금 CMA", months(1_400_000, 1_700_000, 2_000_000, 1_600_000, 1_900_000, 2_200_000), today - 1),
        Holding("loan", AssetKind.LOAN, "학자금 대출", months(3_000_000, 2_800_000, 2_600_000, 2_400_000, 2_200_000, 2_000_000), today - 1),
    )

    fun ledger(scenario: Scenario) = Ledger(
        records = when (scenario) {
            Scenario.FIRST, Scenario.BANK, Scenario.TRIP -> emptyList()
            Scenario.NORMAL -> listOf(chat.copy(dueDay = today + 7))
            Scenario.CHARGED -> listOf(chat.recordResult(Outcome.CHARGED, today), netflix.copy(dueDay = today + 4))
            Scenario.DISCOVERY -> listOf(chat, netflix)
            Scenario.DETECTION -> listOf(chat)
        },
        expenses = if (scenario == Scenario.FIRST) emptyList() else tracked,
        bankPlans = if (scenario == Scenario.TRIP) tripPlans else emptyList(),
        goals = if (scenario == Scenario.TRIP) listOf(trip) else emptyList(),
        holdings = if (scenario == Scenario.TRIP) holdings else emptyList(),
    )
}
