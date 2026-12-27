package io.github.xkg4real.leap.outside

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal enum class SentResult(val label: String) {
    /** 답이 오기 전이거나 끝내 오지 않았다. 문장이 전달됐는지 휴대폰은 알 수 없다. */
    UNKNOWN("답을 받지 못했어요"),
    READ("뜻을 해석해 받았어요"),
    LIMIT("하루 횟수를 넘어 해석하지 않았어요"),
}

internal data class SentSentence(val id: Long, val at: Long, val text: String, val provider: String, val result: SentResult)

/** 외부 AI에 보낸 문장의 목록. 결제 기록과 키와 파일을 따로 쓰고, 이 휴대폰 밖으로 나가지 않는다. */
internal class SentLog(context: Context) {
    private val file = LockedFile(context, "sent.v1", "leap.sent.v1")

    @Synchronized
    fun read(now: Long): List<SentSentence> {
        val entries = load()
        // 기한이 지난 문장은 화면에서만 숨기지 않고 파일에서도 지운다.
        return entries.filter { it.recent(now) }.also { if (it.size < entries.size) save(it) }
    }

    @Synchronized
    fun start(text: String, provider: String, now: Long): Long {
        val kept = load().filter { it.recent(now) }
        val id = (kept.maxOfOrNull { it.id } ?: 0) + 1
        save((kept + SentSentence(id, now, text, provider, SentResult.UNKNOWN)).takeLast(MAX_COUNT))
        return id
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
            SentSentence(entry.getLong("id"), entry.getLong("at"), entry.getString("text"), entry.getString("provider"),
                SentResult.valueOf(entry.getString("result")))
        }
    }

    private fun save(entries: List<SentSentence>) {
        val json = JSONArray()
        for (entry in entries) json.put(JSONObject().put("id", entry.id).put("at", entry.at).put("text", entry.text)
            .put("provider", entry.provider).put("result", entry.result.name))
        file.write(json.toString().encodeToByteArray())
    }

    companion object {
        const val MAX_COUNT = 100
        const val MAX_DAYS = 90
    }
}
