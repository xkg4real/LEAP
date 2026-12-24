package io.github.xkg4real.leap.gate

import android.os.SystemClock
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * 질문 문장 하나를 LEAP 서버에 보내고 코드 세 개를 받는다. 금액이나 기록을 넘길 매개변수가 없다.
 * 보내기 전에 사용자의 허락을 받고, 받은 코드가 앱이 아는 값인지 확인하는 일은 부르는 쪽의 몫이다.
 */
class AiGate(
    private val server: String,
    /** 설치할 때 한 번 만든 무작위 UUID. 기기나 사용자의 식별자를 쓰지 않는다. */
    private val install: () -> String,
    /** 정상 앱임을 증명하는 Play Integrity 토큰. 넘겨받은 해시를 요청에 묶어야 한다. */
    private val attest: (requestHash: String) -> String,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    sealed interface Outcome {
        data class Codes(val intent: String, val service: String, val period: String) : Outcome
        data object Limit : Outcome
        data object Unavailable : Outcome
    }

    private class Session(val token: String, val until: Long)
    private class Response(val status: Int, val body: JSONObject)

    private var session: Session? = null

    init { require(address.matches(server)) { "https 서버 주소만 쓸 수 있습니다." } }

    /** 응답을 기다리는 동안 부른 스레드를 막는다. 실패해도 스스로 다시 보내지 않는다. */
    @Synchronized
    fun route(question: String): Outcome = try {
        require(question.isNotBlank() && question.length <= MAX_QUESTION)
        var reply = ask(question)
        if (reply?.status == 401) {
            // 서버가 세션만 거절했고 질문은 처리하지 않았다. 새 세션으로 한 번만 다시 보낸다.
            session = null
            reply = ask(question)
        }
        when (reply?.status) {
            200 -> codes(reply.body)
            429 -> Outcome.Limit
            else -> Outcome.Unavailable
        }
    } catch (_: Exception) {
        // 예외 메시지에 문장이나 토큰이 섞일 수 있으므로 기록하지 않는다.
        Outcome.Unavailable
    }

    private fun ask(question: String): Response? {
        val token = token() ?: return null
        return post("/v1/route", JSONObject().put("question", question), token)
    }

    private fun token(): String? {
        session?.takeIf { clock() < it.until }?.let { return it.token }
        val id = install()
        val reply = post("/v1/session", JSONObject().put("install", id).put("integrity", attest(requestHash(id))), null)
        if (reply.status != 200) return null
        // 기기와 서버의 시계를 비교하지 않도록 남은 시간만 쓰고, 도착이 늦을 때를 대비해 30초 먼저 버린다.
        val seconds = reply.body.getLong("expires_in").coerceIn(0, 3_600)
        return reply.body.getString("token").also { session = Session(it, clock() + (seconds - 30) * 1_000) }
    }

    private fun codes(body: JSONObject): Outcome {
        if (body.keys().asSequence().toSet() != fields) return Outcome.Unavailable
        val (intent, service, period) = fields.map { body.getString(it) }
        if (listOf(intent, service, period).any { !code.matches(it) }) return Outcome.Unavailable
        return Outcome.Codes(intent, service, period)
    }

    private fun post(path: String, json: JSONObject, token: String?): Response {
        val body = json.toString().encodeToByteArray()
        val connection = connect(URL(server + path))
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.useCaches = false
            connection.instanceFollowRedirects = false // 다른 주소로 문장을 넘기지 않는다.
            connection.connectTimeout = 4_000
            connection.readTimeout = 9_000 // 서버는 모델 두 곳에 4초씩 기다린다.
            connection.setFixedLengthStreamingMode(body.size)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("User-Agent", "LEAP")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            connection.outputStream.use { it.write(body) }
            val status = connection.responseCode
            if (status != 200) return Response(status, JSONObject())
            val bytes = connection.inputStream.use { input ->
                val buffer = ByteArray(MAX_RESPONSE + 1)
                var size = 0
                while (size < buffer.size) {
                    val read = input.read(buffer, size, buffer.size - size)
                    if (read < 0) break
                    size += read
                }
                if (size > MAX_RESPONSE) throw IOException()
                buffer.copyOf(size)
            }
            return Response(status, try { JSONObject(bytes.decodeToString(throwOnInvalidSequence = true)) } catch (_: JSONException) { throw IOException() })
        } finally {
            connection.disconnect()
        }
    }

    internal companion object {
        const val MAX_QUESTION = 200
        private const val MAX_RESPONSE = 2_048
        private val address = Regex("https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?")
        private val code = Regex("[A-Za-z0-9_]{1,32}")
        private val fields = linkedSetOf("intent", "service", "period")

        /** backend/sessions.py의 request_hash와 같아야 한다. */
        fun requestHash(install: String): String =
            MessageDigest.getInstance("SHA-256").digest("leap-session:$install".encodeToByteArray()).joinToString("") { "%02x".format(it) }
    }
}
