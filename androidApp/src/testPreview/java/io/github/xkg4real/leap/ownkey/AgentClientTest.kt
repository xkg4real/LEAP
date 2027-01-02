package io.github.xkg4real.leap.ownkey

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentChat
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentRunner
import io.github.xkg4real.leap.agent.AgentStep
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.ToolResult
import io.github.xkg4real.leap.agent.ToolSpec
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SentResult
import io.github.xkg4real.leap.secretary.AiConsent
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URL
import java.security.cert.Certificate
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

internal class Reply(val status: Int, val body: String)

/** 정해 둔 차례대로 답하고 받은 요청을 모두 적어 두는 회사. null은 연결을 닫을 때까지 답하지 않는다는 뜻이다. */
internal class Scripted(private vararg val replies: Any?) {
    val sent = CopyOnWriteArrayList<Request>()
    val https = Https { Request(it) }

    inner class Request(url: URL) : HttpsURLConnection(url) {
        private val out = ByteArrayOutputStream()
        private val closed = CountDownLatch(1)
        private val order = sent.size
        val text get() = out.toString("UTF-8")
        val body get() = JSONObject(text)
        val isClosed get() = closed.count == 0L
        private val reply by lazy {
            when (val next = replies[order]) {
                null -> {
                    check(closed.await(10, TimeUnit.SECONDS))
                    throw IOException("closed")
                }
                is IOException -> throw next
                is Reply -> next
                else -> Reply(200, next as String)
            }
        }
        init { sent += this }
        override fun connect() = Unit
        override fun disconnect() = closed.countDown()
        override fun usingProxy() = false
        override fun getOutputStream() = out
        override fun getResponseCode() = reply.status
        override fun getContentType() = "application/json"
        override fun getContentEncoding(): String? = null
        override fun getErrorStream() = ByteArrayInputStream(reply.body.encodeToByteArray())
        override fun getInputStream() = reply.body.byteInputStream()
        override fun getCipherSuite() = "test"
        override fun getLocalCertificates(): Array<Certificate>? = null
        override fun getServerCertificates(): Array<Certificate> = emptyArray()
    }
}

private const val CLAUDE_THOUGHT = """{"type":"thinking","thinking":"","signature":"c2ln/bmF0dXJl+Zg=="}"""
private const val CLAUDE_USAGE = """"usage":{"input_tokens":1000,"cache_creation_input_tokens":2000,"cache_read_input_tokens":4000,"output_tokens":300}"""
private const val GPT_THOUGHT = """{"type":"reasoning","id":"rs_1","summary":[],"encrypted_content":"ZW5j/cnlwdGVk+A=="}"""
private const val GPT_USAGE = """"usage":{"input_tokens":7000,"input_tokens_details":{"cached_tokens":4000,"cache_write_tokens":2000},"output_tokens":300,"total_tokens":7300}"""

private fun quote(text: String) = JSONObject.quote(text)

/** 두 회사의 형식으로 쓴 같은 답. */
internal enum class Company(val id: String) {
    ANTHROPIC("haiku") {
        override fun calls(vararg calls: Triple<String, String, String>) = calls.joinToString(",") { (id, name, input) -> """{"type":"tool_use","id":"$id","name":"$name","input":$input}""" }
            .let { """{"id":"msg_1","type":"message","role":"assistant","content":[$CLAUDE_THOUGHT,{"type":"text","text":"찾아볼게요"},$it],"stop_reason":"tool_use",$CLAUDE_USAGE}""" }
        override fun says(text: String) = """{"id":"msg_2","type":"message","role":"assistant","content":[$CLAUDE_THOUGHT,{"type":"text","text":${quote(text)}}],"stop_reason":"end_turn",$CLAUDE_USAGE}"""
        override fun stops() = listOf("refusal" to "않겠다고", "max_tokens" to "끝까지", "schema_enforcement_failed" to "형식", "pause_turn" to "형식")
            .map { (reason, why) -> calls(Triple("t", "overview", "{}")).replace("\"tool_use\",\"usage\"", "\"$reason\",\"usage\"") to why } + (says(" ") to "형식")
    },
    OPENAI("luna") {
        override fun calls(vararg calls: Triple<String, String, String>) = calls.joinToString(",") { (id, name, input) ->
            """{"type":"function_call","id":"fc_$id","call_id":"$id","name":"$name","arguments":${quote(input)},"status":"completed"}""" }
            .let { """{"id":"resp_1","status":"completed","output":[$GPT_THOUGHT,$it],$GPT_USAGE}""" }
        override fun says(text: String) = message("""{"type":"output_text","text":${quote(text)},"annotations":[]}""")
        private fun message(content: String) = """{"id":"resp_2","status":"completed","output":[$GPT_THOUGHT,{"type":"message","id":"m1","role":"assistant","phase":"commentary","status":"completed","content":[{"type":"output_text","text":"정리하는 중","annotations":[]}]},{"type":"message","id":"m2","role":"assistant","phase":"final_answer","status":"completed","content":[$content]}],$GPT_USAGE}"""
        override fun stops() = calls(Triple("t", "overview", "{}")).let { call ->
            fun ended(status: String, reason: String) = call.replace("\"status\":\"completed\",\"output\"", "\"status\":\"$status\",\"incomplete_details\":{\"reason\":\"$reason\"},\"output\"")
            listOf(message("""{"type":"refusal","refusal":"안 돼요"}""") to "않겠다고", ended("incomplete", "max_output_tokens") to "끝까지", ended("incomplete", "content_filter") to "않겠다고",
                ended("failed", "") to "형식", says("") to "형식")
        }
    };

    /** 번호, 도구, 인자의 차례. */
    abstract fun calls(vararg calls: Triple<String, String, String>): String
    abstract fun says(text: String): String
    /** 이어 갈 수 없는 답과 화면에 나올 까닭. */
    abstract fun stops(): List<Pair<String, String>>

    val model get() = spec.models.first { it.id == id }
    val key get() = KEYS.getValue(id)
}

private val TOOLS = listOf(
    ToolSpec("overview", "이번 달 요약", """{"type":"object","properties":{},"required":[],"additionalProperties":false}"""),
    ToolSpec("spending", "결제 합계", """{"type":"object","properties":{"month":{"type":"string"},"place":{"type":["string","null"]}},"required":["month","place"],"additionalProperties":false}"""),
)

/** 회사와 여러 번 주고받는 비서의 요청. 두 회사에서 같은 일을 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AgentClientTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val sent = SentLog(context)
    private fun log() = sent.read(System.currentTimeMillis())

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() {
        TestKeys.unregister()
        for (name in listOf("sent.v1", "ai-key.v1", "ai-consent.v1")) File(context.noBackupFilesDir, name).deleteRecursively()
    }

    private suspend fun connected(company: Company, server: Scripted, now: () -> Long = { 0 }, choose: (AiConsent) -> AiConsent = { it }): OwnKeyConnection =
        connection(Vendor(), server.https, now).also {
            it.connect(company.model, company.key)
            assertTrue(it.agree(choose(it.asking!!)))
        }

    private fun OwnKeyConnection.chat(before: List<Said> = emptyList(), daily: Boolean = false, tools: List<ToolSpec> = TOOLS): AgentChat =
        AgentClient(line!!, sent).open("지침이에요", tools, before, daily)

    private fun each(test: suspend (Company) -> Unit) = runBlocking { for (company in Company.entries) { runCatching { sent.clear() }; test(company) } }

    private fun assertJson(name: String, expected: String, actual: Any) =
        assertEquals(name, (if (expected.startsWith("[")) JSONArray(expected) else JSONObject(expected)).toString(), actual.toString())

    @Test fun aValidatedBatchUsesOneRequestAndDoesNotExposeTheBookOrHistory() = each { company ->
        val json = """{"roles":["once"]}"""
        val server = Scripted(company.calls(Triple("single", "review_amounts", json)))
        val line = connected(company, server).line!!
        val agent = AgentRunner(AgentClient(line, sent), line.provider, line.share) { 0L }
        val plan = BankPlan("private-plan-id", BankKind.SAVINGS, "교육 적금", 310000, 19)
        val other = BankPlan("other", BankKind.TRANSFER, "다른 이체", 230000, 3)
        val book = AgentBook(Ledger(emptyList(), emptyList(), listOf(plan, other)), LocalDate.of(2027, 2, 20))
        val question = "교육 적금을 37만 원으로 바꾸고 다음 출금일 점검을 한 번만 추가해 줘."
        val answer = agent.ask(question, listOf(Said(true, "이전 대화")), book) {} as AgentOutcome.Answered
        assertEquals(2, answer.reply.cards.size)
        assertEquals(370000L, (answer.reply.cards.first().entry as Entry.Plan).amount)
        val task = answer.reply.cards.last().entry as Entry.Task
        assertEquals(plan.id, task.planId)
        assertEquals(LocalDate.of(2027, 3, 19).toEpochDay(), task.due)
        val request = server.sent.single()
        val tools = request.body.getJSONArray("tools")
        assertEquals(1, tools.length())
        assertEquals("review_amounts", tools.getJSONObject(0).getString("name"))
        assertTrue(question in request.text)
        for (hidden in listOf("private-plan-id", "이전 대화", "다른 이체", "310000", "310,000")) assertFalse(hidden in request.text)
        assertEquals(1, log().single().requests)
        assertEquals(SentResult.ANSWERED, log().single().result)
    }

    @Test fun twoRoundsOfToolsSendBackExactlyWhatWasReceived() = each { company ->
        val first = company.calls(Triple("a1", "overview", "{}"))
        val second = company.calls(Triple("b1", "spending", """{"month":"2026-12","place":null}"""), Triple("b2", "overview", "{}"))
        val server = Scripted(first, second, company.says("이번 달은 17,000원이에요."))
        val connection = connected(company, server)
        val chat = connection.chat()

        val one = chat.say("이번 달 얼마야?", 60_000) as AgentStep.Calls
        assertEquals(listOf(Triple("a1", "overview", "{}")), one.calls.map { Triple(it.id, it.name, it.arguments) })
        val two = chat.answer(listOf(ToolResult("a1", "overview", "합계 17,000원", kinds = mapOf("정기지출" to 12))), null, 60_000) as AgentStep.Calls
        assertEquals(listOf("spending" to """{"month":"2026-12","place":null}""", "overview" to "{}"), two.calls.map { it.name to it.arguments })
        val three = chat.answer(listOf(ToolResult("b1", "spending", "달을 읽지 못했어요", failed = true), ToolResult("b2", "overview", "합계", kinds = mapOf("정기지출" to 1, "결제 합계" to 2))), "이제 답해 주세요", 60_000)
        assertEquals("이번 달은 17,000원이에요.", (three as AgentStep.Says).text)

        assertEquals(3, connection.spending.getValue(WorkKind.ASSIST).calls)
        assertEquals(1, connection.spending.getValue(WorkKind.CHECK).calls)
        assertEquals(connection.cost, connection.spending.values.sumOf { it.usd }, 1e-10)
        assertEquals(connection.unpriced, connection.spending.values.sumOf { it.unknown })
        assertEquals(3, server.sent.size)
        val template = JSONObject(File("../ml/requests.json").readText()).getJSONArray("models").objects().first { it.getString("id") == company.id }.getJSONArray("agent").getJSONObject(0).getJSONObject("body")
        val schemas = TOOLS.map { JSONObject(it.schema).toString() }
        val field: String
        if (company == Company.ANTHROPIC) {
            field = "messages"
            fun assistant(reply: String) = """{"role":"assistant","content":${JSONObject(reply).getJSONArray("content")}}"""
            assertJson("주고받은 것", """[{"role":"user","content":[{"type":"text","text":"이번 달 얼마야?"}]},${assistant(first)},
                {"role":"user","content":[{"type":"tool_result","tool_use_id":"a1","content":"합계 17,000원"}]},${assistant(second)},
                {"role":"user","content":[{"type":"tool_result","tool_use_id":"b1","content":"달을 읽지 못했어요","is_error":true},{"type":"tool_result","tool_use_id":"b2","content":"합계"},{"type":"text","text":"이제 답해 주세요"}]}]""",
                server.sent.last().body.getJSONArray("messages"))
            assertJson("도구", """[{"name":"overview","description":"이번 달 요약","input_schema":${schemas[0]},"strict":true},{"name":"spending","description":"결제 합계","input_schema":${schemas[1]},"strict":true}]""",
                server.sent[0].body.getJSONArray("tools"))
        } else {
            field = "input"
            fun items(reply: String) = JSONObject(reply).getJSONArray("output").toString().drop(1).dropLast(1)
            assertJson("주고받은 것", """[{"role":"user","content":"이번 달 얼마야?"},${items(first)},{"type":"function_call_output","call_id":"a1","output":"합계 17,000원"},${items(second)},
                {"type":"function_call_output","call_id":"b1","output":"달을 읽지 못했어요"},{"type":"function_call_output","call_id":"b2","output":"합계"},{"role":"user","content":"이제 답해 주세요"}]""",
                server.sent.last().body.getJSONArray("input"))
            assertJson("도구", """[{"type":"function","name":"overview","description":"이번 달 요약","parameters":${schemas[0]},"strict":true},{"type":"function","name":"spending","description":"결제 합계","parameters":${schemas[1]},"strict":true}]""",
                server.sent[0].body.getJSONArray("tools"))
        }
        for (request in server.sent) {
            // 틀에서 비워 둔 세 자리 말고는 아무것도 달라지지 않는다.
            val body = request.body
            assertEquals("지침이에요", body.getString(if (company == Company.ANTHROPIC) "system" else "instructions"))
            for ((name, blank) in listOf((if (company == Company.ANTHROPIC) "system" else "instructions") to "{{instructions}}", "tools" to "{{tools}}", field to "{{messages}}")) body.put(name, blank)
            assertEquals(template.toString(), body.toString())
            assertFalse(company.key in request.text)
            assertEquals(company.model.url, request.url.toString())
            assertTrue(request.isClosed)
        }
        for ((before, after) in server.sent.zipWithNext()) assertTrue("앞부분은 바이트까지 같다", after.text.startsWith(before.text.dropLast(2)))

        val entry = log().single()
        assertEquals(listOf("이번 달 얼마야?", "${company.model.company} · ${company.model.agents[0].name}", SentResult.ANSWERED, 3), listOf(entry.text, entry.provider, entry.result, entry.requests))
        assertEquals("정기지출 13건, 결제 합계 2달 · 요청 3번", entry.along)
    }

    /** 매일 살펴보기와 해지는 도구를 부르며 끝난다. 그 뒤에 또 보낸 요청이 끊기면 다시 답을 받지 못한 것이다. */
    @Test fun anAnswerThatEndsWithAToolIsRecordedAsAnswered() = each { company ->
        val chat = AgentClient(connected(company, Scripted(company.calls(Triple("a", "finish", "{}")), Reply(400, ""))).line!!, sent, title = "라프텔 해지").open("지침이에요", TOOLS, emptyList(), daily = false)
        assertTrue(chat.say("구독을 해지해 줘", 60_000) is AgentStep.Calls)
        assertEquals("라프텔 해지" to SentResult.ANSWERED, log().single().let { it.text to it.result })
        assertTrue(chat.answer(listOf(ToolResult("a", "finish", "화면을 더 보세요", failed = true)), null, 60_000) is AgentStep.Stopped)
        assertEquals(SentResult.UNKNOWN to 2, log().single().let { it.result to it.requests })
    }

    /** 검사에 걸려 다시 쓰게 하는 말도 같은 질문에 이어진다. */
    @Test fun aSecondSayContinuesTheSameQuestion() = each { company ->
        val server = Scripted(company.says("처음"), company.says("고침"))
        val chat = connected(company, server).chat(daily = true)
        chat.say("오늘 할 일을 살펴봐 주세요", 60_000)
        assertEquals("고침", (chat.say("금액을 고쳐 주세요", 60_000) as AgentStep.Says).text)
        assertTrue(server.sent[1].text.startsWith(server.sent[0].text.dropLast(2)))
        val entry = log().single()
        assertEquals("오늘 먼저 살펴보기" to 2, entry.text to entry.requests)
        assertEquals("함께 보낸 기록 없음 · 요청 2번", entry.along)
    }

    @Test fun earlierWordsStartWithTheUserAndCardsAreToldOnTheUserSide() = each { company ->
        val server = Scripted(company.says("답"))
        val card = Card(Entry.Check("custom:secret-id"), "넷플릭스 삭제", listOf("금액" to "13,500원", "결제일" to "매달 12일"))
        val before = listOf(Said(false, "잘린 앞의 답"), Said(true, "넷플릭스 지워줘"), Said(false, "지울까요?", listOf(card), "저장 전"), Said(true, "이번 달 얼마야?"), Said(false, ""))
        connected(company, server).chat(before).say("그럼 다음 달은?", 60_000)
        val lead = "앞서 보여 준 답: 잘린 앞의 답"
        val told = "앞의 답에 붙은 확인 카드. 앱이 쓴 내용이에요.\\n- 넷플릭스 삭제, 금액 13,500원, 결제일 매달 12일\\n상태: 저장 전"
        val body = server.sent.single().body
        if (company == Company.ANTHROPIC) assertJson("앞말", """[{"role":"user","content":[{"type":"text","text":"$lead"},{"type":"text","text":"넷플릭스 지워줘"}]},{"role":"assistant","content":[{"type":"text","text":"지울까요?"}]},
            {"role":"user","content":[{"type":"text","text":"$told"},{"type":"text","text":"이번 달 얼마야?"}]},{"role":"assistant","content":[{"type":"text","text":"앱이 답함"}]},{"role":"user","content":[{"type":"text","text":"그럼 다음 달은?"}]}]""", body.getJSONArray("messages"))
        else assertJson("앞말", """[{"role":"user","content":"$lead\n\n넷플릭스 지워줘"},{"role":"assistant","content":"지울까요?"},{"role":"user","content":"$told\n\n이번 달 얼마야?"},{"role":"assistant","content":"앱이 답함"},{"role":"user","content":"그럼 다음 달은?"}]""", body.getJSONArray("input"))
        assertFalse("secret-id" in server.sent.single().text)
        assertEquals("그럼 다음 달은?", log().single().text)
    }

    /** 먼저 살펴본 답은 묻기 전에 나온 말이다. 여기에 이어 물으면 그 말과 카드가 함께 가야 무엇을 가리키는지 안다. */
    @Test fun whatWasSaidBeforeTheFirstQuestionIsNotLost() = each { company ->
        val server = Scripted(company.says("답"))
        val card = Card(Entry.Check("custom:secret-id"), "월급 확인", listOf("금액" to "3,000,000원"))
        // 사용자의 말 하나가 거름막에 걸려 빠지면 비서의 말이 이어진다.
        connected(company, server).chat(listOf(Said(false, "오늘은 월급날이에요", listOf(card), "저장 전"), Said(false, "더 볼 것은 없어요"))).say("그거 저장해줘", 60_000)
        val first = server.sent.single().body.getJSONArray(if (company == Company.ANTHROPIC) "messages" else "input").getJSONObject(0)
        assertEquals("user", first.getString("role"))
        for (part in listOf("오늘은 월급날이에요", "월급 확인, 금액 3,000,000원", "상태: 저장 전", "더 볼 것은 없어요", "그거 저장해줘")) assertTrue(part, part in first.toString())
        assertFalse("secret-id" in first.toString())
    }

    /** 모델 5.5까지는 비울 수 있는 자리가 모두 열여섯을 넘으면 요청을 통째로 거절한다. */
    @Test fun strictFormsStayWithinWhatAnthropicAccepts() = each { company ->
        fun tool(name: String, blanks: Int) = ToolSpec(name, name, (1..blanks).joinToString(",") { """"f$it":{"type":["string","null"]}""" }.let { """{"type":"object","properties":{$it},"additionalProperties":false}""" })
        val server = Scripted(company.says("답"))
        connected(company, server).chat(tools = listOf(tool("a", 6), tool("changes", 16), tool("b", 10), tool("c", 1), tool("d", 0))).say("질문", 60_000)
        val strict = server.sent.single().body.getJSONArray("tools").objects().filter { it.optBoolean("strict") }.map { it.getString("name") }
        assertEquals(if (company == Company.ANTHROPIC) listOf("a", "b", "d") else listOf("a", "changes", "b", "c", "d"), strict)
    }

    @Test fun anAnswerThatCannotBeUsedStopsWithoutRunningItsTools() = each { company ->
        for ((reply, why) in company.stops() + ("""{"error":1}""" to "형식") + ("[]" to "형식")) {
            val step = connected(company, Scripted(reply)).chat().say("질문", 60_000)
            assertTrue("$why ${(step as? AgentStep.Stopped)?.reason}", step is AgentStep.Stopped && why in step.reason)
            assertEquals(SentResult.UNKNOWN, log().last().result)
        }
    }

    @Test fun aBusyCompanyIsAskedOnceMoreAndBothRequestsCount() = each { company ->
        val busy = Reply(429, """{"error":{"type":"rate_limit_error"}}""")
        val server = Scripted(busy, company.says("답"))
        val connection = connected(company, server)
        assertEquals("답", (connection.chat().say("질문", 60_000) as AgentStep.Says).text)
        assertEquals("같은 요청을 다시 보낸다", server.sent[0].text, server.sent[1].text)
        assertEquals(2, log().last().requests)
        assertEquals("연결을 확인한 요청까지", 3, connection.requests)

        suspend fun refused(vararg replies: Any?, millis: Long = 60_000): Pair<Int, String> = Scripted(*replies).let {
            val step = connected(company, it).chat().say("질문", millis)
            it.sent.size to (step as AgentStep.Stopped).reason
        }
        refused(Reply(529, ""), Reply(500, "")).let { (count, why) -> assertTrue(why, count == 2 && "오류 500" in why) }
        refused(busy, millis = 21_000).let { (count, why) -> assertTrue("시간이 모자라면 다시 보내지 않는다", count == 1 && "한도를 넘었어요" in why) }
        refused(Reply(429, """{"error":{"code":"insufficient_quota"}}""")).let { (count, why) -> assertTrue(why, count == 1 && "크레딧" in why) }
        refused(Reply(401, "")).let { (count, why) -> assertTrue(why, count == 1 && "키가 맞지 않아요" in why) }
        refused(Reply(403, "")).let { (count, why) -> assertTrue(why, count == 1 && company.model.agents[0].name in why) }
        refused(IOException("끊김")).let { (count, why) -> assertTrue(why, count == 1 && "인터넷 연결" in why) }
    }

    @Test fun aLateReplyClosesTheConnectionAndItsPriceIsUnknown() = each { company ->
        val server = Scripted(null)
        val connection = connected(company, server)
        val step = connection.chat().say("질문", 300)
        assertTrue("제때" in (step as AgentStep.Stopped).reason)
        assertTrue(server.sent.single().isClosed)
        assertEquals(1, connection.unpriced)
        // 다 보낸 뒤에 끊겨도 회사는 답을 만들었을 수 있다.
        for ((broken, why) in listOf(SocketTimeoutException() to "제때", IOException("끊김") to "인터넷 연결")) {
            val cut = connected(company, Scripted(broken))
            assertTrue(why in (cut.chat().say("질문", 60_000) as AgentStep.Stopped).reason)
            assertEquals(1, cut.unpriced)
        }
        val refused = connected(company, Scripted(Reply(401, "")))
        refused.chat().say("질문", 60_000)
        assertEquals("거절한 요청에는 요금이 없다", 0, refused.unpriced)
    }

    @Test fun aReplyUpToOneMegabyteIsReadAndALargerOneIsExplained() = each { company ->
        fun reply(size: Int) = company.says("답").let { it + " ".repeat(size - it.encodeToByteArray().size) }
        assertTrue(connected(company, Scripted(reply(1024 * 1024))).chat().say("질문", 60_000) is AgentStep.Says)
        val connection = connected(company, Scripted(reply(1024 * 1024 + 1)))
        assertTrue("너무 길어" in (connection.chat().say("질문", 60_000) as AgentStep.Stopped).reason)
        assertEquals(1, connection.unpriced)
    }

    /** 두 번째 답을 붙잡아 둔 채로 연결이나 동의를 바꾼다. */
    @Test fun anyChangeOfTheConnectionOrTheConsentCutsTheRunningRequestAndTheNextOneIsNeverSent() = each { company ->
        var now = 0L
        val changes = listOf<Pair<String, suspend (OwnKeyConnection) -> Unit>>(
            "동의 거두기" to { it.withdraw() },
            "연결 끊기" to { it.disconnect() },
            "모두 지우기" to { it.erase() },
            "결제한 곳 켜기" to { it.agree(it.agreed!!.copy(shops = true)) },
            "모델 바꾸기" to { it.agree(it.agreed!!.copy(careful = true)) },
            "매일 살펴보기 끄기" to { it.agree(it.agreed!!.copy(daily = false)) },
            "키 보관 끄기" to { it.setKeeps(false) },
            "다시 연결" to { it.connect(company.model, company.key) },
        )
        for ((name, change) in changes) {
            val server = Scripted(company.calls(Triple("a1", "overview", "{}")), null, company.says("나가면 안 되는 답"))
            val connection = connected(company, server) { it.copy(daily = true) }
            val chat = connection.chat()
            cutOff(name, server, chat) { change(connection) }
        }
        // 앱을 떠난 지 10분이 지났다. 보관한 키는 지우지 않으므로 끊지도 않는다.
        val server = Scripted(company.calls(Triple("a1", "overview", "{}")), null, company.says("나가면 안 되는 답"))
        val connection = connected(company, server, { now })
        cutOff("10분", server, connection.chat()) { connection.onLeave(); now += OwnKeyConnection.KEEP_MILLIS; connection.onReturn() }
        assertNull(connection.line)
        val kept = connected(company, Scripted(company.says("답")), { now }) { it.copy(daily = true) }
        val chat = kept.chat()
        kept.onLeave(); now += OwnKeyConnection.KEEP_MILLIS; kept.onReturn()
        assertTrue(chat.say("질문", 60_000) is AgentStep.Says)
    }

    private suspend fun cutOff(name: String, server: Scripted, chat: AgentChat, change: suspend () -> Unit) = supervisorScope {
        assertTrue(chat.say("질문", 60_000) is AgentStep.Calls)
        val results = listOf(ToolResult("a1", "overview", "합계"))
        val waiting = async { chat.answer(results, null, 60_000) }
        while (server.sent.size < 2) delay(5)
        change()
        assertTrue(name, runCatching { waiting.await() }.exceptionOrNull() is CancellationException)
        assertTrue(name, server.sent[1].isClosed)
        val entries = log().last().requests
        assertTrue(name, runCatching { chat.answer(results, null, 60_000) }.exceptionOrNull() is CancellationException)
        assertEquals(name, 2, server.sent.size)
        assertEquals("보내지 않은 요청은 세지 않는다", entries, log().last().requests)
    }

    @Test fun nothingIsSentWhenItCannotBeWrittenDown() = each { company ->
        val file = File(context.noBackupFilesDir, "sent.v1")
        val server = Scripted(company.calls(Triple("a1", "overview", "{}")), company.says("답"))
        val chat = connected(company, server).chat()
        file.writeText("읽을 수 없는 파일")
        assertTrue("적지 못해" in (chat.say("질문", 60_000) as AgentStep.Stopped).reason)
        assertEquals(0, server.sent.size)
        sent.clear()
        // 도구 결과를 보내기 전에 목록이 사라지면 적을 곳이 없다.
        val next = connected(company, server).chat()
        next.say("질문", 60_000)
        sent.clear()
        assertTrue("적지 못해" in (next.answer(listOf(ToolResult("a1", "overview", "합계")), null, 60_000) as AgentStep.Stopped).reason)
        assertEquals(1, server.sent.size)
        assertEquals(0, log().size)
    }

    @Test fun invalidTokenCountsNeverBecomeAChargeOrAFreeCall() = each { company ->
        fun usage() = JSONObject().put("input_tokens", 10).put("output_tokens", 2)
        val invalid = mutableListOf(
            usage().put("input_tokens", true),
            usage().put("input_tokens", 9_000_000_000L),
            usage().put("input_tokens", 0).put("output_tokens", 0),
            usage().put("output_tokens", "5"),
            usage().put("output_tokens", -1),
            usage().put("output_tokens", 2.5),
        )
        if (company == Company.OPENAI) {
            invalid.add(usage().put("total_tokens", 13))
            invalid.add(usage().put("input_tokens_details", "invalid"))
            invalid.add(usage().put("input_tokens_details", JSONObject().put("cached_tokens", 8).put("cache_write_tokens", 3)))
            invalid.add(usage().put("input_tokens_details", JSONObject().put("cached_tokens", -1)))
        } else {
            invalid.add(usage().put("cache_read_input_tokens", -1))
            invalid.add(usage().put("cache_creation_input_tokens", false))
        }
        val replies = invalid.map { JSONObject(company.says("답")).put("usage", it).toString() }
        val connection = connected(company, Scripted(*replies.toTypedArray()))
        val before = connection.cost
        val chat = connection.chat()
        repeat(replies.size) { assertEquals("답", (chat.say("질문", 60_000) as AgentStep.Says).text) }
        assertEquals(before, connection.cost, 1e-12)
        assertEquals(invalid.size, connection.unpriced)
        assertEquals(invalid.size, connection.spending.getValue(WorkKind.ASSIST).unknown)
    }

    /** 두 회사가 입력을 세는 방법은 달라도 새로 읽은 1,000, 캐시에 쓴 2,000, 캐시에서 읽은 4,000, 답 300은 같은 값이다. */
    @Test fun thePriceCountsTheCacheTheWayEachCompanyDoes() = each { company ->
        // Anthropic은 미국에서만 처리하게 해서 모든 단가가 1.1배다.
        val region = if (company == Company.ANTHROPIC) 1.1 else 1.0
        val connection = connected(company, Scripted(company.says("답"), company.says("답").replace("\"usage\"", "\"unused\"")))
        val before = connection.cost
        val chat = connection.chat()
        chat.say("질문", 60_000)
        assertEquals((1_000 * 0.10 + 2_000 * 0.125 + 4_000 * 0.01 + 300 * 0.50) * region / 1e6, connection.cost - before, 1e-12)
        assertEquals(0, connection.unpriced)
        chat.say("질문", 60_000)
        assertEquals("사용량을 알려 주지 않으면 0원으로 두지 않고 모른다고 센다", 1, connection.unpriced)

        val careful = connected(company, Scripted(company.says("답"))) { it.copy(careful = true) }
        val start = careful.cost
        careful.chat().say("질문", 60_000)
        assertEquals((1_000 * 2.0 + 2_000 * 2.5 + 4_000 * 0.10 + 300 * 10.0) * region / 1e6, careful.cost - start, 1e-12)
        assertTrue(careful.line!!.provider.endsWith(company.model.agents[1].name))

        // 아주 긴 요청은 통째로 비싼 값을 받는다.
        val (over, input, output) = if (company == Company.ANTHROPIC) Triple(100_000, 5.0, 5.0) else Triple(272_000, 2.0, 1.5)
        val agent = company.model.agents[0]
        assertEquals(over * 0.10 * region / 1e6, agent.cost(Used(over, 0, 0, 0)), 1e-12)
        assertEquals(((over - 9) * 0.10 * input + 10 * 0.01 * input + 100 * 0.50 * output) * region / 1e6, agent.cost(Used(over - 9, 10, 0, 100)), 1e-12)
        if (company == Company.ANTHROPIC) assertEquals(2.2, company.model.agents[1].cost(Used(1_000_000, 0, 0, 0)), 1e-9)
    }
}
