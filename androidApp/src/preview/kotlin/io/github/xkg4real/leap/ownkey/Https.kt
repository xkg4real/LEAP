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
internal class HttpsReply(val status: Int, val body: String?, val code: String = "")

internal enum class HttpsFailure {
    /** Cookies were turned on somewhere in the app, so nothing was sent. */
    COOKIES,
    /** No reply in time. The server may have received the request. */
    LATE,
    OFFLINE,
}

internal class HttpsException(val why: HttpsFailure) : Exception()

private const val MAX_BYTES = 64 * 1024
private val errorCode = Regex("[A-Za-z_]{3,48}")

/**
 * The only file of the app that reaches the internet. A test fails when any other file uses java.net, a socket or a WebView,
 * and res/xml/network_security.xml trusts no host but the two AI companies.
 */
internal class Https(private val open: (URL) -> HttpsURLConnection = { it.openConnection() as HttpsURLConnection }) {
    suspend fun post(url: String, headers: Map<String, String>, body: ByteArray, readMillis: Int): HttpsReply = withContext(Dispatchers.IO) {
        if (CookieHandler.getDefault() != null) throw HttpsException(HttpsFailure.COOKIES)
        try {
            open(URL(url)).postJson(headers, body, readMillis)
        } catch (e: IOException) {
            // Closing the connection for a caller who left or waited too long fails the same way as having no internet.
            ensureActive()
            throw HttpsException(if (e is SocketTimeoutException) HttpsFailure.LATE else HttpsFailure.OFFLINE)
        }
    }
}

/** One HTTPS request without redirects, cache or retry. Cancelling the caller closes the connection. */
private suspend fun HttpsURLConnection.postJson(headers: Map<String, String>, body: ByteArray, readMillis: Int): HttpsReply = coroutineScope {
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
        setRequestProperty("User-Agent", "LEAP")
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
