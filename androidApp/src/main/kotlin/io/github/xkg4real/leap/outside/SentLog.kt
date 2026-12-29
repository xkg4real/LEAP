package io.github.xkg4real.leap.outside

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal enum class SentResult(val label: String) {
    /** 답이 오기 전이거나 끝내 오지 않았다. 문장이 전달됐는지 휴대폰은 알 수 없다. */
    UNKNOWN("답을 받지 못했어요"),
    READ("뜻을 해석해 받았어요"),
    /** 비서의 답. */
    ANSWERED("답을 받았어요"),
    LIMIT("하루 횟수를 넘어 해석하지 않았어요"),
    /** LEAP 서버가 받자마자 돌려보냈다. */
    RETURNED("LEAP 서버까지만 갔고 AI 회사에는 보내지 않았어요"),
}

internal data class SentSentence(
    val id: Long, val at: Long, val text: String, val provider: String, val result: SentResult,
    /** 비서가 답하느라 보낸 횟수. 문장 하나만 보냈으면 0이다. */
    val requests: Int = 0,
    /** 비서가 함께 보낸 앞말의 수와 기록의 종류, 건수. */
    val kinds: Map<String, Int> = emptyMap(),
) {
    /** "정기지출 12건, 결제 합계 2달 · 요청 4번". 해지는 "해지 화면 12번 · 요청 13번"이다. */
    val along: String? get() = if (requests == 0) null else kinds.entries.joinToString(", ") { (kind, count) ->
        "$kind $count" + if (kind.endsWith("합계")) "달" else if (kind.endsWith("화면") || kind == TALK) "번" else "건"
    }.ifEmpty { "함께 보낸 기록 없음" } + " · 요청 ${requests}번"
}

/** 비서와 앞서 나눈 말. 조회한 이름과 금액이 들어 있을 수 있어, 기록을 새로 찾아보지 않았어도 함께 보냈다고 적는다. */
internal const val TALK = "앞에서 나눈 말"

/** 외부 AI에 보낸 내역. 결제 기록과 키와 파일을 따로 쓰고, 이 휴대폰 밖으로 나가지 않는다. */
internal class SentLog(context: Context) {
    private val file = LockedFile(context, "sent.v1", "leap.sent.v1")

    @Synchronized
    fun read(now: Long): List<SentSentence> {
        val entries = load()
        // 기한이 지난 문장은 화면에서만 숨기지 않고 파일에서도 지운다.
        return entries.filter { it.recent(now) }.also { if (it.size < entries.size) save(it) }
    }

    @Synchronized
    fun start(text: String, provider: String, now: Long, requests: Int = 0, kinds: Map<String, Int> = emptyMap()): Long {
        val kept = load().filter { it.recent(now) }
        val id = (kept.maxOfOrNull { it.id } ?: 0) + 1
        save((kept + SentSentence(id, now, text, provider, SentResult.UNKNOWN, requests, kinds)).takeLast(MAX_COUNT))
        return id
    }

    /** 이어서 보내는 요청 하나와 거기에 담는 기록. 이 요청의 답은 아직 오지 않았다. 그사이 목록을 지웠으면 적을 곳이 없으므로 예외를 던진다. */
    @Synchronized
    fun more(id: Long, kinds: Map<String, Int>) {
        val entries = load()
        check(entries.any { it.id == id })
        save(entries.map { entry ->
            if (entry.id != id) entry
            else entry.copy(result = SentResult.UNKNOWN, requests = entry.requests + 1, kinds = (entry.kinds.keys + kinds.keys).associateWith { (entry.kinds[it] ?: 0) + (kinds[it] ?: 0) })
        })
    }

    /** 기다리는 동안 기록을 지웠으면 되살리지 않는다. */
    @Synchronized
    fun finish(id: Long, result: SentResult) {
        val entries = load()
        if (entries.any { it.id == id }) save(entries.map { if (it.id == id) it.copy(result = result) else it })
    }

    @Synchronized
    fun clear() = file.clear()

    // 시계를 뒤로 돌려도 기록이 사라지지 않게 미래의 시각은 남긴다.
    private fun SentSentence.recent(now: Long) = now - at <= MAX_DAYS * 86_400_000L

    private fun load(): List<SentSentence> {
        val entries = JSONArray((file.read() ?: return emptyList()).decodeToString(throwOnInvalidSequence = true))
        return List(entries.length()) {
            val entry = entries.getJSONObject(it)
            // 횟수와 종류는 0.12.0부터 적는다. 그 전에 적은 문장에는 없다.
            val kinds = entry.optJSONObject("kinds")
            SentSentence(entry.getLong("id"), entry.getLong("at"), entry.getString("text"), entry.getString("provider"),
                SentResult.valueOf(entry.getString("result")), entry.optInt("requests"),
                kinds?.keys()?.asSequence()?.associateWith(kinds::getInt).orEmpty())
        }
    }

    private fun save(entries: List<SentSentence>) {
        val json = JSONArray()
        for (entry in entries) json.put(JSONObject().put("id", entry.id).put("at", entry.at).put("text", entry.text)
            .put("provider", entry.provider).put("result", entry.result.name).put("requests", entry.requests).put("kinds", JSONObject(entry.kinds)))
        file.write(json.toString().encodeToByteArray())
    }

    companion object {
        const val MAX_COUNT = 100
        const val MAX_DAYS = 90
    }
}
