package io.github.xkg4real.leap.ownkey

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.agent.AgentStep
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.ToolResult
import io.github.xkg4real.leap.agent.ToolSpec
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.outside.SentLog
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * 회사 키 서버(ml/wire.py)와 이 앱이 같은 대화를 같은 요청으로 바꾸는지. 두 쪽이 ml/talk.json 하나를 견준다.
 * 이 시험이 실패하면 서버도 함께 고치고 `python ml/export.py`로 파일을 다시 만든다.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AgentTalkTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val talk = JSONObject(File("../ml/talk.json").readText())

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() {
        TestKeys.unregister()
        for (name in listOf("sent.v1", "ai-key.v1", "ai-consent.v1")) File(context.noBackupFilesDir, name).deleteRecursively()
    }

    private fun JSONArray.pairs() = List(length()) { getJSONArray(it) }
    private fun tools(from: JSONArray) = from.objects().map { ToolSpec(it.getString("name"), it.getString("description"), it.getJSONObject("schema").toString()) }
    private val before = talk.getJSONArray("before").objects().map { said ->
        val cards = said.optJSONArray("cards")?.objects().orEmpty().map { card -> Card(Entry.Check("custom:x"), card.getString("title"), card.getJSONArray("rows").pairs().map { it.getString(0) to it.getString(1) }) }
        Said(said.getBoolean("mine"), said.getString("text"), cards, if (said.has("state")) said.getString("state") else null)
    }

    private suspend fun client(company: Company, server: Scripted) = connection(Vendor(), server.https).let {
        it.connect(company.model, company.key)
        assertTrue(it.agree(it.asking!!))
        AgentClient(it.line!!, SentLog(context))
    }

    private fun told(step: AgentStep) = when (step) {
        is AgentStep.Calls -> JSONObject().put("calls", JSONArray(step.calls.map { JSONObject().put("id", it.id).put("name", it.name).put("arguments", it.arguments) }))
        is AgentStep.Says -> JSONObject().put("says", step.text)
        is AgentStep.Stopped -> JSONObject().put("stopped", listOf("않겠다고" to "refused", "끝까지" to "cut", "형식" to "strange").first { it.first in step.reason }.second)
    }.toString()

    @Test fun theServerSendsWhatThisAppSends() = runBlocking {
        for (company in Company.entries) {
            val expected = talk.getJSONObject("companies").getJSONObject(company.id)
            val server = Scripted(*expected.getJSONArray("replies").objects().map { it.toString() }.toTypedArray())
            val chat = client(company, server).open(talk.getString("instructions"), tools(talk.getJSONArray("tools")), before, daily = false)
            val steps = talk.getJSONArray("turns").objects().map { turn ->
                if (turn.has("say")) chat.say(turn.getString("say"), 60_000)
                else chat.answer(turn.getJSONArray("results").objects().map { ToolResult(it.getString("id"), "", it.getString("content"), it.getBoolean("failed")) }, if (turn.has("note")) turn.getString("note") else null, 60_000)
            }
            assertEquals(expected.getJSONArray("steps").objects().map { it.toString() }, steps.map(::told))
            val field = if (company == Company.ANTHROPIC) "messages" else "input"
            server.sent.forEachIndexed { at, request ->
                // 차례까지 같아야 앞부분을 캐시에서 읽는다.
                val whole = JSONObject(expected.getJSONObject("request").toString())
                val messages = whole.getJSONArray(field)
                whole.put(field, JSONArray(List(expected.getJSONArray("sizes").getInt(at)) { messages.get(it) }))
                assertEquals("${company.id} ${at + 1}번째", whole.toString(), request.body.toString())
            }
        }
    }

    @Test fun bothStopAtTheSameRepliesAndCountTheSamePrice() = runBlocking {
        for (company in Company.entries) {
            val expected = talk.getJSONObject("companies").getJSONObject(company.id)
            for (pair in expected.getJSONArray("stops").pairs()) {
                val step = client(company, Scripted(pair.get(0).toString())).open("지침", emptyList(), emptyList(), daily = false).say("질문", 60_000)
                assertEquals(pair.get(0).toString(), JSONObject().put("stopped", pair.getString(1)).toString(), told(step))
            }
            for (pair in expected.getJSONArray("costs").pairs()) {
                val connection = connection(Vendor(), Scripted(JSONObject(company.says("답")).put("usage", pair.get(0)).toString()).https)
                connection.connect(company.model, company.key)
                assertTrue(connection.agree(connection.asking!!))
                val start = connection.cost
                AgentClient(connection.line!!, SentLog(context)).open("지침", emptyList(), emptyList(), daily = false).say("질문", 60_000)
                assertEquals(if (pair.isNull(1)) 0.0 else pair.getDouble(1), connection.cost - start, 1e-9)
                assertEquals(if (pair.isNull(1)) 1 else 0, connection.unpriced)
            }
        }
    }

    /** 실제 도구 목록에서도 엄격한 형식을 켜는 도구가 같다. */
    @Test fun theRealToolsAreSentAlike() = runBlocking {
        val file = JSONObject(File("../ml/agent.json").readText())
        for (company in Company.entries) for (kind in listOf("chat", "daily", "cancel")) {
            val names = file.getJSONObject("kinds").getJSONObject(kind).getJSONArray("tools").let { list -> List(list.length()) { list.getString(it) } }
            val server = Scripted(company.says("답"))
            client(company, server).open("지침", names.map { name -> file.getJSONObject("tools").getJSONObject(name).let { ToolSpec(name, it.getString("description"), it.getJSONObject("schema").toString()) } }, emptyList(), daily = false).say("질문", 60_000)
            val strict = server.sent.single().body.getJSONArray("tools").objects().filter { it.optBoolean("strict") }.map { it.getString("name") }
            assertEquals("${company.id} $kind", talk.getJSONObject("strict").getJSONObject(company.id).getJSONArray(kind).let { list -> List(list.length()) { list.getString(it) } }, strict)
        }
    }
}
