package io.github.xkg4real.leap.json

/**
 * 기록 파일에 쓰는 작은 JSON. 외부 라이브러리 없이 두 앱이 같은 파일을 읽고 쓰게 한다.
 * 쓰는 모양은 안드로이드의 org.json과 글자까지 같다. 읽을 때는 앱이 쓰지 않는 모양을 짐작해 맞추지 않고 거절한다.
 */
internal class JsonObject {
    private val values = LinkedHashMap<String, Any?>()
    val keys: Set<String> get() = values.keys

    /** 값이 없으면 항목을 만들지 않는다. */
    fun put(name: String, value: Any?): JsonObject {
        if (value != null) values[name] = value
        return this
    }

    /** 파일에 적힌 null은 없는 값이 아니라 잘못된 값이다. */
    fun read(name: String, value: Any?) { values[name] = value }

    fun has(name: String) = name in values
    fun hasValue(name: String) = values[name] != null
    fun string(name: String): String = take(name)
    fun boolean(name: String): Boolean = take(name)
    fun long(name: String): Long = take(name)
    fun int(name: String): Int = long(name).also { require(it in Int.MIN_VALUE..Int.MAX_VALUE) { "$name 값이 너무 커요" } }.toInt()
    fun list(name: String): JsonList = take(name)
    fun child(name: String): JsonObject = take(name)

    fun stringOrNull(name: String): String? = if (has(name)) string(name) else null
    fun longOrNull(name: String): Long? = if (has(name)) long(name) else null

    /** 모델이 쓴 인자처럼 비운 자리에 null을 적는 글을 읽는다. 기록 파일은 위의 함수로 엄격하게 읽는다. */
    fun textOrNull(name: String): String? = if (values[name] == null) null else string(name)
    fun wholeOrNull(name: String): Long? = if (values[name] == null) null else long(name)
    fun flagOrNull(name: String): Boolean? = if (values[name] == null) null else boolean(name)
    fun textsOrNull(name: String): List<String>? = if (values[name] == null) null else list(name).strings()

    // 잘못된 파일의 내용은 사용자의 기록이므로 오류 문구에 넣지 않는다.
    private inline fun <reified T> take(name: String): T =
        requireNotNull(values[name] as? T) { "$name 항목이 없거나 형식이 달라요" }

    override fun toString() = buildString { write(this@JsonObject) }

    internal fun writeTo(out: StringBuilder) {
        out.append('{')
        var first = true
        for ((name, value) in values) {
            if (!first) out.append(',')
            first = false
            out.quote(name)
            out.append(':')
            out.write(value)
        }
        out.append('}')
    }
}

internal class JsonList(private val values: List<Any?>) {
    fun objects(): List<JsonObject> = all()
    fun strings(): List<String> = all()
    fun longs(): List<Long> = all()

    private inline fun <reified T> all(): List<T> =
        values.map { requireNotNull(it as? T) { "목록에 형식이 다른 값이 있어요" } }

    override fun toString() = buildString { write(this@JsonList) }

    internal fun writeTo(out: StringBuilder) {
        out.append('[')
        values.forEachIndexed { index, value ->
            if (index > 0) out.append(',')
            out.write(value)
        }
        out.append(']')
    }
}

private fun StringBuilder.write(value: Any?) {
    when (value) {
        is JsonObject -> value.writeTo(this)
        is JsonList -> value.writeTo(this)
        is String -> quote(value)
        is Long, is Int, is Boolean -> append(value.toString())
        else -> throw IllegalArgumentException("기록 파일에 쓸 수 없는 값이에요")
    }
}

private fun StringBuilder.quote(text: String) {
    append('"')
    for (c in text) when (c) {
        '"', '\\', '/' -> append('\\').append(c)
        '\t' -> append("\\t")
        '\b' -> append("\\b")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\u000C' -> append("\\f")
        else -> if (c.code <= 0x1F) append("\\u").append(c.code.toString(16).padStart(4, '0')) else append(c)
    }
    append('"')
}

/** 객체는 [JsonObject], 목록은 [JsonList], 정수는 Long으로 돌려준다. 기록 파일에는 소수가 없으므로 읽지 않는다. */
internal fun parseJson(text: String): Any? = JsonReader(text).document()

private const val MAX_DEPTH = 32

private class JsonReader(private val text: String) {
    private var at = 0

    fun document(): Any? {
        val value = value(0)
        space()
        check(at == text.length)
        return value
    }

    private fun check(valid: Boolean) = require(valid) { "기록 파일의 형식이 달라요. ${at}번째 글자" }

    private fun space() { while (at < text.length && text[at] in " \t\r\n") at++ }

    private fun next(): Char {
        check(at < text.length)
        return text[at++]
    }

    private fun take(c: Char): Boolean {
        space()
        if (at >= text.length || text[at] != c) return false
        at++
        return true
    }

    private fun word(word: String) {
        check(text.startsWith(word, at))
        at += word.length
    }

    private fun value(depth: Int): Any? {
        // 꾸며 낸 파일이 스택을 넘치게 하지 못하게 한다.
        check(depth <= MAX_DEPTH)
        space()
        check(at < text.length)
        return when (text[at]) {
            '{' -> readObject(depth)
            '[' -> readList(depth)
            '"' -> readString()
            't' -> { word("true"); true }
            'f' -> { word("false"); false }
            'n' -> { word("null"); null }
            else -> readLong()
        }
    }

    private fun readObject(depth: Int): JsonObject {
        val result = JsonObject()
        at++
        if (take('}')) return result
        do {
            space()
            check(at < text.length && text[at] == '"')
            val name = readString()
            check(take(':') && !result.has(name))
            result.read(name, value(depth + 1))
        } while (take(','))
        check(take('}'))
        return result
    }

    private fun readList(depth: Int): JsonList {
        val values = mutableListOf<Any?>()
        at++
        if (take(']')) return JsonList(values)
        do values.add(value(depth + 1)) while (take(','))
        check(take(']'))
        return JsonList(values)
    }

    private fun readString(): String {
        at++
        val out = StringBuilder()
        while (true) {
            when (val c = next()) {
                '"' -> return out.toString()
                '\\' -> out.append(escaped())
                else -> out.append(c)
            }
        }
    }

    private fun escaped(): Char = when (val c = next()) {
        '"', '\\', '/' -> c
        't' -> '\t'
        'b' -> '\b'
        'n' -> '\n'
        'r' -> '\r'
        'f' -> '\u000C'
        'u' -> {
            check(at + 4 <= text.length)
            val code = text.substring(at, at + 4)
            check(code.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' })
            at += 4
            code.toInt(16).toChar()
        }
        else -> throw IllegalArgumentException("기록 파일의 형식이 달라요. ${at}번째 글자")
    }

    private fun readLong(): Long {
        val start = at
        if (text[at] == '-') at++
        val digits = at
        while (at < text.length && text[at] in '0'..'9') at++
        check(at > digits)
        val number = text.substring(start, at).toLongOrNull()
        check(at == digits + 1 || text[digits] != '0')
        check(at == text.length || text[at] !in ".eE")
        return requireNotNull(number) { "기록 파일의 형식이 달라요. ${at}번째 글자" }
    }
}
