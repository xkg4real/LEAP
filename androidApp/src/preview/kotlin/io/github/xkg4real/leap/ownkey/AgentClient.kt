package io.github.xkg4real.leap.ownkey

import io.github.xkg4real.leap.agent.AgentBrain
import io.github.xkg4real.leap.agent.AgentChat
import io.github.xkg4real.leap.agent.AgentStep
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.ToolCall
import io.github.xkg4real.leap.agent.ToolResult
import io.github.xkg4real.leap.agent.ToolSpec
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SentResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** 비서가 쓰는 모델 하나. 요청의 틀, 한도와 요금은 모두 ml/requests.json에서 온다. */
internal class AgentModel(json: JSONObject) {
    val name: String = json.getString("name")
    private val body = json.getJSONObject("body")
    /** 토큰 100만 개에 드는 달러. */
    private val priceIn = json.getDouble("price_in")
    private val priceRead = json.getDouble("price_read")
    private val priceWrite = json.getDouble("price_write")
    private val priceOut = json.getDouble("price_out")
    private val long = json.optJSONObject("long")

    fun body(instructions: String, tools: JSONArray, messages: JSONArray): ByteArray =
        body.filled(mapOf("{{instructions}}" to instructions, "{{tools}}" to tools, "{{messages}}" to messages))

    fun cost(used: Used): Double {
        val over = long?.takeIf { used.fresh + used.read + used.written > it.getInt("over") }
        val input = used.fresh * priceIn + used.read * priceRead + used.written * priceWrite
        return (input * (over?.getDouble("in") ?: 1.0) + used.out * priceOut * (over?.getDouble("out") ?: 1.0)) / 1e6
    }

    /** 같은 일을 시켰을 때 [other]보다 몇 배나 드는지. */
    fun times(other: AgentModel) = Math.round(priceOut / other.priceOut)
}

/** 회사가 알려 준 토큰 수. [fresh]는 캐시에서 읽지도, 캐시에 쓰지도 않은 입력이다. */
internal class Used(val fresh: Int, val read: Int, val written: Int, val out: Int)

/** [cost]가 null이면 회사가 사용량을 알려 주지 않은 것이다. */
internal class AgentReply(val json: JSONObject, val cost: Double?)

/** 비서의 요청 하나를 보낸다. 다시 보내지 않으며, 보내도 되는지는 부르는 쪽이 본다. */
internal class AgentPost(private val https: Https = Https()) {
    suspend fun send(model: VendorModel, agent: AgentModel, key: String, body: ByteArray, millis: Long): AgentReply = withContext(Dispatchers.IO) {
        val reply = https.send(model, key, body, millis, millis.toInt(), MAX_REPLY)
        if (reply.status != 200) throw failure(model.company, agent.name, reply)
        if (reply.large) throw VendorException("답이 너무 길어 받지 못했어요. 요금은 나갔을 수 있어요.", billed = true)
        try {
            val json = JSONObject(reply.body ?: throw VendorException(STRANGE, billed = true))
            AgentReply(json, json.optJSONObject("usage")?.let(model.wire::used)?.let(agent::cost))
        } catch (_: JSONException) {
            throw VendorException(STRANGE, billed = true)
        }
    }

    private companion object { const val MAX_REPLY = 1024 * 1024 }
}

/** 연결한 회사의 모델. 키와 동의는 [line]이 지키고 여기서는 말의 형식만 바꾼다. */
internal class AgentClient(
    private val line: AgentLine, private val sent: SentLog, private val now: () -> Long = System::currentTimeMillis,
    /** 보낸 내역에 질문 대신 적을 제목. 앱이 시킨 일에 쓴다. */
    private val title: String? = null,
) : AgentBrain {
    override fun open(instructions: String, tools: List<ToolSpec>, before: List<Said>, daily: Boolean): AgentChat = Talk(instructions, tools, before, daily)

    private inner class Talk(private val instructions: String, tools: List<ToolSpec>, before: List<Said>, private val daily: Boolean) : AgentChat {
        private val wire = line.vendor.wire
        private val tools = wire.tools(tools)
        /** 주고받은 것 전부. 뒤에 붙이기만 한다. 앞을 고치면 회사가 요청을 거절하고, 캐시를 다시 쓰느라 요금도 더 든다. */
        private val messages = JSONArray()
        /** 모델 쪽에 둘 수 없는 앞의 말. 다음에 사용자 쪽에서 하는 말에 붙인다. */
        private val aside = mutableListOf<String>()
        private var entry: Long? = null

        init {
            for (said in before) if (said.mine) hear(said.text) else {
                val text = said.text.ifBlank { "앱이 답함" }
                // 먼저 살펴본 답이나 여섯 번에서 잘린 말이 맨 앞일 수 있다. 회사는 사용자의 말로 시작하는 대화만 받는다.
                if (messages.length() == 0) aside += "앞서 보여 준 답: $text" else messages.put(wire.message(mine = false, listOf(text)))
                // 카드의 글은 모델이 한 말이 아니다.
                said.cardText()?.let(aside::add)
            }
        }

        private fun hear(text: String) {
            messages.put(wire.message(mine = true, aside + text))
            aside.clear()
        }

        override suspend fun say(text: String, millis: Long): AgentStep {
            hear(text)
            return ask(title ?: if (daily) DAILY else text, emptyMap(), millis)
        }

        override suspend fun answer(results: List<ToolResult>, note: String?, millis: Long): AgentStep {
            wire.results(results, note).forEach(messages::put)
            val kinds = mutableMapOf<String, Int>()
            for (result in results) for ((kind, count) in result.kinds) kinds[kind] = (kinds[kind] ?: 0) + count
            return ask(null, kinds, millis)
        }

        private suspend fun ask(question: String?, kinds: Map<String, Int>, millis: Long): AgentStep {
            val until = System.nanoTime() + millis * 1_000_000
            fun left() = (until - System.nanoTime()) / 1_000_000
            val body = withContext(Dispatchers.Default) { line.agent.body(instructions, tools, messages) }
            var again = false
            while (true) {
                line.check()
                if (!note(question, if (again) emptyMap() else kinds)) return AgentStep.Stopped(NOT_NOTED)
                try {
                    val reply = line.send(body, left().coerceAtLeast(1))
                    val step = wire.step(reply.json)
                    if (step !is AgentStep.Stopped) {
                        wire.received(reply.json).objects().forEach(messages::put)
                        // 매일 살펴보기와 해지는 글이 아니라 도구를 부르며 끝난다.
                        entry?.let { id -> onDisk { sent.finish(id, SentResult.ANSWERED) } }
                    }
                    return step
                } catch (e: VendorException) {
                    if (again || !e.busy || left() < WAIT + ENOUGH) return AgentStep.Stopped(e.message)
                    again = true
                    delay(WAIT)
                } catch (_: JSONException) {
                    return AgentStep.Stopped(STRANGE)
                }
            }
        }

        /** 보내기 전에 적는다. 적지 못하면 보내지 않는다. */
        private suspend fun note(question: String?, kinds: Map<String, Int>): Boolean = onDisk {
            val id = entry
            if (id == null) entry = sent.start(question.orEmpty(), line.provider, now(), requests = 1) else sent.more(id, kinds)
        }

        private suspend fun onDisk(work: () -> Unit) = withContext(NonCancellable + Dispatchers.IO) { runCatching(work).isSuccess }
    }

    private companion object {
        const val DAILY = "오늘 먼저 살펴보기"
        const val NOT_NOTED = "보낸 내역을 적지 못해 보내지 않았어요. 개인정보 보호의 ‘외부 AI에 보낸 내역’을 확인해 주세요."
        /** 회사가 바쁠 때 쉬었다가 한 번만 다시 보낸다. 다시 보낸 답을 기다릴 시간이 없으면 보내지 않는다. */
        const val WAIT = 2_000L
        const val ENOUGH = 20_000L
    }
}

private fun Said.cardText(): String? = if (cards.isEmpty()) null else buildString {
    append("앞의 답에 붙은 확인 카드. 앱이 쓴 내용이에요.")
    for (card in cards) append("\n- ").append(card.title).append(card.rows.joinToString("") { (name, value) -> ", $name $value" })
    state?.let { append("\n상태: ").append(it) }
}

private const val REFUSED = "AI가 이 질문에는 답하지 않겠다고 했어요."
private const val CUT = "AI의 답이 길어 끝까지 받지 못했어요."

/** 회사마다 다른 말의 형식. 받은 것은 고치지 않고 그대로 되돌려 보낸다. */
private sealed interface Wire {
    fun tools(specs: List<ToolSpec>): JSONArray
    fun message(mine: Boolean, texts: List<String>): JSONObject
    fun results(results: List<ToolResult>, note: String?): List<JSONObject>
    fun step(json: JSONObject): AgentStep
    /** 다음 요청에 붙일 것. */
    fun received(json: JSONObject): JSONArray
    fun used(usage: JSONObject): Used?
}

private val VendorModel.wire: Wire get() = when (id) {
    "luna" -> ResponsesWire
    "haiku" -> MessagesWire
    else -> throw IllegalArgumentException()
}

private fun says(text: String) = if (text.isBlank()) AgentStep.Stopped(STRANGE) else AgentStep.Says(text)
private fun calls(calls: List<ToolCall>) = if (calls.isEmpty()) AgentStep.Stopped(STRANGE) else AgentStep.Calls(calls)
private fun text(type: String, text: String) = JSONObject().put("type", type).put("text", text)

/** Anthropic Messages. */
private data object MessagesWire : Wire {
    /** 모델 5.5까지는 비울 수 있는 자리가 모두 합해 이보다 많으면 요청을 거절한다. */
    private const val MAX_UNIONS = 16

    /** 엄격한 형식은 한도까지만 켠다. 나머지 도구의 인자도 앱이 어차피 믿지 않고 읽는다. */
    override fun tools(specs: List<ToolSpec>): JSONArray {
        var room = MAX_UNIONS
        return JSONArray(specs.map { spec ->
            val schema = JSONObject(spec.schema)
            val unions = unions(schema)
            val tool = JSONObject().put("name", spec.name).put("description", spec.description).put("input_schema", schema)
            if (unions > room) tool else tool.put("strict", true).also { room -= unions }
        })
    }

    private fun unions(value: Any?): Int = when (value) {
        is JSONObject -> (if (value.has("anyOf") || value.opt("type") is JSONArray) 1 else 0) + value.keys().asSequence().sumOf { unions(value.get(it)) }
        is JSONArray -> List(value.length()) { unions(value.get(it)) }.sum()
        else -> 0
    }

    private fun turn(role: String, content: Any) = JSONObject().put("role", role).put("content", content)

    override fun message(mine: Boolean, texts: List<String>) = turn(if (mine) "user" else "assistant", JSONArray(texts.map { text("text", it) }))

    override fun results(results: List<ToolResult>, note: String?) = listOf(turn("user", JSONArray(results.map {
        JSONObject().put("type", "tool_result").put("tool_use_id", it.id).put("content", it.content).apply { if (it.failed) put("is_error", true) }
    } + listOfNotNull(note?.let { text("text", it) }))))

    override fun step(json: JSONObject): AgentStep {
        fun blocks(type: String) = json.getJSONArray("content").objects().filter { it.getString("type") == type }
        return when (json.optString("stop_reason")) {
            "tool_use" -> calls(blocks("tool_use").map { ToolCall(it.getString("id"), it.getString("name"), it.getJSONObject("input").toString()) })
            "end_turn" -> says(blocks("text").joinToString("") { it.getString("text") })
            "refusal" -> AgentStep.Stopped(REFUSED)
            "max_tokens", "model_context_window_exceeded" -> AgentStep.Stopped(CUT)
            else -> AgentStep.Stopped(STRANGE)
        }
    }

    override fun received(json: JSONObject) = JSONArray().put(turn("assistant", json.getJSONArray("content")))

    override fun used(usage: JSONObject) = if (!usage.has("input_tokens") || !usage.has("output_tokens")) null else
        Used(usage.getInt("input_tokens"), usage.optInt("cache_read_input_tokens"), usage.optInt("cache_creation_input_tokens"), usage.getInt("output_tokens"))
}

/** OpenAI Responses. */
private data object ResponsesWire : Wire {
    override fun tools(specs: List<ToolSpec>) = JSONArray(specs.map {
        JSONObject().put("type", "function").put("name", it.name).put("description", it.description).put("parameters", JSONObject(it.schema)).put("strict", true)
    })

    override fun message(mine: Boolean, texts: List<String>) = JSONObject().put("role", if (mine) "user" else "assistant").put("content", texts.joinToString("\n\n"))

    override fun results(results: List<ToolResult>, note: String?) = results.map {
        JSONObject().put("type", "function_call_output").put("call_id", it.id).put("output", it.content)
    } + listOfNotNull(note?.let { message(mine = true, listOf(it)) })

    override fun step(json: JSONObject): AgentStep {
        val cut = json.optJSONObject("incomplete_details")?.optString("reason")
        if (json.optString("status") != "completed") return AgentStep.Stopped(if (cut == "max_output_tokens") CUT else if (cut == "content_filter") REFUSED else STRANGE)
        val output = json.getJSONArray("output").objects()
        // 하고 있는 일을 알리는 말은 답이 아니다.
        val parts = output.filter { it.getString("type") == "message" && it.optString("phase") != "commentary" }.flatMap { it.getJSONArray("content").objects() }
        val calls = output.filter { it.getString("type") == "function_call" }
        return when {
            parts.any { it.getString("type") == "refusal" } -> AgentStep.Stopped(REFUSED)
            calls.isNotEmpty() -> AgentStep.Calls(calls.map { ToolCall(it.getString("call_id"), it.getString("name"), it.getString("arguments")) })
            else -> says(parts.filter { it.getString("type") == "output_text" }.joinToString("") { it.getString("text") })
        }
    }

    override fun received(json: JSONObject): JSONArray = json.getJSONArray("output")

    override fun used(usage: JSONObject): Used? {
        if (!usage.has("input_tokens") || !usage.has("output_tokens")) return null
        // 여기서는 캐시에서 읽고 쓴 것까지 모두 더한 수를 입력으로 센다.
        val details = usage.optJSONObject("input_tokens_details")
        val read = details?.optInt("cached_tokens") ?: 0
        val written = details?.optInt("cache_write_tokens") ?: 0
        return Used((usage.getInt("input_tokens") - read - written).coerceAtLeast(0), read, written, usage.getInt("output_tokens"))
    }
}
