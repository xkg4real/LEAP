package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.merchantName
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.subscriptionServices
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RoutedQuestionTest {
    private val today = LocalDate.of(2026, 12, 24)
    private val bills = listOf("mobile", "power", "insurance")
    private val ids = subscriptionServices.map { it.id } + bills

    // 항목과 달마다 금액이 달라서, 다른 항목이나 다른 달의 금액을 답하면 드러난다.
    private fun due(id: String) = 100_001L + ids.indexOf(id) * 1_000
    private fun paid(id: String, month: Int) = (if (month == 12) 300_002L else 500_003L) + ids.indexOf(id) * 1_000
    private fun pay(id: String, month: Int) = LocalDate.of(2026, month, 3).toEpochDay()
        .let { Payment("$id$month", id, paid(id, month), it, it * 86_400_000L, source = "KB Pay") }
    private val items = ids.map { SampleCharge(it, merchantName(it), due(it), 25, it in bills, due(it)) }
    private val app = Assistant(emptyList(), today.toEpochDay(), items, demo = false, receipts = ids.flatMap { listOf(pay(it, 11), pay(it, 12)) })

    // 외부 모델과 서버가 쓰는 목록. ml/routing.py가 바뀌면 이 파일도 바뀌고 아래 시험이 새 코드를 요구한다.
    private val codes = File("../ml/codes.json").readText().let { text ->
        listOf("intent", "service", "period").associateWith { name ->
            Regex("\"([A-Za-z0-9_]+)\"").findAll(text.substringAfter("\"$name\": [").substringBefore("]")).map { it.groupValues[1] }.toList()
        }
    }
    private val all = codes.getValue("intent").flatMap { i -> codes.getValue("service").flatMap { s -> codes.getValue("period").map { p -> RouteResult.Found(i, s, p) } } }

    @Test fun everyRouteBecomesAQuestionThePhoneUnderstandsOrNothing() {
        assertEquals(ids.toSet() + setOf("other", "none"), codes.getValue("service").toSet())
        assertEquals(17 * 23 * 5, all.size)
        for (route in all) {
            val question = routedQuestion(route)
            if (route.intent == "UNSUPPORTED" || route.service == "other" || route.period == "other") {
                assertNull(question, "$route")
                continue
            }
            if (question == null) continue
            val reply = app.respond(question, null).reply
            assertTrue(reply.understood, "$route → $question → ${reply.title}")
            assertFalse(reply.title == "그 기간은 조회할 수 없어요", "$route → $question → ${reply.title}")
        }
    }

    @Test fun aNamedItemNeverShowsTheAmountOfAnotherItemOrMonth() {
        for (route in all.filter { it.service in ids }) {
            val question = routedQuestion(route) ?: continue
            val shown = app.respond(question, null).reply.let { it.title + it.detail }
            val amounts = Regex("[0-9]{3},[0-9]{3}").findAll(shown).map { it.value.replace(",", "").toLong() }.toSet()
            val id = route.service
            val allowed = when {
                route.intent.startsWith("COMPARE_") -> setOf(paid(id, 11), paid(id, 12), paid(id, 11) - paid(id, 12))
                route.period == "last_month" -> setOf(paid(id, 11))
                else -> setOf(due(id), paid(id, 12))
            }
            assertTrue(allowed.containsAll(amounts), "$route → $question → $shown")
        }
    }

    @Test fun mainTopicsAreAnsweredForThePeriodThatWasAsked() {
        fun ask(intent: String, service: String = "none", period: String = "none") =
            routedQuestion(RouteResult.Found(intent, service, period))!!.let { it to app.respond(it, null).reply.title }
        assertEquals("지난달 넷플릭스 얼마였지?" to "11월 넷플릭스 503,003원", ask("SUBSCRIPTIONS", "netflix", "last_month"))
        assertEquals("통신비 요금 얼마야?" to "12월 통신비 예정 ${won(due("mobile"))}", ask("FIXED", "mobile", "this_month"))
        assertEquals("11월 결제 ${won(ids.sumOf { paid(it, 11) })}", ask("PAID", period = "last_month").second)
        assertEquals("12월 결제 ${won(ids.sumOf { paid(it, 12) })}", ask("PAID").second)
        // 목록에 없는 서비스, 모르는 코드, 지원하지 않는 기간을 비슷한 질문으로 바꾸지 않는다.
        for (route in listOf(RouteResult.Found("PAID", "gym", "none"), RouteResult.Found("PAY", "none", "none"),
            RouteResult.Found("TOTAL", "none", "today"), RouteResult.Found("TOP_PLACES", "none", "last_month"), RouteResult.Found("total", "none", "none"))) {
            assertNull(routedQuestion(route), "$route")
        }
    }

    @Test fun aQuestionThatAskedHowManyIsAnsweredWithTheNumber() {
        // 코드에는 개수가 없어 금액을 묻는 코드가 온다. 물은 말을 보고 개수로 답한다.
        for ((intent, said) in listOf("SUBSCRIPTIONS" to "지금 너가 파악한 구독은 몇개 있어?", "FIXED" to "고정비가 총 몇 개더라", "TOTAL" to "매달 나가는 게 몇 건이야")) {
            val question = routedQuestion(RouteResult.Found(intent, "none", "none"), app.asksCount(said))!!
            val title = app.respond(question, null).reply.title
            assertTrue(Regex("\\d+(개|건)").containsMatchIn(title) && "원" !in title, "$said → $question → $title")
        }
        for (said in listOf("구독료 얼마야", "이번 달에 몇 번 결제했어", "구독 몇 개 줄이면 될까")) assertFalse(app.asksCount(said), said)
    }

    @Test fun aCountForThisMonthStaysACountOfThisMonth() {
        // 이번 달에 나가는 것은 셋이고, 하나는 내년에 나간다. 남은 것은 하나다.
        val book = listOf(3, 5, 28).mapIndexed { i, day -> SampleCharge("x$i", "가게$i", 1_000, day, false, 0, service = CUSTOM_SERVICE) } +
            SampleCharge("y", "도메인", 33_000, 10, false, 0, service = CUSTOM_SERVICE, every = 12, billed = false, next = LocalDate.of(2027, 5, 10).toEpochDay())
        val app = Assistant(emptyList(), today.toEpochDay(), book, demo = false)
        fun ask(said: String, intent: String, period: String): String {
            assertTrue(app.asksCount(said), said)
            return app.respond(routedQuestion(RouteResult.Found(intent, "none", period), count = true)!!, null).reply.title
        }
        assertTrue("3건" in ask("이번 달에 몇 건 나가?", "TOTAL", "this_month"))
        assertTrue("3건" in ask("이번 달에 구독 몇 개 나가?", "SUBSCRIPTIONS", "this_month"))
        assertTrue("1건" in ask("이번 달에 몇 건 남았어?", "UPCOMING", "this_month"))
        assertTrue("4개" in ask("구독 몇 개야?", "SUBSCRIPTIONS", "none"))
        assertEquals("4", Regex("\\d+").find(ask("매달 나가는 게 몇 건이야", "TOTAL", "none"))?.value)
        // 해지한 개수는 바깥의 코드에 없다. 맡기면 지금 쓰는 구독 수로 바뀐다.
        for (said in listOf("구독 몇 개 해지했어?", "해지한 구독 몇 개야?")) assertTrue(app.asksStopped(said), said)
        for (said in listOf("구독 몇 개야?", "넷플릭스 해지 방법 알려줘")) assertFalse(app.asksStopped(said), said)
    }

    @Test fun onlyPlainQuestionsMayLeaveThePhone() {
        val gym = SampleCharge("a", "한빛피트니스", 55_000, 10, false, 0, service = CUSTOM_SERVICE)
        fun app(demo: Boolean = false, charges: List<SampleCharge>? = listOf(gym)) = Assistant(emptyList(), today.toEpochDay(), charges, demo = demo,
            bankPlans = listOf(BankPlan("b", BankKind.TRANSFER, "수민이 용돈", 100_000, 5)))
        assertTrue(app().maySend("넷플 저번에 얼마 나갔더라"))
        for (text in listOf("한빛 피트니스 저번에 얼마였더라", "수민이 용돈 언제 보냈더라", "카드번호 1234 5678 확인", "me@example.com 확인", "가".repeat(201))) {
            assertFalse(app().maySend(text), text)
        }
        assertFalse(app(demo = true).maySend("넷플 저번에 얼마 나갔더라"))
        assertFalse(app(charges = null).maySend("넷플 저번에 얼마 나갔더라"))
        // 통로마다 맡는 대화가 다르다. 실제 서비스는 내 기록만, 본인 키로 보내는 통로는 예시도 함께 맡는다.
        assertTrue(app(demo = true).maySend("넷플 저번에 얼마 나갔더라", Reach.EXAMPLES))
        assertFalse(app().maySend("넷플 저번에 얼마 나갔더라", Reach.EXAMPLES))
        for (demo in listOf(false, true)) {
            assertTrue(app(demo).maySend("넷플 저번에 얼마 나갔더라", Reach.BOTH))
            assertFalse(app(demo).maySend("한빛 피트니스 저번에 얼마였더라", Reach.BOTH))
        }
        assertFalse(app(demo = true).maySend("카드번호 1234 5678 확인", Reach.EXAMPLES))
    }
}
