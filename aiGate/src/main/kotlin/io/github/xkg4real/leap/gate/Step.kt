package io.github.xkg4real.leap.gate

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * 비서의 한 걸음에 보내는 것. 형식은 docs/agent-server.md에 있다.
 * 서버가 받는 항목만 있어서 앱 안의 식별자, 도구 이름, 기록의 종류를 넘길 자리가 없다.
 */
sealed interface StepRequest {
    /** 첫 걸음. [today]는 "2026-12-29"다. */
    class Open(
        val daily: Boolean, val edition: String, val today: String, val demo: Boolean, val shops: Boolean, val before: List<Past>, val say: String,
    ) : StepRequest

    /** 부른 도구 모두의 답. 받은 차례 그대로다. */
    class Results(val state: String, val results: List<Found>, val note: String?) : StepRequest

    /** 글로 답한 뒤에 다시 할 말. */
    class Again(val state: String, val say: String) : StepRequest

    class Past(val mine: Boolean, val text: String, val cards: List<PastCard> = emptyList(), val state: String? = null)
    class PastCard(val title: String, val rows: List<Pair<String, String>>)
    class Found(val id: String, val content: String, val failed: Boolean)
}

/** 받은 것. [state][Calls.state]는 뜯어보지 않고 다음 걸음에 그대로 돌려준다. */
sealed interface StepReply {
    /** [left]는 오늘 남은 질문 수이고, [resets]초 뒤에 새로 시작된다. 휴대폰의 시계는 서버와 다를 수 있어 날짜로 받지 않는다. */
    class Calls(val state: String, val calls: List<Call>, val left: Int, val resets: Int) : StepReply
    /** [state]가 null이면 답은 쓸 수 있지만 이어서 말할 수 없다. */
    class Says(val state: String?, val text: String, val left: Int, val resets: Int) : StepReply
    /** AI가 답하지 않겠다고 했거나([refused]), 답이 길어 잘렸다. 이어 갈 수 없다. */
    class Stopped(val refused: Boolean, val left: Int, val resets: Int) : StepReply
    /** [resets]는 하루의 한도에 걸렸을 때만 있다. [kept]면 LEAP 서버까지만 갔고 AI 회사에는 넘어가지 않았다. */
    class Failed(val why: StepFailure, val resets: Int? = null, val kept: Boolean = false) : StepReply

    class Call(val id: String, val name: String, val arguments: String)
}

/** [kept]는 서버가 AI 회사에 넘기기 전에 거절하는 것이다. */
enum class StepFailure(internal val status: Int = 0, internal val code: String = "", internal val kept: Boolean = false) {
    /** 새로 받은 세션도 거절했다. */
    SESSION(401, "session", kept = true),
    EDITION(409, "edition", kept = true),
    STATE(409, "state", kept = true),
    /** 답이 길어 이어 갈 수 없는 것도 이것이라, 회사까지 갔을 수 있다. */
    TOO_LONG(413, "too_long"),
    DATE(422, "date", kept = true),
    PRIVATE(422, "private", kept = true),
    INVALID(422, "invalid", kept = true),
    DAILY_LIMIT(429, "daily_limit", kept = true),
    DAILY_DONE(429, "daily_done", kept = true),
    DAILY_COST(429, "daily_cost", kept = true),
    STEPS(429, "steps", kept = true),
    MONTHLY_LIMIT(503, "monthly_limit", kept = true),
    /** 한 번 더 보냈는데도 바쁘거나, 다시 보낼 시간이 없었다. */
    BUSY(503, "busy"),
    UNAVAILABLE(503, "unavailable"),

    /** 정상 앱으로 확인되지 않아 세션을 주지 않았다. */
    UNVERIFIED,
    /** 정상 앱인지 확인하거나 세션을 받지 못했다. 비서의 말은 나가지 않았다. */
    NO_SESSION,
    /** 정상 앱인지 확인하거나 앞의 확인을 기다리느라 시간을 다 써 보내지 않았다. */
    SLOW,
    /** 연결하지 못해 나가지 않았다. */
    OFFLINE,
    /** 보냈지만 시간 안에 답이 없다. */
    LATE,
    /** 보낸 뒤에 끊겼다. 서버가 처리했을 수 있다. */
    LOST,
    /** 답의 모양이 다르다. */
    STRANGE,
    /** 부른 쪽이 보내지 말라고 했다. */
    UNSENT,
    CANCELLED;

    internal companion object {
        fun of(status: Int, code: String): StepFailure = when (status) {
            401 -> SESSION
            // 앞의 프록시가 먼저 막으면 본문이 비어 있다.
            413 -> TOO_LONG
            411 -> INVALID
            else -> entries.find { it.status == status && it.code == code } ?: UNAVAILABLE
        }
    }
}

/**
 * 걸음 하나를 보내는 동안의 손잡이. 어느 스레드에서든 [cancel]하면 연결을 끊고 더 보내지 않는다.
 * [ready]는 비서의 말을 내보내기 직전마다 부른다. 동의가 그대로인지 보고 보낸 내역을 적는 자리다. 거짓이면 보내지 않는다.
 */
class StepCall(private val ready: () -> Boolean) {
    private val over = CountDownLatch(1)
    private var connection: HttpURLConnection? = null
    internal val cancelled get() = over.count == 0L

    fun cancel() {
        synchronized(this) {
            over.countDown()
            connection
        }?.disconnect()
    }

    internal fun mayGo() = !cancelled && ready() && !cancelled

    /** 기다리는 사이에 그만두었으면 false다. */
    internal fun pause(millis: Long) = !over.await(millis, TimeUnit.MILLISECONDS)

    /** 이미 그만두었으면 false다. */
    internal fun hold(open: HttpURLConnection?): Boolean = synchronized(this) {
        connection = open
        !cancelled
    }
}

/** 적은 차례가 ml/steps.json과 같다. 없는 것은 빼고 보낸다. */
internal fun StepRequest.json(): JSONObject = when (this) {
    is StepRequest.Open -> JSONObject().put("kind", if (daily) "daily" else "chat").put("edition", edition).put("today", today).put("demo", demo).put("shops", shops)
        .apply { if (before.isNotEmpty()) put("before", JSONArray(before.map { it.json() })) }.put("say", say)
    is StepRequest.Results -> JSONObject().put("state", state).put("results", JSONArray(results.map { found ->
        JSONObject().put("id", found.id).put("content", found.content).apply { if (found.failed) put("failed", true) }
    })).putOpt("note", note)
    is StepRequest.Again -> JSONObject().put("state", state).put("say", say)
}

private fun StepRequest.Past.json() = JSONObject().put("mine", mine).put("text", text).apply {
    if (cards.isNotEmpty()) put("cards", JSONArray(cards.map { card -> JSONObject().put("title", card.title).put("rows", JSONArray(card.rows.map { (name, value) -> JSONArray(listOf(name, value)) })) }))
}.putOpt("state", state)

private const val MAX_STATE = 200 * 1024
private val sealed = Regex("[A-Za-z0-9_-]+")
private val tool = Regex("[A-Za-z0-9_-]{1,64}")

/** 아는 세 모양 가운데 하나가 아니면 null이다. 모르는 항목이 하나라도 있으면 쓰지 않는다. */
internal fun stepReply(text: String): StepReply? {
    val body = text.json() ?: return null
    val left = (body.opt("left") as? Int)?.takeIf { it in 0..10_000 } ?: return null
    val resets = body.resets() ?: return null
    val state = (body.opt("state") as? String)?.takeIf { it.length <= MAX_STATE && sealed.matches(it) }
    return when (body.keys().asSequence().toSet()) {
        setOf("state", "calls", "left", "resets_in") -> {
            val calls = (body.opt("calls") as? JSONArray)?.takeIf { it.length() in 1..64 } ?: return null
            StepReply.Calls(state ?: return null, List(calls.length()) { (calls.opt(it) as? JSONObject)?.call() ?: return null }, left, resets)
        }
        setOf("state", "says", "left", "resets_in") -> if (state == null && !body.isNull("state")) null else StepReply.Says(state, body.opt("says") as? String ?: return null, left, resets)
        setOf("stopped", "left", "resets_in") -> when (body.opt("stopped")) {
            "refused" -> StepReply.Stopped(refused = true, left, resets)
            "cut" -> StepReply.Stopped(refused = false, left, resets)
            else -> null
        }
        else -> null
    }
}

private fun JSONObject.call(): StepReply.Call? {
    if (keys().asSequence().toSet() != setOf("id", "name", "arguments")) return null
    val (id, name, arguments) = listOf("id", "name", "arguments").map { opt(it) as? String ?: return null }
    return StepReply.Call(id, name, arguments).takeIf { id.length in 1..200 && tool.matches(name) }
}

/** `{"code": "…"}`이나 `{"code": "…", "resets_in": 3600}`. 다른 모양이면 코드가 빈 글이다. */
internal fun failure(status: Int, text: String?): StepReply.Failed {
    val body = text?.json()?.takeIf { it.keys().asSequence().toSet() in setOf(setOf("code"), setOf("code", "resets_in")) }
    return StepFailure.of(status, body?.opt("code") as? String ?: "").let { StepReply.Failed(it, body?.resets(), it.kept) }
}

private fun JSONObject.resets(): Int? = (opt("resets_in") as? Int)?.takeIf { it in 1..86_400 }

/**
 * 서버에서 온 글은 모두 여기서 푼다. 뒤에 다른 글이 붙어 있으면 JSON 하나가 아니다.
 * 깊게 겹친 글은 스택을 넘치게 하고, 그것은 Exception이 아니라서 따로 잡지 않으면 앱이 꺼진다. 답의 글에도 괄호가 많을 수 있어 세어서 거르지 않는다.
 */
internal fun String.json(): JSONObject? = try {
    JSONTokener(this).run { (nextValue() as? JSONObject)?.takeIf { nextClean() == '\u0000' } }
} catch (_: JSONException) {
    null
} catch (_: StackOverflowError) {
    null
}
