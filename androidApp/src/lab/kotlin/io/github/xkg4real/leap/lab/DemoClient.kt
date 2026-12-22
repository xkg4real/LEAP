package io.github.xkg4real.leap.lab

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.io.InputStreamReader
import java.io.Reader
import java.io.StringReader
import java.net.CookieHandler
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.nio.charset.CharacterCodingException

internal enum class DemoTopic { BUDGET, CANCEL, PRIORITY }
internal enum class DemoSource(val id: String, val label: String) {
    MOCK("mock", "PC 서버 · 모의 응답"),
    MISTRAL("mistral", "Mistral 5 Flash · 안내 선택"),
    MISTRAL_SMALL("mistral-small", "Mistral Small 4 · 안내 선택"),
}
internal enum class DemoFailure { PAIRING, LIMIT, UNAVAILABLE, INVALID, NETWORK, AUTH, MODEL, BILLING }
internal class DemoException(val reason: DemoFailure) : Exception()

private fun invalid(): Nothing = throw DemoException(DemoFailure.INVALID)

/** The lab accepts topic IDs only. The paired development machine is reached through adb reverse. */
internal class DemoClient(private val port: Int = 8787, private val readTimeoutMs: Int = 45_000) {
    suspend fun stream(
        pairing: String,
        topic: DemoTopic,
        onStart: (DemoSource) -> Unit,
        onDelta: (String) -> Unit,
    ) {
        if (pairing.length != 8 || pairing.any { it !in '0'..'9' }) throw DemoException(DemoFailure.PAIRING)
        // Keep the original gateway schema without ever sending a previous question.
        val body = """{"topic":"${topic.name.lowercase()}","history":[]}""".encodeToByteArray()
        val caller = currentCoroutineContext().minusKey(Job)
        withTimeoutOrNull(90_000) {
            withContext(Dispatchers.IO) {
                // Never inherit a process-wide cookie jar or change its settings for other code.
                if (CookieHandler.getDefault() != null) throw DemoException(DemoFailure.UNAVAILABLE)
                val url = URL("http://127.0.0.1:$port/v1/demo")
                val connection = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
                // Interrupt blocked reads on cancellation. Disconnect also runs on IO on normal exit.
                val closer = launch(start = CoroutineStart.UNDISPATCHED) {
                    try { awaitCancellation() } finally { connection.disconnect() }
                }
                try {
                    connection.apply {
                        requestMethod = "POST"
                        doOutput = true
                        useCaches = false
                        instanceFollowRedirects = false
                        connectTimeout = 4_000
                        readTimeout = readTimeoutMs
                        setFixedLengthStreamingMode(body.size)
                        setRequestProperty("Authorization", "Bearer $pairing")
                        setRequestProperty("Content-Type", "application/json")
                        setRequestProperty("Accept", "application/x-ndjson")
                        setRequestProperty("Accept-Encoding", "identity")
                        setRequestProperty("Cache-Control", "no-store")
                        setRequestProperty("User-Agent", "LEAP-Lab")
                    }
                    connection.outputStream.use { it.write(body) }
                    when (connection.responseCode) {
                        200 -> Unit
                        401 -> throw DemoException(DemoFailure.PAIRING)
                        429 -> throw DemoException(DemoFailure.LIMIT)
                        else -> throw DemoException(DemoFailure.UNAVAILABLE)
                    }
                    if (!connection.contentType?.substringBefore(';')?.trim().equals("application/x-ndjson", true)) invalid()
                    if (connection.contentEncoding?.equals("identity", ignoreCase = true) == false) invalid()
                    InputStreamReader(connection.inputStream, Charsets.UTF_8.newDecoder()).buffered().use { reader ->
                        reader.receive(
                            { withContext(caller) { onStart(it) } },
                            { withContext(caller) { onDelta(it) } },
                        )
                    }
                } catch (error: DemoException) {
                    // A cancelled read may also look like a truncated final frame.
                    currentCoroutineContext().ensureActive()
                    throw error
                } catch (error: IOException) {
                    currentCoroutineContext().ensureActive()
                    if (error is CharacterCodingException) invalid()
                    throw DemoException(DemoFailure.UNAVAILABLE)
                } finally {
                    closer.cancel()
                }
            }
        } ?: throw DemoException(DemoFailure.UNAVAILABLE)
    }

    private suspend fun Reader.receive(start: suspend (DemoSource) -> Unit, delta: suspend (String) -> Unit) {
        var started = false
        var length = 0
        var hasText = false
        repeat(128) {
            currentCoroutineContext().ensureActive()
            val record = nextRecord()
            when (record["type"]) {
                "start" -> {
                    if (started || record.size != 2) invalid()
                    val source = DemoSource.entries.firstOrNull { it.id == record["source"] } ?: invalid()
                    started = true
                    start(source)
                }
                "delta" -> {
                    if (!started || record.size != 2) invalid()
                    val text = record["text"] ?: invalid()
                    length += text.length
                    if (text.isEmpty() || length > 2048 || text.any { ch ->
                        ch != '\n' && (ch.isISOControl() || ch.isSurrogate() || ch.category == CharCategory.FORMAT)
                    }) invalid()
                    if (text.isNotBlank()) hasText = true
                    delta(text)
                }
                "done" -> if (record.size == 1 && hasText && read() == -1) return else invalid()
                "error" -> if (started && record.size == 2 && record["code"] == "upstream") {
                    throw DemoException(DemoFailure.UNAVAILABLE)
                } else invalid()
                else -> invalid()
            }
        }
        invalid()
    }

    // Bound each line before decoding it. Reject duplicate keys, non-strings and trailing JSON.
    private fun Reader.nextRecord(): Map<String, String> {
        val line = StringBuilder()
        var escaped = false
        var hexDigits = 0
        while (true) {
            val ch = read()
            if (ch == -1) invalid()
            if (ch == '\n'.code) break
            if (line.length >= 4096) invalid()
            val char = ch.toChar()
            // Android's JsonReader also accepts unknown backslash escapes.
            when {
                hexDigits > 0 -> {
                    if (char !in "0123456789abcdefABCDEF") invalid()
                    hexDigits--
                }
                escaped -> {
                    if (char !in "\"\\/bfnrtu") invalid()
                    if (char == 'u') hexDigits = 4
                    escaped = false
                }
                char == '\\' -> escaped = true
            }
            line.append(char)
        }
        if (escaped || hexDigits != 0) invalid()
        val fields = mutableMapOf<String, String>()
        try {
            JsonReader(StringReader(line.toString())).use { json ->
                json.beginObject()
                while (json.hasNext()) {
                    val key = json.nextName()
                    if (fields.size == 2 || key in fields || json.peek() != JsonToken.STRING) invalid()
                    fields[key] = json.nextString()
                }
                json.endObject()
                if (json.peek() != JsonToken.END_DOCUMENT) invalid()
            }
        } catch (_: IOException) {
            invalid()
        } catch (_: IllegalStateException) {
            invalid()
        } catch (_: NumberFormatException) {
            invalid()
        }
        return fields
    }
}
