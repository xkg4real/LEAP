package io.github.xkg4real.leap.collect

/**
 * 수집 기록 파일의 한 줄을 만든다. 파일은 한 줄에 JSON 객체 하나가 들어가는 형식 (JSON Lines)이다.
 * 안드로이드와 아이폰이 같은 형식으로 쓰도록 공용 코어에 둔다.
 *
 * 줄의 종류는 `kind`로 구분한다.
 * - `notification`: 알림 원문 한 건
 * - `event`: 수집 서비스의 연결, 끊김 같은 사건. 서비스가 살아 있던 구간을 따질 때 쓴다
 *
 * 값이 없는 항목은 줄에 넣지 않는다.
 */
object CollectRecord {

    /**
     * 줄의 형식이 바뀌면 올린다.
     * - 1: 처음 형식. `mode`는 `all` 또는 `amount_only`
     * - 2: `amount_only`를 없애고 `senders` (보낸 곳 지정)를 넣음. 항목 구성은 같음
     */
    const val SCHEMA = 2

    const val KIND_NOTIFICATION = "notification"
    const val KIND_EVENT = "event"

    fun notificationLine(
        notification: RawNotification,
        mode: CollectMode,
        recordedAtEpochMillis: Long,
    ): String = JsonLine()
        .put("schema", SCHEMA.toLong())
        .put("kind", KIND_NOTIFICATION)
        .put("platform", notification.platform.code)
        .put("app", notification.sourceApp)
        .put("mode", mode.code)
        .put("postedAt", notification.postedAtEpochMillis)
        .put("recordedAt", recordedAtEpochMillis)
        .put("title", notification.title)
        .put("text", notification.text)
        .put("bigText", notification.bigText)
        .put("subText", notification.subText)
        .put("channel", notification.channelId)
        .put("key", notification.key)
        .put("groupSummary", notification.isGroupSummary)
        .end()

    fun eventLine(type: String, atEpochMillis: Long): String = JsonLine()
        .put("schema", SCHEMA.toLong())
        .put("kind", KIND_EVENT)
        .put("type", type)
        .put("at", atEpochMillis)
        .end()
}

/** JSON 객체 하나를 한 줄로 쓴다. 줄바꿈이 들어갈 수 있는 글자는 모두 이스케이프한다. */
internal class JsonLine {
    private val out = StringBuilder("{")
    private var first = true

    fun put(name: String, value: String?): JsonLine {
        if (value == null) return this
        key(name)
        out.append('"')
        appendEscaped(value)
        out.append('"')
        return this
    }

    fun put(name: String, value: Long): JsonLine {
        key(name)
        out.append(value)
        return this
    }

    fun put(name: String, value: Boolean): JsonLine {
        key(name)
        out.append(if (value) "true" else "false")
        return this
    }

    fun end(): String = out.append('}').toString()

    private fun key(name: String) {
        if (!first) out.append(',')
        first = false
        out.append('"')
        appendEscaped(name)
        out.append("\":")
    }

    private fun appendEscaped(value: String) {
        var i = 0
        while (i < value.length) {
            val c = value[i]
            when {
                c == '"' -> out.append("\\\"")
                c == '\\' -> out.append("\\\\")
                c == '\n' -> out.append("\\n")
                c == '\r' -> out.append("\\r")
                c == '\t' -> out.append("\\t")
                c.code < 0x20 || isLineBreakLike(c) -> appendUnicodeEscape(c)
                c.isHighSurrogate() && i + 1 < value.length && value[i + 1].isLowSurrogate() -> {
                    out.append(c).append(value[i + 1])
                    i++
                }
                // 짝이 없는 서러게이트는 파일로 쓸 때 깨지므로 이스케이프한다.
                c.isSurrogate() -> appendUnicodeEscape(c)
                else -> out.append(c)
            }
            i++
        }
    }

    /** 줄 단위로 읽는 도구가 줄바꿈으로 볼 수 있는 글자 (U+0085, U+2028, U+2029). */
    private fun isLineBreakLike(c: Char): Boolean =
        c.code == 0x85 || c.code == 0x2028 || c.code == 0x2029

    private fun appendUnicodeEscape(c: Char) {
        out.append("\\u").append(c.code.toString(16).padStart(4, '0'))
    }
}
