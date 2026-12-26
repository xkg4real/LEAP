package io.github.xkg4real.leap.date

fun fullDate(day: Long) = LocalDate.ofEpochDay(day).run { "${year}년 ${monthValue}월 ${dayOfMonth}일" }

/** 올해 날짜에는 연도를 적지 않는다. */
fun shortDate(day: Long, today: Long) = LocalDate.ofEpochDay(day).run {
    if (year == LocalDate.ofEpochDay(today).year) "${monthValue}월 ${dayOfMonth}일" else fullDate(day)
}
