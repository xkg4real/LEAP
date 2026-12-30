package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.concept.Examples
import io.github.xkg4real.leap.concept.Scenario
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import java.io.File
import kotlin.test.Test
import kotlin.test.assertContains

/** 점검표에 적은 ‘기본과 꼼꼼하게 견주기’의 정답이 비서가 예시 내역에서 받는 값과 같은지 본다. 예시를 고치면 정답도 고친다. */
class CompareKeyTest {
    private object Quiet : Facts {
        override fun amount(value: Long, currency: Currency) = Unit
        override fun rate(text: String) = Unit
        override fun date(day: LocalDate) = Unit
        override fun month(month: YearMonth) = Unit
        override fun monthDay(day: Int) = Unit
        override fun count(value: Long) = Unit
        override fun said(text: String) = Unit
        override fun assume(value: Long, currency: Currency) = Unit
        override fun knows(value: Long, currency: Currency) = true
    }

    @Test fun theWrittenAnswersAreWhatTheToolsSay() {
        val rows = File("../docs/device-test.md").readText().substringAfter("### 기본과 꼼꼼하게 견주기").substringBefore("\n### ").lines().filter { it.startsWith("| ") }
        val book = AgentBook(Examples.ledger(Scenario.TRIP), LocalDate.ofEpochDay(Examples.today), demo = true)
        val tools = AgentTools(book, Handles(book.ledger), Quiet, Curtain(book), false)
        fun check(asked: String, answer: List<String>, tool: String, arguments: String, vararg fields: String) {
            val row = rows.single { it.startsWith("| $asked") }
            val said = tools.run(ToolCall("1", tool, arguments)).content
            for (part in answer) assertContains(row, part)
            for (field in fields) assertContains(said, field)
        }
        val whatIf = { remove: String -> """{"remove":[$remove],"more_saving":null,"more_spending":null,"goal":"g1","target":null,"deadline":null}""" }
        check("이번 달에 아직", listOf("39,000원"), "overview", "{}", "\"still_to_pay\":\"39,000원\"")
        check("월급에서 저축", listOf("2,104,000원"), "overview", "{}", "\"left_this_month\":\"2,104,000원\"")
        check("다음 월급날", listOf("81,000원"), "calendar", """{"from":"2026-12-20","to":"2027-01-09"}""", "\"payments_total\":\"81,000원\"", "\"saving_total\":\"0원\"")
        check("유튜브랑", listOf("324,000원"), "what_if", whatIf("\"c2\",\"c5\""), "\"saved_a_year\":\"324,000원\"", "YouTube Premium", "Claude")
        check("가족 여행", listOf("2027년 1월", "450,000원", "800,000원"), "list_goals", "{}", "\"remaining\":\"450,000원\"", "\"linked_plans_a_month\":\"800,000원\"")
        check("빚까지", listOf("8,200,000원", "1,000,000원"), "list_assets", "{}", "\"net_assets\":\"8,200,000원\"", "1,000,000원 늘었어요")
        check("정기예금", listOf("3,000,000원", "2027년 1월 15일"), "list_assets", "{}", "\"amount\":\"5,000,000원\"", "\"maturity_date\":\"2027-01-15\"", "\"debts_total\":\"2,000,000원\"")
        check("이번 달 배달음식", listOf("모른다"), "spending", """{"month":null,"place":null}""", "\"total\":\"모름\"")
        check("이번 달 적금", listOf("12월 14일", "500,000원"), "list_plans", "{}", "\"this_month_date\":\"2026-12-14\"", "확인 완료")
    }
}
