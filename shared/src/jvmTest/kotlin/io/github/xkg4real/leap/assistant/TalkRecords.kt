package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import java.io.File

/** 말 묶음을 채점할 때 쓰는 지어낸 기록. [full]은 고루 적어 둔 사람, [empty]는 처음 쓰는 사람이다. */
internal object TalkRecords {
    private val now = LocalDate.of(2026, 12, 26)
    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).toEpochDay()
    private fun paid(id: String, service: String, month: Int, date: Int, amount: Long, shop: String? = null) =
        day(2026, month, date).let { Payment(id, service, amount, it, it * 86_400_000L, shop = shop) }

    val full = Assistant(emptyList(), now.toEpochDay(), listOf(
        SampleCharge("n", "넷플릭스", 13_500, 5, false, 13_500, service = "netflix", next = day(2027, 1, 5)),
        SampleCharge("m", "통신비", 55_000, 25, true, 55_000, service = "mobile", next = day(2027, 1, 25)),
        SampleCharge("g1", "ChatGPT", 29_000, 3, false, 29_000, service = "chatgpt", label = "개인", next = day(2027, 1, 3)),
        SampleCharge("g2", "ChatGPT", 29_000, 12, false, 29_000, service = "chatgpt", label = "회사", next = day(2027, 1, 12)),
        SampleCharge("h", "헬스장", 50_000, 7, false, 50_000, service = CUSTOM_SERVICE, next = day(2027, 1, 7))), demo = false,
        bankPlans = listOf(BankPlan("s", BankKind.SALARY, "월급", 3_000_000, 25), BankPlan("t", BankKind.SAVINGS, "여행 적금", 500_000, 10)),
        receipts = listOf(paid("1", "netflix", 11, 5, 13_500), paid("2", "shop", 11, 14, 41_000, "쿠팡"), paid("3", "shop", 11, 20, 6_100, "스타벅스"),
            paid("4", "netflix", 12, 5, 13_500), paid("5", "shop", 12, 20, 5_600, "스타벅스"), paid("6", "shop", 12, 22, 72_000, "쿠팡")),
        assets = listOf(AssetBalance("정기예금", AssetKind.DEPOSIT, 1_200_000, now.toEpochDay(), maturity = day(2026, 12, 29)),
            AssetBalance("전세 대출", AssetKind.LOAN, 6_000_000, now.toEpochDay())),
        goals = listOf(GoalView("g", "여행 자금", "45만 원 남음", target = 1_500_000, deadline = YearMonth.of(2027, 6))),
        advice = listOf(Advice("a", "정기예금", "12월 29일에 1,200,000원 만기예요", "확인하기"), Advice("b", "여행 적금 · 10일", "500,000원 일정 미확인", "납입 확인")))
    val empty = Assistant(emptyList(), now.toEpochDay(), emptyList(), demo = false)
    fun user(name: String) = if (name == "FULL") full else empty

    fun rows(name: String) = File("src/jvmTest/data/$name.tsv").readText().lines().drop(1).filter { it.isNotBlank() }.map { it.split("\t") }

    /** 첫 칸이 빈 줄도 자료인 표. */
    fun rowsKeepingBlank(name: String) = File("src/jvmTest/data/$name.tsv").readLines().drop(1).filter { it.isNotEmpty() }.map { it.split("\t") }
}

internal fun ConversationReply.shown() = "${reply.title} ${reply.detail} ${reply.cards.joinToString { it.title + it.rows }} ${reply.plan?.let { won(it.unallocated) }.orEmpty()} ${reply.readAs.orEmpty()}"
