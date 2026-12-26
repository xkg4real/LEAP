package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import java.io.File
import kotlin.test.*

/**
 * 구현을 보지 않은 작성자가 쓴 말 세 묶음. 묶음마다 고치기 전에 한 번 채점한 뒤 그 결과로 고쳤다.
 * 지금 점수는 성능이 아니라 나빠지지 않았는지 보는 기준이다. 처음 점수는 docs/assistant.md에 있다.
 */
class TalkTest {
    private val now = LocalDate.of(2026, 12, 26)
    private fun day(year: Int, month: Int, day: Int) = LocalDate.of(year, month, day).toEpochDay()
    private fun paid(id: String, service: String, month: Int, date: Int, amount: Long, shop: String? = null) =
        day(2026, month, date).let { Payment(id, service, amount, it, it * 86_400_000L, shop = shop) }

    private val full = Assistant(emptyList(), now.toEpochDay(), listOf(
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
    private val empty = Assistant(emptyList(), now.toEpochDay(), emptyList(), demo = false)
    private fun user(name: String) = if (name == "FULL") full else empty

    private fun rows(name: String) = File("src/jvmTest/data/talk-$name.tsv").readText().lines().drop(1).filter { it.isNotBlank() }.map { it.split("\t") }
    private fun ConversationReply.shown() = "${reply.title} ${reply.detail} ${reply.cards.joinToString { it.title + it.rows }} ${reply.plan?.let { won(it.unallocated) }.orEmpty()} ${reply.readAs.orEmpty()}"

    private fun shelf(entry: Entry) = when (entry) {
        is Entry.Charge -> "CHARGE"; is Entry.Plan -> "PLAN"; is Entry.Asset -> "ASSET"; is Entry.Goal -> "GOAL"
        is Entry.Check -> "CHECK"; is Entry.Stop -> "STOP"; is Entry.Remove -> "REMOVE"
    }

    /** 카드의 종류와 말한 금액, 날짜가 모두 맞는지. 이름은 부르는 말이 여러 가지라 비교하지 않는다. */
    private fun fits(entry: Entry, row: List<String>): Boolean {
        // 해지 안내가 없는 항목을 그만뒀다고 하면 기록에서 지울지 묻는다.
        if (row[3] == "STOP" && entry is Entry.Remove) return true
        if (shelf(entry) != row[3]) return false
        val amount = row[4].split(" ").last().toLongOrNull()
        val day = row[5].toIntOrNull()
        return when (entry) {
            is Entry.Charge -> (amount == null || entry.amount == if (entry.currency == Currency.USD) amount * 100 else amount) && (day == null || entry.day == day)
            is Entry.Plan -> (amount == null || entry.amount == amount) && (day == null || entry.day == day)
            is Entry.Asset -> amount == null || entry.amount == amount
            is Entry.Goal -> amount == null || entry.target == amount
            else -> true
        }
    }

    @Test fun talkThatIsNotARecordNeverMakesACard() {
        for (row in rows("controls")) assertTrue(user(row[1]).respond(row[2], null).reply.cards.isEmpty(), "${row[2]} (${row[3]})")
    }

    @Test fun recordsReadBeforeAreStillReadWithTheSameAmountsAndDays() {
        val missed = mutableListOf<String>()
        var right = 0
        for ((said, expected) in rows("records").groupBy { it[1] to it[2] }) {
            val cards = user(said.first).respond(said.second, null).reply.cards.map { it.entry }
            for (row in expected) if (cards.any { fits(it, row) }) right++ else missed += (if (cards.isEmpty()) "되물음: " else "다른 카드: ") + said.second
        }
        assertTrue(right >= RECORDS, "$right\n${missed.joinToString("\n")}")
        assertTrue(missed.count { it.startsWith("다른") } <= WRONG_CARDS, missed.joinToString("\n"))
    }

    @Test fun questionsAnsweredBeforeAreStillAnswered() {
        val missed = mutableListOf<String>()
        var right = 0
        for (row in rows("questions")) {
            val answer = user(row[1]).respond(row[2], null)
            assertTrue(answer.reply.cards.isEmpty(), "묻는 말은 기록하지 않는다: ${row[2]}")
            if (row[3] in setOf("NONE", "GUIDE")) continue
            if (row[3].split("|").any { it in answer.shown() }) right++ else missed += "${row[2]} → ${answer.reply.title}"
        }
        assertTrue(right >= QUESTIONS, "$right\n${missed.joinToString("\n")}")
    }

    @Test fun followUpsKeepTheirSubject() {
        val missed = mutableListOf<String>()
        var right = 0
        for ((_, turns) in rows("dialogs").groupBy { it[0] to it[1] }) {
            var topic: Topic? = null
            for (row in turns) {
                val answer = user(row[2]).respond(row[4], topic)
                topic = if (answer.act == Act.ACCEPT) Topic.Recorded else answer.topic
                val fits = when (val wanted = row[5]) {
                    "-" -> continue
                    "SAVE" -> answer.act == Act.ACCEPT
                    "NO" -> answer.act == Act.DECLINE
                    "CARD" -> answer.reply.cards.isNotEmpty()
                    else -> wanted in answer.shown()
                }
                if (fits) right++ else missed += "${row[4]} [${row[5]}] → ${answer.reply.title}"
            }
        }
        assertTrue(right >= TURNS, "$right\n${missed.joinToString("\n")}")
    }

    private companion object {
        const val RECORDS = 158
        const val WRONG_CARDS = 0
        const val QUESTIONS = 153
        const val TURNS = 139
    }
}
