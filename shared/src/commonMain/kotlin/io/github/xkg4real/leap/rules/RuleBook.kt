package io.github.xkg4real.leap.rules

import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.json.JsonList
import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson

/** 각 규칙에 마지막 6번만 저장한다. 원문·잔액·결제처·식별자는 기록에 넣지 않는다. */
private const val HISTORY = 6

internal data class ActiveRule(val condition: Condition, val days: List<LocalDate> = emptyList()) {
    private fun later(a: LocalDate, b: LocalDate) = when (condition.topic) {
        Topic.BILLS -> YearMonth.from(a) > YearMonth.from(b)
        else -> a > b
    }

    init {
        require(days.size <= HISTORY && days.zipWithNext().all { (newer, older) -> later(newer, older) })
    }

    // 기기 날짜를 과거로 바꿔도 이미 확인한 기간으로 돌아가 재실행하지 않는다.
    fun record(today: LocalDate) = if (days.isEmpty() || later(today, days.first())) {
        copy(days = listOf(today) + days.take(HISTORY - 1))
    } else this

    fun encode() = JsonObject().put("topic", condition.topic.name).put("value", condition.value)
        .put("inclusive", condition.inclusive).put("days", JsonList(days.map { it.toEpochDay() }))
}

internal fun List<ActiveRule>.encode(): String = if (isEmpty()) "" else {
    JsonObject().put("version", 1).put("rules", JsonList(map { it.encode() })).toString()
}

/** 비어 있을 때만 새로 시작한다. 앱에서 쓰지 않는 형식이거나 다른 버전이면 원본을 보존한다. */
internal fun decodeBook(raw: String): List<ActiveRule>? {
    if (raw.isEmpty()) return emptyList()
    if (raw.length > 8192 || raw.first() != '{' || raw.last() != '}') return null
    return try {
        val file = parseJson(raw) as? JsonObject ?: return null
        if (file.int("version") != 1) return null
        val entries = file.list("rules").objects()
        if (entries.size > Topic.entries.size) return null
        val rules = entries.map { item ->
            val condition = Condition(Topic.valueOf(item.string("topic")), item.long("value"), item.boolean("inclusive"))
            ActiveRule(condition, item.list("days").longs().map { LocalDate.ofEpochDay(it) })
        }
        rules.takeIf {
            it.zipWithNext().all { (a, b) -> a.condition.topic < b.condition.topic } && it.encode() == raw
        }
    } catch (_: IllegalArgumentException) {
        null
    }
}
