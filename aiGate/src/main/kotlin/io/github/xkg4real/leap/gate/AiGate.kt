package io.github.xkg4real.leap.gate

import android.os.SystemClock
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest

/**
 * LEAP 서버와 주고받는다. [route]는 질문 문장 하나를 보내고 코드 세 개를 받는다. 금액이나 기록을 넘길 매개변수가 없다.
 * [step]은 비서의 한 걸음을 보낸다. 둘은 세션만 함께 쓰고 서로 기다리지 않는다.
 * 보내기 전에 사용자의 허락을 받고, 받은 것이 앱이 아는 값인지 확인하는 일은 부르는 쪽의 몫이다.
 */
class AiGate(
    private val server: String,
    /** 설치할 때 한 번 만든 무작위 UUID. 기기나 사용자의 식별자를 쓰지 않는다. */
    private val install: () -> String,
    /** 정상 앱임을 증명하는 Play Integrity 토큰. 넘겨받은 해시를 요청에 묶어야 한다. */
    private val attest: (requestHash: String) -> String,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    /** 서버가 바쁘다고 했을 때 다시 보내기 전에 쉬는 시간. */
    private val rest: Long = 2_000,
) {
    sealed interface Outcome {
        data class Codes(val intent: String, val service: String, val period: String) : Outcome
        data object Limit : Outcome
        data object Unavailable : Outcome
    }

    private class Session(val token: String, val until: Long)
    /** [text]는 크기를 넘었거나 UTF-8이 아니면 null이다. */
    private class Response(val status: Int, val text: String?)
    private class NoSession(val status: Int) : Exception()

    private val door = Any()
    private val lane = Any()
    private var session: Session? = null

    init { require(address.matches(server)) { "https 서버 주소만 쓸 수 있습니다." } }

    /** 응답을 기다리는 동안 부른 스레드를 막는다. 실패해도 스스로 다시 보내지 않는다. */
    fun route(question: String): Outcome = try {
        require(question.isNotBlank() && question.length <= MAX_QUESTION)
        synchronized(lane) {
            var used = session()
            var reply = ask(question, used)
            if (reply.status == 401) {
                // 서버가 세션만 거절했고 질문은 처리하지 않았다. 새 세션으로 한 번만 다시 보낸다.
                used = session(refused = used)
                reply = ask(question, used)
            }
            when (reply.status) {
                200 -> codes(JSONObject(checkNotNull(reply.text)))
                429 -> Outcome.Limit
                else -> Outcome.Unavailable
            }
        }
    } catch (_: Exception) {
        // 예외 메시지에 문장이나 토큰이 섞일 수 있으므로 기록하지 않는다.
        Outcome.Unavailable
    }

    private fun ask(question: String, session: Session) = post("/v1/route", JSONObject().put("question", question).bytes(), session.token)

    /**
     * 비서의 한 걸음. 답이 오거나 [millis]가 지날 때까지 부른 스레드를 막고, 예외를 던지지 않는다.
     * 스스로 다시 보내는 것은 두 가지뿐이다. 세션을 거절당하면 새로 받아 한 번, 서버가 바쁘다고 하면 쉬었다가 한 번이다.
     * 답을 받지 못한 요청은 서버가 이미 처리했을 수 있어 다시 보내지 않는다.
     * 세션을 새로 받느라 답을 기다릴 시간이 남지 않았으면 보내지 않는다. 서버는 휴대폰이 떠난 것을 몰라 횟수와 비용만 쓴다.
     */
    fun step(request: StepRequest, millis: Long, call: StepCall): StepReply {
        val until = clock() + millis
        val body = request.json().bytes()
        if (body.size > MAX_STEP) return StepReply.Failed(StepFailure.TOO_LONG)
        var refused: Session? = null
        var rested = false
        while (true) {
            if (call.cancelled) return StepReply.Failed(StepFailure.CANCELLED)
            val before = clock()
            val used = try {
                session(refused)
            } catch (e: NoSession) {
                return StepReply.Failed(if (e.status == 403) StepFailure.UNVERIFIED else StepFailure.NO_SESSION)
            } catch (_: Exception) {
                return StepReply.Failed(StepFailure.NO_SESSION)
            }
            if (clock() - before >= WAITED && until - clock() < ENOUGH) return StepReply.Failed(StepFailure.SLOW)
            val reply = send(body, used, until, call)
            val why = (reply as? StepReply.Failed)?.why
            when {
                why == StepFailure.SESSION && refused == null -> refused = used
                why == StepFailure.BUSY && !rested && until - clock() >= rest + ENOUGH -> {
                    rested = true
                    call.pause(rest)
                }
                // 바쁘다고 한 요청은 회사까지 갔을 수 있다. 다시 보낸 것이 서버에서 멈췄어도 회사에 가지 않았다고 하지 않는다.
                else -> return if (rested && reply is StepReply.Failed) StepReply.Failed(reply.why, reply.resets) else reply
            }
        }
    }

    private fun send(body: ByteArray, session: Session, until: Long, call: StepCall): StepReply {
        val left = until - clock()
        if (left <= 0) return StepReply.Failed(StepFailure.SLOW)
        var sent = false
        return try {
            val reply = post("/v1/agent", body, session.token, minOf(8_000, left).toInt(), left.toInt(), MAX_REPLY, call, until) { sent = true }
                ?: return StepReply.Failed(if (call.cancelled) StepFailure.CANCELLED else StepFailure.UNSENT)
            if (reply.status == 200) reply.text?.let(::stepReply) ?: StepReply.Failed(StepFailure.STRANGE) else failure(reply.status, reply.text)
        } catch (e: Exception) {
            // 그만두어 끊은 연결도 인터넷이 끊긴 것과 똑같이 실패한다. 예외의 글에는 주소나 토큰이 섞일 수 있어 버린다.
            StepReply.Failed(if (call.cancelled) StepFailure.CANCELLED else if (!sent) StepFailure.OFFLINE else if (e is SocketTimeoutException) StepFailure.LATE else StepFailure.LOST)
        }
    }

    /** [refused]는 서버가 방금 거절한 세션이다. 그사이 다른 요청이 새로 받았으면 그것을 쓴다. */
    private fun session(refused: Session? = null): Session = synchronized(door) {
        session?.takeIf { it !== refused && clock() < it.until } ?: open().also { session = it }
    }

    private fun open(): Session {
        session = null
        val id = install()
        val reply = post("/v1/session", JSONObject().put("install", id).put("integrity", attest(requestHash(id))).bytes(), null)
        if (reply.status != 200) throw NoSession(reply.status)
        val body = JSONObject(checkNotNull(reply.text))
        // 기기와 서버의 시계를 비교하지 않도록 남은 시간만 쓰고, 도착이 늦을 때를 대비해 30초 먼저 버린다.
        val seconds = body.getLong("expires_in").coerceIn(0, 3_600)
        return Session(body.getString("token"), clock() + (seconds - 30) * 1_000)
    }

    private fun codes(body: JSONObject): Outcome {
        if (body.keys().asSequence().toSet() != fields) return Outcome.Unavailable
        val (intent, service, period) = fields.map { body.getString(it) }
        if (listOf(intent, service, period).any { !code.matches(it) }) return Outcome.Unavailable
        return Outcome.Codes(intent, service, period)
    }

    // 서버는 문장의 뜻을 모델 두 곳에 4초씩 기다린다. 비서의 걸음은 남은 시간을 따로 넘긴다.
    private fun post(path: String, body: ByteArray, token: String?) = checkNotNull(post(path, body, token, 4_000, 9_000, MAX_RESPONSE, null, Long.MAX_VALUE) {})

    /** [call]이 보내지 말라고 하면 null이다. [onSent]는 본문을 다 내보냈을 때 부른다. */
    private fun post(path: String, body: ByteArray, token: String?, connectMillis: Int, readMillis: Int, most: Int, call: StepCall?, until: Long, onSent: () -> Unit): Response? {
        val connection = connect(URL(server + path))
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.useCaches = false
            connection.instanceFollowRedirects = false // 다른 주소로 문장을 넘기지 않는다.
            connection.connectTimeout = connectMillis
            connection.readTimeout = readMillis
            connection.setFixedLengthStreamingMode(body.size)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("User-Agent", "LEAP")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (call != null) {
                if (!call.hold(connection)) return null
                // 연결하는 동안에도 동의를 거둘 수 있다. 본문을 쓰기 바로 앞에서 묻는다.
                connection.connect()
                if (!call.mayGo()) return null
            }
            connection.outputStream.use { it.write(body) }
            onSent()
            // 끊긴 연결에 답을 물으면 새로 연결해 다시 기다리는 구현이 있다.
            if (call?.cancelled == true) return null
            val status = connection.responseCode
            // 오류는 낱말 하나다. 그것을 읽지 못해도 상태만으로 정한다.
            if (status != 200) return Response(status, if (call == null) null else runCatching { connection.errorStream?.use { it.text(MAX_RESPONSE, until) } }.getOrNull())
            return Response(status, connection.inputStream.use { it.text(most, until) })
        } finally {
            call?.hold(null)
            connection.disconnect()
        }
    }

    /** [most]보다 많거나 UTF-8이 아니면 null이다. */
    private fun InputStream.text(most: Int, until: Long): String? {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            // 조금씩 흘려보내는 답은 읽기 제한 시간에 걸리지 않는다.
            if (clock() > until) throw SocketTimeoutException()
            if (bytes.size() + read > most) return null
            bytes.write(buffer, 0, read)
        }
        return runCatching { bytes.toByteArray().decodeToString(throwOnInvalidSequence = true) }.getOrNull()
    }

    private fun JSONObject.bytes() = toString().encodeToByteArray()

    internal companion object {
        const val MAX_QUESTION = 200
        private const val MAX_RESPONSE = 2_048
        /** 서버는 256KB까지 받는다. 넘으면 보내기 전에 그만둔다. */
        const val MAX_STEP = 256 * 1024
        /** 봉인한 대화가 200KB까지이고 나머지는 답이나 도구를 부르는 말이다. */
        private const val MAX_REPLY = 512 * 1024
        /** 쉬거나 세션을 기다린 뒤에 답을 기다릴 시간이 이보다 적으면 보내지 않는다. */
        private const val ENOUGH = 20_000L
        /** 세션을 받는 데 이만큼 걸렸으면 기다린 것이다. */
        private const val WAITED = 1_000L
        private val address = Regex("https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?")
        private val code = Regex("[A-Za-z0-9_]{1,32}")
        private val fields = linkedSetOf("intent", "service", "period")

        /** backend/sessions.py의 request_hash와 같아야 한다. */
        fun requestHash(install: String): String =
            MessageDigest.getInstance("SHA-256").digest("leap-session:$install".encodeToByteArray()).joinToString("") { "%02x".format(it) }
    }
}
