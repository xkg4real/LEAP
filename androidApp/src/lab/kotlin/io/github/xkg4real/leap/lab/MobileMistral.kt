package io.github.xkg4real.leap.lab

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.StringReader
import java.net.CookieHandler
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal enum class MobileModel(val label: String, val id: String, val effort: String, val source: DemoSource) {
    FLASH("Mistral 5 Flash", "mistral-5-0-flash", "low", DemoSource.MISTRAL),
    SMALL("Mistral Small 4", "mistral-small-2603", "none", DemoSource.MISTRAL_SMALL),
}

private const val TOOL = "select_demo_tip"
private const val MAX_BYTES = 64 * 1024

// Keep the same closed set as server/fixture.py. Neither a ledger nor a question string can enter the request.
private class Menu(val instruction: String, val tips: Map<String, String>)
private fun menu(topic: DemoTopic): Menu = when (topic) {
    DemoTopic.BUDGET -> Menu("정기지출을 뺀 금액을 해석할 때 주의할 점을 고르세요.", mapOf(
        "account_balance" to "실제 계좌 잔액은 은행 앱에서 확인하세요.",
        "variable_expenses" to "식비와 교통비 같은 변동 지출도 고려하세요.",
    ))
    DemoTopic.CANCEL -> Menu("구독 해지를 검토할 때 먼저 확인할 사항을 고르세요.", mapOf(
        "billing_channel" to "영수증에서 청구한 곳을 확인한 뒤 그곳에서 해지 절차를 확인하세요.",
        "end_date" to "다음 결제일과 이용 종료일을 먼저 확인하세요.",
    ))
    DemoTopic.PRIORITY -> Menu("매월 반복되는 비용을 줄이기 위한 첫 단계를 고르세요.", mapOf(
        "usage_review" to "최근 이용 빈도와 가족이 함께 쓰는지도 확인하세요.",
        "discount_terms" to "요금제 변경 전에 약정 기간과 결합 할인이 유지되는지 확인하세요.",
    ))
}

private fun Menu.request(model: MobileModel): ByteArray {
    val schema = JSONObject().put("type", "object").put("additionalProperties", false)
        .put("required", JSONArray().put("tip"))
        .put("properties", JSONObject().put("tip", JSONObject().put("type", "string").put("enum", JSONArray(tips.keys))))
    val function = JSONObject().put("name", TOOL).put("parameters", schema)
        .put("description", "목록에서 가장 도움이 될 안내 한 가지를 고르세요.")
    return JSONObject().put("model", model.id).put("reasoning_effort", model.effort)
        .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", instruction)))
        .put("tools", JSONArray().put(JSONObject().put("type", "function").put("function", function)))
        .put("tool_choice", "any").put("parallel_tool_calls", false).put("stream", false)
        .put("max_tokens", 1024).toString().encodeToByteArray()
}

internal fun validTestKey(key: String) = key.length in 16..256 && key.all { it in '!'..'~' }

/** Lab only. One explicit, non-retried HTTPS request using a tester's temporary token. */
internal class MobileMistral(
    private val connect: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection },
) {
    suspend fun select(key: String, model: MobileModel, topic: DemoTopic): String {
        if (!validTestKey(key)) throw DemoException(DemoFailure.AUTH)
        return withTimeoutOrNull(55_000) {
            withContext(Dispatchers.IO) {
                if (CookieHandler.getDefault() != null) throw DemoException(DemoFailure.NETWORK)
                val menu = menu(topic)
                val body = menu.request(model)
                try {
                    val connection = connect(URL("https://api.mistral.ai/v1/chat/completions"))
                    val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                        try { awaitCancellation() } finally { connection.disconnect() }
                    }
                    try {
                        connection.apply {
                            instanceFollowRedirects = false
                            useCaches = false
                            connectTimeout = 8_000
                            readTimeout = 40_000
                            requestMethod = "POST"
                            doOutput = true
                            setFixedLengthStreamingMode(body.size)
                            setRequestProperty("Content-Type", "application/json")
                            setRequestProperty("Accept", "application/json")
                            setRequestProperty("Accept-Encoding", "identity")
                            setRequestProperty("Cache-Control", "no-store")
                            setRequestProperty("Authorization", "Bearer $key")
                        }
                        currentCoroutineContext().ensureActive()
                        connection.outputStream.use { it.write(body) }
                        when (connection.responseCode) {
                            200 -> Unit
                            401, 403 -> throw DemoException(DemoFailure.AUTH)
                            402 -> throw DemoException(DemoFailure.BILLING)
                            429 -> throw DemoException(DemoFailure.LIMIT)
                            400, 404, 422 -> throw DemoException(DemoFailure.MODEL)
                            else -> throw DemoException(DemoFailure.NETWORK)
                        }
                        if (!connection.contentType?.substringBefore(';')?.trim().equals("application/json", true) ||
                            connection.contentEncoding?.equals("identity", true) == false
                        ) throw DemoException(DemoFailure.INVALID)
                        val bytes = ByteArrayOutputStream()
                        connection.inputStream.use { stream ->
                            val buffer = ByteArray(4096)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val n = stream.read(buffer)
                                if (n == -1) break
                                if (bytes.size() + n > MAX_BYTES) throw DemoException(DemoFailure.INVALID)
                                bytes.write(buffer, 0, n)
                            }
                        }
                        try {
                            val tip = readTip(bytes.toByteArray().decodeToString(throwOnInvalidSequence = true), model)
                            requireNotNull(menu.tips[tip])
                        } catch (_: Exception) {
                            currentCoroutineContext().ensureActive()
                            throw DemoException(DemoFailure.INVALID)
                        }
                    } finally {
                        closer.cancel()
                    }
                } catch (_: IOException) {
                    currentCoroutineContext().ensureActive()
                    throw DemoException(DemoFailure.NETWORK)
                } catch (_: SecurityException) {
                    throw DemoException(DemoFailure.NETWORK)
                }
            }
        } ?: throw DemoException(DemoFailure.NETWORK)
    }
}

// Require each field exactly once and a single tool call. Discard all free-form model text.
private fun JsonReader.fields(vararg required: String, read: JsonReader.(String) -> Unit) {
    val names = mutableSetOf<String>()
    beginObject()
    while (hasNext()) {
        val name = nextName()
        require(names.add(name))
        read(name)
    }
    endObject()
    require(names.containsAll(required.toList()))
}

private fun JsonReader.single(read: JsonReader.() -> Unit) {
    beginArray()
    read()
    endArray()
}

private fun JsonReader.expect(value: String) = require(peek() == JsonToken.STRING && nextString() == value)

private fun JsonReader.tip(): String {
    var tip = ""
    fields("tip") {
        require(it == "tip" && peek() == JsonToken.STRING)
        tip = nextString()
    }
    return tip
}

private fun JsonReader.function(): String {
    var tip = ""
    fields("name", "arguments") {
        when (it) {
            "name" -> expect(TOOL)
            "arguments" -> tip = if (peek() == JsonToken.STRING) {
                JsonReader(StringReader(nextString())).use { args ->
                    args.tip().also { require(args.peek() == JsonToken.END_DOCUMENT) }
                }
            } else tip()
            else -> skipValue()
        }
    }
    return tip
}

private fun JsonReader.message(): String {
    var tip = ""
    fields("role", "tool_calls") { name ->
        when (name) {
            "role" -> expect("assistant")
            "tool_calls" -> single {
                fields("type", "function") {
                    when (it) {
                        "type" -> expect("function")
                        "function" -> tip = function()
                        else -> skipValue()
                    }
                }
            }
            else -> skipValue()
        }
    }
    return tip
}

private fun readTip(body: String, model: MobileModel): String = JsonReader(StringReader(body)).use { json ->
    var tip = ""
    json.fields("model", "choices") { name ->
        when (name) {
            "error" -> error("provider error")
            "model" -> expect(model.id)
            "choices" -> single {
                fields("finish_reason", "message") {
                    when (it) {
                        "finish_reason" -> expect("tool_calls")
                        "message" -> tip = message()
                        else -> skipValue()
                    }
                }
            }
            else -> skipValue()
        }
    }
    require(json.peek() == JsonToken.END_DOCUMENT)
    tip
}
