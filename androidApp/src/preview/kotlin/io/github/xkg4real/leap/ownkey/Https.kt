package io.github.xkg4real.leap.ownkey

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.CookieHandler
import java.net.SocketTimeoutException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/** [body] is null unless the reply is a complete JSON document of an acceptable size. [code] names an error. */
internal class HttpsReply(
    val status: Int, val body: String?, val code: String = "",
    /** 너무 커서 끝까지 받지 않았다. */
    val large: Boolean = false,
)

internal enum class HttpsFailure {
    /** Cookies were turned on somewhere in the app, so nothing was sent. */
    COOKIES,
    /** No reply in time. The server may have received the request. */
    LATE,
    OFFLINE,
}

/** [sent]이면 요청을 다 보낸 뒤에 끊겼다. 회사는 답을 만들었을 수 있다. */
internal class HttpsException(val why: HttpsFailure, val sent: Boolean = false) : Exception()

internal const val MAX_BYTES = 64 * 1024
/** 앱이 스스로 연결하는 곳 전부. */
internal val HOSTS = setOf("api.openai.com", "api.anthropic.com")
private val errorCode = Regex("[A-Za-z_]{3,48}")

/**
 * The only file of the app that sends to a server. A test fails when any other file uses java.net or a socket. The cancellation
 * browser needs network_security.xml to trust the system's certificates for every site, so this file refuses other hosts itself.
 */
internal class Https(private val open: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection }) {
    suspend fun post(
        url: String, headers: Map<String, String>, body: ByteArray, readMillis: Int, maxBytes: Int = MAX_BYTES,
    ): HttpsReply = withContext(Dispatchers.IO) {
        val address = URL(url)
        require(address.protocol == "https" && address.host in HOSTS && address.port == -1)
        if (CookieHandler.getDefault() != null) throw HttpsException(HttpsFailure.COOKIES)
        var sent = false
        try {
            open(address).postJson(headers, body, readMillis, maxBytes) { sent = true }
        } catch (e: IOException) {
            // Closing the connection for a caller who left or waited too long fails the same way as having no internet.
            ensureActive()
            throw HttpsException(if (e is SocketTimeoutException) HttpsFailure.LATE else HttpsFailure.OFFLINE, sent)
        }
    }
}

/** One HTTPS request without redirects, cache or retry. Cancelling the caller closes the connection. */
private suspend fun HttpsURLConnection.postJson(
    headers: Map<String, String>, body: ByteArray, readMillis: Int, maxBytes: Int, onSent: () -> Unit,
): HttpsReply = coroutineScope {
    val connection = this@postJson
    val closer = launch(start = CoroutineStart.UNDISPATCHED) {
        try { awaitCancellation() } finally { connection.disconnect() }
    }
    try {
        instanceFollowRedirects = false
        useCaches = false
        connectTimeout = minOf(8_000, readMillis)
        readTimeout = readMillis
        requestMethod = "POST"
        doOutput = true
        setFixedLengthStreamingMode(body.size)
        setRequestProperty("Content-Type", "application/json")
        setRequestProperty("Accept", "application/json")
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("Cache-Control", "no-store")
        // The default value names the phone model and its build.
        setRequestProperty("User-Agent", "LEAP")
        headers.forEach(::setRequestProperty)
        currentCoroutineContext().ensureActive()
        outputStream.use { it.write(body) }
        onSent()
        val status = responseCode
        if (status != 200) return@coroutineScope HttpsReply(status, null, errorStream?.use { readError(it) }.orEmpty())
        val json = contentType?.substringBefore(';')?.trim().equals("application/json", true) &&
            contentEncoding?.equals("identity", true) != false
        if (!json) return@coroutineScope HttpsReply(status, null)
        val bytes = inputStream.use { it.upTo(maxBytes) } ?: return@coroutineScope HttpsReply(status, null, large = true)
        HttpsReply(status, bytes.text())
    } finally {
        closer.cancel()
    }
}

/** [maxBytes]보다 많으면 null이다. */
private suspend fun InputStream.upTo(maxBytes: Int): ByteArray? {
    val bytes = ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
        currentCoroutineContext().ensureActive()
        val n = read(buffer)
        if (n == -1) break
        if (bytes.size() + n > maxBytes) return null
        bytes.write(buffer, 0, n)
    }
    return bytes.toByteArray()
}

private fun ByteArray.text(): String? = try {
    decodeToString(throwOnInvalidSequence = true)
} catch (_: CharacterCodingException) {
    null
}

// Same rule as ml/vendors.py. Some vendors repeat part of the key in the message, so only a short name may pass.
private suspend fun readError(stream: InputStream): String {
    val detail = runCatching { JSONObject(stream.upTo(MAX_BYTES)?.text().orEmpty()).getJSONObject("error") }.getOrNull() ?: return ""
    currentCoroutineContext().ensureActive()
    return listOf("code", "type", "status").firstNotNullOfOrNull { name ->
        (detail.opt(name) as? String)?.takeIf(errorCode::matches)
    }.orEmpty()
}
