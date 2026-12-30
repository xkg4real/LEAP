package io.github.xkg4real.leap.ownkey

import android.util.JsonReader
import android.util.JsonToken
import io.github.xkg4real.leap.assistant.ExamSentence
import io.github.xkg4real.leap.assistant.RecordCode
import io.github.xkg4real.leap.assistant.RouteResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.io.StringReader

/** One of the 1.0 candidates. The request itself comes from ml/requests.json, which ml/export.py writes. */
internal class VendorModel(json: JSONObject) {
    val id: String = json.getString("id")
    val name: String = json.getString("name")
    val company: String = json.getString("company")
    val url: String = json.getString("url")
    val prefix: String = json.getString("prefix")
    private val priceIn = json.getDouble("price_in")
    private val priceOut = json.getDouble("price_out")
    private val headers = json.getJSONObject("headers")
    private val body = json.getJSONObject("body")
    private val recordBody = json.getJSONObject("record_body")
    /** 비서가 쓰는 모델. 앞이 기본이고 뒤가 ‘꼼꼼하게’다. */
    val agents = json.getJSONArray("agent").let { list -> List(list.length()) { AgentModel(list.getJSONObject(it)) } }

    init { require(url.startsWith("https://")) }

    /** USD, from the list price per million tokens. The bill of the vendor is what counts. */
    fun cost(tokensIn: Int, tokensOut: Int) = (tokensIn * priceIn + tokensOut * priceOut) / 1e6
    fun headers(key: String) = headers.keys().asSequence().associateWith { headers.getString(it).replace("{{key}}", key) }
    fun body(question: String): ByteArray = body.filled(mapOf("{{question}}" to question))
    fun recordBody(masked: String): ByteArray = recordBody.filled(mapOf("{{question}}" to masked))
}

/** 요청의 틀에서 빈자리만 채운다. */
internal fun JSONObject.filled(blanks: Map<String, Any>): ByteArray {
    fun fill(value: Any): Any = when (value) {
        is JSONObject -> JSONObject().also { copy -> value.keys().forEach { copy.put(it, fill(value.get(it))) } }
        is JSONArray -> JSONArray(List(value.length()) { fill(value.get(it)) })
        is String -> blanks[value] ?: value
        else -> value
    }
    return fill(this).toString().encodeToByteArray()
}

internal class ExamQuestion(val text: String, val expected: RouteResult.Found)

/** Everything the app can send: two models with their request formats, and synthetic questions and records with their answers. */
internal class RequestSpec(json: String) {
    private val root = JSONObject(json)
    private val codes = root.getJSONObject("codes").let { all ->
        all.keys().asSequence().associateWith { name -> all.getJSONArray(name).strings().toSet() }
    }
    val models = root.getJSONArray("models").let { list -> List(list.length()) { VendorModel(list.getJSONObject(it)) } }
    val questions = root.getJSONArray("questions").let { list ->
        List(list.length()) {
            val (intent, service, period, text) = list.getJSONArray(it).strings()
            ExamQuestion(text, RouteResult.Found(intent, service, period))
        }
    }

    val sentences = root.getJSONArray("sentences").let { list ->
        List(list.length()) {
            val (user, text, want, unsaid) = list.getJSONArray(it).strings()
            ExamSentence(user, text, want, unsaid)
        }
    }

    /** Only three codes from the closed lists. Anything else is not an answer. */
    fun parse(text: String): RouteResult.Found? = read(text) {
        val found = mutableMapOf<String, String>()
        fields("intent", "service", "period") { name -> found[name] = string().also { require(it in codes.getValue(name)) } }
        RouteResult.Found(found.getValue("intent"), found.getValue("service"), found.getValue("period"))
    }

    /** Records name an amount or a date by its mark. A value, an unknown word or a missing field voids the whole answer. */
    fun parseRecords(text: String): List<RecordCode>? = read(text) {
        val records = mutableListOf<RecordCode>()
        fields("records") {
            beginArray()
            while (hasNext()) {
                val found = mutableMapOf<String, String>()
                var trial = false
                fields("act", "kind", "name", "amount", "change", "date", "every", "trial") { name ->
                    if (name == "trial") trial = nextBoolean() else {
                        require(name in RECORD_FIELDS)
                        found[name] = string()
                    }
                }
                records += requireNotNull(RECORD_FIELDS.map(found::getValue).let { (act, kind, name, amount, change, date, every) ->
                    RecordCode.of(act, kind, name, amount, change, date, every, trial)
                })
            }
            endArray()
        }
        records.also { require(it.size <= RecordCode.MAX) }
    }

    private fun <T> read(text: String, body: JsonReader.() -> T): T? = try {
        JsonReader(StringReader(text)).use { json -> json.body().also { require(json.peek() == JsonToken.END_DOCUMENT) } }
    } catch (_: IOException) { null } catch (_: IllegalStateException) { null } catch (_: IllegalArgumentException) { null } catch (_: NoSuchElementException) { null }

    private companion object { val RECORD_FIELDS = listOf("act", "kind", "name", "amount", "change", "date", "every") }
}

// Require each field exactly once. Discard all free-form model text.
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

private fun JsonReader.string(): String {
    require(peek() == JsonToken.STRING)
    return nextString()
}

private operator fun <T> List<T>.component6() = get(5)
private operator fun <T> List<T>.component7() = get(6)
private fun JSONArray.strings() = List(length()) { getString(it) }
internal fun JSONArray.objects() = List(length()) { getJSONObject(it) }

private val blank = Regex("\\s+")

/** Undo paste accidents with only one possible reading. Keep the same rule as clean_key in ml/vendors.py. */
internal fun cleanKey(raw: String): String {
    val parts = raw.split(blank).map { part -> part.filter { it in '!'..'~' || it.isLetterOrDigit() }.trim('"', '\'') }.filter { it.isNotEmpty() }
    val key = if (parts.toSet().size == 1) parts[0] else parts.joinToString(" ")
    val size = (20..key.length / 2).firstOrNull { key.length % it == 0 && key == key.take(it).repeat(key.length / it) }
    return if (size == null) key else key.take(size)
}

/** Name a mistake that cleanKey cannot undo, without showing any part of the key. */
internal fun keyProblem(model: VendorModel, key: String): String? = when {
    key.any { it !in '!'..'~' } -> "키에 공백이나 한글이 섞여 있어요. 키만 다시 붙여 넣어 주세요."
    "admin" in key.take(16) -> "관리자용 키예요. 일반 API 키를 넣어 주세요."
    model.prefix == "sk-" && key.startsWith("sk-ant-") -> "Anthropic 키예요. 뒤로 가서 Claude를 고르거나 OpenAI 키를 넣어 주세요."
    !key.startsWith(model.prefix) -> "${model.company} 키는 ${model.prefix}로 시작해요. 다른 값을 복사하지 않았는지 확인해 주세요."
    key.length < 20 -> "키가 너무 짧아요. 끝까지 복사했는지 확인해 주세요."
    key.length > 512 -> "키가 너무 길어요. 다른 값이 함께 복사되지 않았는지 확인해 주세요."
    else -> null
}

/** [message] is safe to show: it never contains the key, the question or text from the vendor. */
internal class VendorException(
    override val message: String,
    /** 회사가 일을 마쳤을 수 있어 요금이 얼마인지 알 수 없다. */
    val billed: Boolean = false,
    /** 회사가 바빴다. 같은 요청이 잠시 뒤에는 될 수 있다. */
    val busy: Boolean = false,
) : Exception(message)

internal const val STRANGE = "답의 형식이 예상과 달라 쓰지 않았어요. 요금은 나갔을 수 있어요."

/** 회사에 한 번 보낸다. 답을 받지 못한 까닭은 화면에 보여도 되는 말로 바꾼다. */
internal suspend fun Https.send(model: VendorModel, key: String, body: ByteArray, millis: Long, readMillis: Int, maxBytes: Int = MAX_BYTES): HttpsReply {
    val late = "제때 답이 오지 않았어요. 처리됐다면 요금이 나갔을 수 있어요."
    return try {
        withTimeoutOrNull(millis) { post(model.url, model.headers(key), body, readMillis, maxBytes) } ?: throw VendorException(late, billed = true)
    } catch (e: HttpsException) {
        throw when (e.why) {
            HttpsFailure.COOKIES -> VendorException("이 앱의 통신 설정이 바뀌어 보내지 않았어요.")
            HttpsFailure.LATE -> VendorException(late, e.sent)
            HttpsFailure.OFFLINE -> VendorException("${model.company}에 연결하지 못했어요. 인터넷 연결을 확인해 주세요.", e.sent)
        }
    }
}

/** 회사가 돌려준 오류를 화면에 보일 말로 바꾼다. */
internal fun failure(company: String, name: String, reply: HttpsReply): VendorException {
    val broke = reply.code == "insufficient_quota"
    val reason = when (reply.status) {
        400, 404, 422 -> "${company}가 요청을 거절했어요. 키의 모델 사용 권한과 API 크레딧을 확인해 주세요."
        401 -> "키가 맞지 않아요. 폐기했거나 일부만 복사한 키인지 확인해 주세요."
        402 -> "API 크레딧이 없어요. $company 사이트에서 충전해 주세요."
        403 -> "이 키로는 ${name}을 쓸 수 없어요. $company 사이트에서 키 권한을 확인해 주세요."
        429 -> if (broke) "API 크레딧이 없어요. $company 사이트에서 충전해 주세요."
            else "호출 한도를 넘었어요. 잠시 뒤 다시 시도해 주세요."
        else -> return VendorException("$company 서버가 답하지 못했어요. 잠시 뒤 다시 시도해 주세요. (오류 ${reply.status})", busy = reply.status >= 500)
    }
    return VendorException(reason + " (오류 ${reply.status}${if (reply.code.isEmpty()) "" else ", ${reply.code}"})", busy = reply.status == 429 && !broke)
}

/** [value] is null when the reply does not follow the agreed form. It was billed all the same. */
internal class VendorAnswer<out T>(val value: T?, val cost: Double, val millis: Long)

/** One explicit request, never repeated, with the user's own key and one sentence that was shown first or came with the app. */
internal class VendorClient(
    private val spec: RequestSpec,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
    private val https: Https = Https(),
) {
    suspend fun ask(model: VendorModel, key: String, question: String) = send(model, key, model.body(question), spec::parse)
    suspend fun record(model: VendorModel, key: String, masked: String) = send(model, key, model.recordBody(masked), spec::parseRecords)

    private suspend fun <T> send(model: VendorModel, key: String, body: ByteArray, parse: (String) -> T?): VendorAnswer<T> = withContext(Dispatchers.IO) {
        val started = clock()
        val reply = https.send(model, key, body, TIMEOUT, READ_TIMEOUT)
        if (reply.status != 200) throw failure(model.company, model.name, reply)
        val millis = clock() - started
        try {
            read(model, JSONObject(requireNotNull(reply.body)), millis, parse)
        } catch (_: JSONException) {
            throw VendorException(STRANGE, billed = true)
        } catch (_: IllegalArgumentException) {
            throw VendorException(STRANGE, billed = true)
        }
    }

    private fun <T> read(model: VendorModel, json: JSONObject, millis: Long, parse: (String) -> T?): VendorAnswer<T> {
        val parts = when (model.id) {
            "luna" -> {
                require(json.getString("status") == "completed")
                json.getJSONArray("output").objects().filter { it.getString("type") == "message" }
                    .flatMap { it.getJSONArray("content").objects() }.filter { it.getString("type") == "output_text" }
            }
            "haiku" -> {
                require(json.getString("stop_reason") == "end_turn")
                json.getJSONArray("content").objects().filter { it.getString("type") == "text" }
            }
            else -> throw IllegalArgumentException()
        }
        val usage = json.getJSONObject("usage")
        return VendorAnswer(parse(parts.joinToString("") { it.getString("text") }),
            model.cost(usage.getInt("input_tokens"), usage.getInt("output_tokens")), millis)
    }

    private companion object {
        const val TIMEOUT = 18_000L // The conversation itself gives up after 20 seconds.
        const val READ_TIMEOUT = 15_000
    }
}
