package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 결제 알림을 읽지 않는 앱의 답이 그 앱에 없는 기능이나 화면을 안내하지 않는지 질문 모음 전체로 확인한다. */
class LedgerAssistantCorpusTest {
    private val today = LocalDate.of(2026, 12, 26)
    private val now = today.toEpochDay()
    private fun column(file: String, index: Int) = File(file).readLines().drop(1).map { it.split("\t")[index] }
    private val questions = (column("../ml/questions.tsv", 5) + column("src/jvmTest/data/compare-questions.tsv", 2) +
        listOf("routing-092", "routing-097").flatMap { column("src/jvmTest/data/$it.tsv", 4) } +
        listOf("questions", "records", "controls").flatMap { column("src/jvmTest/data/talk-$it.tsv", 2) } +
        column("src/jvmTest/data/talk-dialogs.tsv", 4) + column("src/jvmTest/data/ask-questions.tsv", 5) + column("src/jvmTest/data/ask-more.tsv", 4) +
        column("src/jvmTest/data/ask-tester.tsv", 3)).distinct()
    private val ledgers = listOf(
        Ledger(emptyList(), emptyList()),
        Ledger(emptyList(), listOf(Expense("mobile", "통신비", 55_000, 27, fixed = true))),
        Ledger(
            listOf(FollowUp("r", "tving", BillingChannel.WEB, now - 9, now - 1, false)),
            listOf(Expense("netflix", "넷플릭스", 17_000, 28), Expense("mobile", "통신비", 55_000, 27, fixed = true)),
            listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25)),
            holdings = listOf(Holding("h", AssetKind.DEPOSIT, "정기예금", mapOf(YearMonth.from(today) to 10_000_000), now, now + 30)),
        ),
    )

    @Test
    fun neverMentionsOrSuggestsWhatTheAppDoesNotHave() {
        assertTrue(questions.size > 1_000)
        val missing = Regex("감지|알림 접근|저장된 알림|저장한 결제 알림|미등록 결제 알림|비교 화면|지난달 기록으로")
        // 직접 물으면 이렇게 답하지만, 앱이 먼저 권한 질문의 답이면 안 된다.
        val refusal = "결제 알림을 읽지 않아요"
        val leaks = sortedSetOf<String>()
        for (ledger in ledgers) {
            val assistant = LedgerAssistant(ledger, today)
            for (question in questions) {
                val answer = assistant.ask(question, null)
                val reply = answer.reply
                if (missing.containsMatchIn(reply.title + reply.detail)) leaks += "${reply.title} | ${reply.detail}"
                // 이어서 권하거나 고르게 한 질문에도 이 앱이 할 수 있는 답이 나와야 한다.
                for (next in answer.related + reply.choices) assistant.ask(next, answer.topic).reply.let {
                    if (!it.understood || refusal in it.title || missing.containsMatchIn(it.title + it.detail)) leaks += "$question → $next | ${it.title}"
                }
            }
        }
        assertEquals(emptySet(), leaks.toSet(), leaks.joinToString("\n"))
    }
}
