package io.github.xkg4real.leap.rules

import io.github.xkg4real.leap.assistant.won
import io.github.xkg4real.leap.concept.MAX_ASSET

/** 먼저 잔액과 이번 달 청구액을 확인하고, 같은 날의 일정은 주제별로 한 번씩만 알린다. */
internal enum class Topic(val label: String) {
    CASH("입출금·현금 잔액"), BILLS("매월 원화 정기지출"), SUBSCRIPTION("구독 결제"), SALARY("월급일"), REVIEW("점검일"),
}

internal data class Condition(val topic: Topic, val value: Long, val inclusive: Boolean = false) {
    init {
        when (topic) {
            Topic.CASH, Topic.BILLS -> require(value in 1..MAX_ASSET)
            else -> require(!inclusive && value in 1..31)
        }
    }

    val id get() = "${topic.name}-$value-${if (inclusive) 1 else 0}"
    val title get() = topic.label + " " + when (topic) {
        Topic.CASH -> won(value) + if (inclusive) " 이하" else " 미만"
        Topic.BILLS -> won(value) + if (inclusive) " 이상" else " 초과"
        else -> "${value}일 전"
    }

    // 원 단위에서 '30만 원 미만'과 '299,999원 이하'는 같은 조건이다.
    val boundary get() = when {
        !inclusive -> value
        topic == Topic.CASH -> value + 1
        else -> value - 1
    }
}

// 자유 입력은 한 문장 전체를 검사한다. 숫자 중간 공백을 없애면 '3 5만 원'이 35만 원으로 바뀐다.
private val splitDigits = Regex("[0-9] +[0-9]")
private const val MONEY = "([1-9][0-9]{0,11}|[1-9][0-9]{0,2}(?:,[0-9]{3}){1,3})(천|만|억)?원"
private const val NOTICE = "(?:알려(?:줘|주세요)|알림(?:줘|주세요|설정해줘)|말해(?:줘|주세요))"
private val balance = Regex(
    "(?:매일)?(?:입출금·현금잔액|현금잔액|통장잔액|잔액|현금)[이가]?" + MONEY +
        "(미만(?:이면|일때|일경우)|이하(?:이면|일때|일경우)|보다적으면|보다낮으면|(?:아래|밑)(?:면|으?로(?:떨어지면|내려가면)))" + NOTICE,
)
private val recurring = Regex(
    "(?:매월|매달|월)?(?:원화)?정기지출(?:합계)?[이가]?" + MONEY +
        "(초과(?:하면|시|일때)|이상(?:이면|일때|일경우)|[을를]?넘으면|보다많으면)" + NOTICE,
)
private val upcoming = Regex(
    "(구독(?:료)?결제일?|구독갱신일?|월급날|월급일|급여일|점검일|확인할일)([1-9][0-9]?일|하루|이틀|사흘|일주일)전에?" + NOTICE,
)

internal fun readCondition(text: String): Condition? {
    if (text.length !in 1..160 || text.any { it.isISOControl() } || splitDigits.containsMatchIn(text)) return null
    val sentence = text.replace(" ", "").removeSuffix(".").removeSuffix("!")
    upcoming.matchEntire(sentence)?.let { match ->
        val (event, lead) = match.destructured
        val topic = when (event) {
            "급여일", "월급일", "월급날" -> Topic.SALARY
            "점검일", "확인할일" -> Topic.REVIEW
            else -> Topic.SUBSCRIPTION
        }
        val days = when (lead) {
            "하루" -> 1L
            "이틀" -> 2L
            "사흘" -> 3L
            "일주일" -> 7L
            else -> lead.removeSuffix("일").toLong()
        }
        return Condition(topic, days.takeIf { it <= 31 } ?: return null)
    }
    val low = balance.matchEntire(sentence)
    val match = low ?: recurring.matchEntire(sentence) ?: return null
    val (digits, unit, operator) = match.destructured
    val factor = when (unit) { "천" -> 1_000L; "만" -> 10_000L; "억" -> 100_000_000L; else -> 1L }
    val number = digits.replace(",", "").toLong()
    if (number > MAX_ASSET / factor) return null
    return Condition(if (low != null) Topic.CASH else Topic.BILLS, number * factor, operator.startsWith("이"))
}
