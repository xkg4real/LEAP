package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

private val otherPeriod = Regex(
    """(지난|저번|다음|담|이전)\s*달|전월|익월|작년|내년|내후년|(지난|다음)\s*해(?!지)|""" +
        """(한|두|세|네|[0-9]+)\s*(년|개월|달)\s*(전|뒤|후)"""
)
private val checkYear = Regex("""(?<![0-9])([0-9]{4}|[0-9]{2})\s*년""")
private val checkMonth = Regex("""(?<![0-9])([0-9]{1,2})\s*월""")
private val numericDate = Regex("""(?<![0-9])([0-9]{4})[-./]([0-9]{1,2})(?![0-9])""")
private val relativeDay = Regex("어제|그제|그저께|내일|모레|글피")

/** 입출금 확인은 당월에만 남긴다. 여러 달을 함께 말해도 다른 달이 하나라도 있으면 보류한다. */
internal fun outsideCheckMonth(question: String, today: LocalDate): Boolean {
    val text = monthsInDigits(question)
    if (otherPeriod.containsMatchIn(text)) return true
    if (checkYear.findAll(text).any {
            val year = it.groupValues[1]
            (if (year.length == 2) 2000 + year.toInt() else year.toInt()) != today.year
        }) return true
    // timing은 ‘1월에’의 ‘월에’를 결제 주기로도 읽으므로, 달을 직접 말한 곳은 숫자 전체를 비교한다.
    if (checkMonth.findAll(text).any { it.groupValues[1].toInt() != today.monthValue }) return true
    if (numericDate.findAll(text).any {
            it.groupValues[1].toInt() != today.year || it.groupValues[2].toInt() != today.monthValue
        }) return true
    return relativeDay.findAll(text).any {
        val day = timing(it.value, today, completed = true).date
        day != null && YearMonth.from(day) != YearMonth.from(today)
    }
}
