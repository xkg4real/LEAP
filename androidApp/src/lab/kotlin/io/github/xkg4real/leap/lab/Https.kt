package io.github.xkg4real.leap.lab

import android.util.JsonReader
import android.util.JsonToken
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.net.ssl.HttpsURLConnection

/** [body] is null unless the reply is a complete JSON document of an acceptable size. [code] names an error. */
internal class HttpsReply(val status: Int, val body: String?, val code: String = "")

private const val MAX_BYTES = 64 * 1024
private val errorCode = Regex("[A-Za-z_]{3,48}")

/** One HTTPS request without redirects, cache or retry. Cancelling the caller closes the connection. */
internal suspend fun HttpsURLConnection.postJson(headers: Map<String, String>, body: ByteArray, readMillis: Int): HttpsReply = coroutineScope {
    val connection = this@postJson
    val closer = launch(start = CoroutineStart.UNDISPATCHED) {
        try { awaitCancellation() } finally { connection.disconnect() }
    }
    try {
        instanceFollowRedirects = false
        useCaches = false
        connectTimeout = 8_000
        readTimeout = readMillis
        requestMethod = "POST"
        doOutput = true
        setFixedLengthStreamingMode(body.size)
        setRequestProperty("Content-Type", "application/json")
        setRequestProperty("Accept", "application/json")
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Cache-Control", "no-store")
        // The default value names the phone model and its build.
        setRequestProperty("User-Agent", "LEAP-Lab")
        headers.forEach(::setRequestProperty)
        currentCoroutineContext().ensureActive()
        outputStream.use { it.write(body) }
        val status = responseCode
        if (status != 200) return@coroutineScope HttpsReply(status, null, errorStream?.use { readError(it) }.orEmpty())
        val json = contentType?.substringBefore(';')?.trim().equals("application/json", true) &&
            contentEncoding?.equals("identity", true) != false
        HttpsReply(status, if (json) inputStream.use { it.text() } else null)
    } finally {
        closer.cancel()
    }
}

private suspend fun InputStream.text(): String? {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        currentCoroutineContext().ensureActive()
        val n = read(buffer)
        if (n == -1) break
        if (bytes.size() + n > MAX_BYTES) return null
        bytes.write(buffer, 0, n)
    }
    return try {
        bytes.toByteArray().decodeToString(throwOnInvalidSequence = true)
    } catch (_: CharacterCodingException) {
        null
    }
}

// Same rule as ml/vendors.py. Some vendors repeat part of the key in the message, so only a short name may pass.
private suspend fun readError(stream: InputStream): String {
    val detail = runCatching { JSONObject(stream.text().orEmpty()).getJSONObject("error") }.getOrNull() ?: return ""
    currentCoroutineContext().ensureActive()
    return listOf("code", "type", "status").firstNotNullOfOrNull { name ->
        (detail.opt(name) as? String)?.takeIf(errorCode::matches)
    }.orEmpty()
}

// Require each field exactly once. Discard all free-form model text.
internal fun JsonReader.fields(vararg required: String, read: JsonReader.(String) -> Unit) {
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

internal fun JsonReader.string(): String {
    require(peek() == JsonToken.STRING)
    return nextString()
}
