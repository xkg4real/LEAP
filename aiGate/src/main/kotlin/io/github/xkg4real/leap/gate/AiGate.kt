package io.github.xkg4real.leap.gate

import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.thread

/**
 * LEAP 서버와 주고받는다. [route]는 질문 문장 하나를 보내고 코드 세 개를 받는다. 금액이나 기록을 넘길 매개변수가 없다.
 * [step]은 비서의 한 걸음을 보낸다. 둘은 세션만 함께 쓰고 서로 기다리지 않는다.
 * 보내기 전에 사용자의 허락을 받고, 받은 것이 앱이 아는 값인지 확인하는 일은 부르는 쪽의 몫이다.
 */
class AiGate(
    private val server: String,
    /** 이용자가 동의한 AI 회사. 서버는 이 세션으로 받은 것을 여기에 있는 회사에만 넘긴다. */
    private val companies: List<String>,
    /** 설치할 때 한 번 만든 무작위 UUID. 기기나 사용자의 식별자를 쓰지 않는다. */
    private val install: () -> String,
    /** 정상 앱임을 증명하는 Play Integrity 토큰. 넘겨받은 해시를 요청에 묶어야 한다. */
    private val attest: (requestHash: String) -> String,
    /** 서버가 맡긴 글을 읽는다. 처음 쓴 날을 서버가 서명한 것이라 앱은 뜯어보지 않는다. */
    private val since: () -> String?,
    /** 서버가 맡긴 글을 저장한다. 읽거나 저장하지 못하면 서버가 오늘 처음 온 설치로 볼 뿐, 묻고 답하는 것은 그대로다. */
    private val keep: (String) -> Unit,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
    private val connect: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
    /** 서버가 바쁘다고 했을 때 다시 보내기 전에 쉬는 시간. */
    private val rest: Long = 2_000,
    /** 세션 하나를 여는 데, 문장 하나의 뜻을 묻는 데 쓰는 가장 긴 시간. 앞의 요청이 끝나기를 기다리는 시간도 이만큼까지다. */
    private val most: Long = 15_000,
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
    /** 앞의 요청이 끝나지 않아 차례가 오지 않았다. */
    private class Crowded : Exception()

    private val door = ReentrantLock()
    private val lane = ReentrantLock()
    private var session: Session? = null

    init {
        require(address.matches(server)) { "https 서버 주소만 쓸 수 있습니다." }
        require(companies.isNotEmpty() && companies.distinct().size == companies.size && known.containsAll(companies)) { "아는 AI 회사만 겹치지 않게 적어야 합니다." }
    }

    /** 응답을 기다리는 동안 부른 스레드를 막는다. 실패해도 스스로 다시 보내지 않는다. */
    fun route(question: String): Outcome = try {
        require(question.isNotBlank() && question.length <= MAX_QUESTION)
        lane.within(most) {
            var used = session(most)
            var reply = ask(question, used)
            if (reply.status == 401) {
                // 서버가 세션만 거절했고 질문은 처리하지 않았다. 새 세션으로 한 번만 다시 보낸다.
                used = session(most, refused = used)
                reply = ask(question, used)
            }
            when (reply.status) {
                200 -> reply.text?.json()?.let(::codes) ?: Outcome.Unavailable
                429 -> Outcome.Limit
                else -> Outcome.Unavailable
            }
        }
    } catch (_: Exception) {
        // 예외 메시지에 문장이나 토큰이 섞일 수 있으므로 기록하지 않는다.
        Outcome.Unavailable
    }

    // 서버는 문장의 뜻을 모델 두 곳에 4초씩 기다린다.
    private fun ask(question: String, session: Session) = checkNotNull(post("/v1/route", JSONObject().put("question", question).bytes(), session.token, clock() + most))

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
                // 이보다 오래 기다려 세션을 받아도 아래에서 보내지 않는다.
                session(maxOf(until - before - ENOUGH, WAITED), until, call, refused)
            } catch (e: Exception) {
                return StepReply.Failed(when {
                    call.cancelled -> StepFailure.CANCELLED
                    e is NoSession && e.status == 403 -> StepFailure.UNVERIFIED
                    e is Crowded || clock() >= until -> StepFailure.SLOW
                    else -> StepFailure.NO_SESSION
                })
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
            val reply = post("/v1/agent", body, session.token, until, 8_000, left, MAX_REPLY, call, call::mayGo) { sent = true }
                ?: return StepReply.Failed(if (call.cancelled) StepFailure.CANCELLED else StepFailure.UNSENT)
            if (reply.status == 200) reply.text?.let(::stepReply) ?: StepReply.Failed(StepFailure.STRANGE) else failure(reply.status, reply.text)
        } catch (e: Exception) {
            // 그만두어 끊은 연결도 인터넷이 끊긴 것과 똑같이 실패한다. 예외의 글에는 주소나 토큰이 섞일 수 있어 버린다.
            StepReply.Failed(if (call.cancelled) StepFailure.CANCELLED else if (!sent) StepFailure.OFFLINE else if (e is SocketTimeoutException) StepFailure.LATE else StepFailure.LOST)
        }
    }

    /**
     * [refused]는 서버가 방금 거절한 세션이다. 그사이 다른 요청이 새로 받았으면 그것을 쓴다.
     * 다른 요청이 세션을 받고 있으면 [wait]까지만 기다린다. 끝없이 기다리면 서버 하나가 막혔을 때 그 뒤의 질문이 모두 막힌다.
     */
    private fun session(wait: Long, until: Long = Long.MAX_VALUE, call: StepCall? = null, refused: Session? = null): Session = door.within(wait) {
        session?.takeIf { it !== refused && clock() < it.until } ?: open(until, call).also { session = it }
    }

    private inline fun <T> ReentrantLock.within(wait: Long, work: () -> T): T {
        if (!tryLock(wait, TimeUnit.MILLISECONDS)) throw Crowded()
        return try { work() } finally { unlock() }
    }

    private fun open(until: Long, call: StepCall?): Session {
        session = null
        // 기다리는 사이에 그만두었으면 정상 앱 확인도 하지 않는다. 하루에 확인할 수 있는 횟수를 모두가 나눠 쓴다.
        if (call?.cancelled == true) throw NoSession(0)
        val id = install()
        val request = JSONObject().put("install", id).put("integrity", attest(requestHash(id))).put("companies", JSONArray(companies))
            .putOpt("since", runCatching(since).getOrNull()?.takeIf { it.length in 1..MAX_SINCE })
        // 정상 앱 확인은 스스로 시간을 잰다. 여기서는 확인이 끝난 때부터 센다.
        val reply = post("/v1/session", request.bytes(), null, minOf(until, clock() + most), call = call) ?: throw NoSession(0)
        val body = reply.text?.takeIf { reply.status == 200 }?.json() ?: throw NoSession(reply.status)
        // 기기와 서버의 시계를 비교하지 않도록 남은 시간만 쓰고, 도착이 늦을 때를 대비해 30초 먼저 버린다.
        val seconds = body.getLong("expires_in").coerceIn(0, 3_600)
        val session = Session(body.getString("token"), clock() + (seconds - 30) * 1_000)
        val given = (body.opt("since") as? String)?.takeIf { it.length in 1..MAX_SINCE }
        if (given != null) try { keep(given) } catch (_: Exception) { }
        return session
    }

    private fun codes(body: JSONObject): Outcome {
        if (body.keys().asSequence().toSet() != fields) return Outcome.Unavailable
        val (intent, service, period) = fields.map { body.getString(it) }
        if (listOf(intent, service, period).any { !code.matches(it) }) return Outcome.Unavailable
        return Outcome.Codes(intent, service, period)
    }

    /**
     * 답을 다 받을 때까지 [until]을 넘기지 않는다. [connectMillis]와 [readMillis]는 그 안에서 한 번 연결하고 한 번 읽는 시간이다.
     * 본문을 쓰기 바로 앞에서 [mayGo]가 거짓이거나 [call]을 그만두었으면 null이다. [onSent]는 본문을 다 내보냈을 때 부른다.
     */
    private fun post(path: String, body: ByteArray, token: String?, until: Long, connectMillis: Long = 4_000, readMillis: Long = 9_000, most: Int = MAX_RESPONSE,
                     call: StepCall? = null, mayGo: () -> Boolean = { call?.cancelled != true }, onSent: () -> Unit = {}): Response? {
        val left = until - clock()
        if (left <= 0) throw SocketTimeoutException()
        val connection = connect(URL(server + path))
        val alarm = Alarm(connection, left)
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.useCaches = false
            connection.instanceFollowRedirects = false // 다른 주소로 문장을 넘기지 않는다.
            connection.connectTimeout = minOf(connectMillis, left).toInt()
            connection.readTimeout = minOf(readMillis, left).toInt()
            connection.setFixedLengthStreamingMode(body.size)
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("User-Agent", "LEAP")
            if (token != null) connection.setRequestProperty("Authorization", "Bearer $token")
            if (call?.hold(connection) == false) return null
            // 연결하는 동안에도 동의를 거둘 수 있다. 본문을 쓰기 바로 앞에서 묻는다.
            connection.connect()
            if (!mayGo()) return null
            connection.outputStream.use { it.write(body) }
            onSent()
            // 끊긴 연결에 답을 물으면 새로 연결해 다시 기다리는 구현이 있다.
            if (call?.cancelled == true) return null
            if (alarm.rang) throw SocketTimeoutException()
            val status = connection.responseCode
            // 오류는 낱말 하나다. 그것을 읽지 못해도 상태만으로 정한다.
            if (status != 200) return Response(status, if (call == null) null else runCatching { connection.errorStream?.use { it.text(MAX_RESPONSE, until, call) } }.getOrNull())
            return Response(status, connection.inputStream.use { it.text(most, until, call) })
        } catch (e: Exception) {
            // 시간이 다 되어 이쪽에서 끊은 것은 상대가 끊은 것처럼 보인다.
            throw if (alarm.rang) SocketTimeoutException() else e
        } finally {
            alarm.off()
            call?.hold(null)
            connection.disconnect()
        }
    }

    /**
     * [left]가 지나면 다른 스레드에서 연결을 끊는다. 읽기 제한 시간은 한 글자만 와도 새로 시작되고, 머리글을 읽는 동안에는 시계를 볼 수 없다.
     * 끊을 연결이 아직 없을 때 울렸으면 아무 일도 일어나지 않으므로 [off]할 때까지 거듭 끊는다.
     */
    private class Alarm(connection: HttpURLConnection, left: Long) {
        private val over = CountDownLatch(1)
        @Volatile var rang = false
            private set

        init {
            thread(isDaemon = true, name = "leap-alarm") {
                var wait = left
                while (!over.await(wait, TimeUnit.MILLISECONDS)) {
                    rang = true
                    try { connection.disconnect() } catch (_: Exception) { }
                    wait = 200
                }
            }
        }

        fun off() = over.countDown()
    }

    /** [most]보다 많거나 UTF-8이 아니면 null이다. */
    private fun InputStream.text(most: Int, until: Long, call: StepCall?): String? {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(8_192)
        while (true) {
            val read = read(buffer)
            if (read < 0) break
            // 조금씩 흘려보내는 답은 읽기 제한 시간에 걸리지 않는다. 읽는 동안에는 끊지 못하고 기다리는 구현이 있어, 그만두었는지도 여기서 본다.
            if (clock() > until || call?.cancelled == true) throw SocketTimeoutException()
            if (bytes.size() + read > most) return null
            bytes.write(buffer, 0, read)
        }
        return runCatching { bytes.toByteArray().decodeToString(throwOnInvalidSequence = true) }.getOrNull()
    }

    private fun JSONObject.bytes() = toString().encodeToByteArray()

    internal companion object {
        const val MAX_QUESTION = 200
        private const val MAX_RESPONSE = 2_048
        private const val MAX_SINCE = 200
        /** 서버는 256KB까지 받는다. 넘으면 보내기 전에 그만둔다. */
        const val MAX_STEP = 256 * 1024
        /** 봉인한 대화가 200KB까지이고 나머지는 답이나 도구를 부르는 말이다. */
        private const val MAX_REPLY = 512 * 1024
        /** 쉬거나 세션을 기다린 뒤에 답을 기다릴 시간이 이보다 적으면 보내지 않는다. */
        private const val ENOUGH = 20_000L
        /** 세션을 받는 데 이만큼 걸렸으면 기다린 것이다. */
        private const val WAITED = 1_000L
        /** 서버가 아는 이름. 하나라도 다르면 세션을 주지 않는다. */
        private val known = setOf("openai", "anthropic")
        private val address = Regex("https://[a-z0-9]([a-z0-9.-]*[a-z0-9])?")
        private val code = Regex("[A-Za-z0-9_]{1,32}")
        private val fields = linkedSetOf("intent", "service", "period")

        /** backend/sessions.py의 request_hash와 같아야 한다. */
        fun requestHash(install: String): String =
            MessageDigest.getInstance("SHA-256").digest("leap-session:$install".encodeToByteArray()).joinToString("") { "%02x".format(it) }
    }
}
