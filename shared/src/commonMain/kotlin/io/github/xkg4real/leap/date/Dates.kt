package io.github.xkg4real.leap.date

/**
 * 시각과 시간대가 없는 날짜. 아이폰에는 `java.time`이 없어서 앱이 쓰는 기능만 같은 이름으로 만들었다.
 * 1년부터 9999년까지만 다룬다. 오늘이 며칠인지는 시간대를 아는 각 앱이 정해 [ofEpochDay]로 넘긴다.
 */
class LocalDate private constructor(private val epochDay: Long) : Comparable<LocalDate> {
    val year: Int
    val monthValue: Int
    val dayOfMonth: Int

    init {
        require(epochDay in FIRST_DAY..LAST_DAY) { "다룰 수 없는 날짜예요" }
        // 달력은 400년(146,097일)마다 되풀이된다. 3월부터 세면 윤일이 해의 마지막 날이 되어 계산이 단순하다.
        val days = epochDay + MARCH_FIRST_OF_YEAR_0
        val inEra = days % DAYS_PER_ERA
        val yearOfEra = (inEra - inEra / 1_460 + inEra / 36_524 - inEra / 146_096) / 365
        val dayOfYear = inEra - (365 * yearOfEra + yearOfEra / 4 - yearOfEra / 100)
        val fromMarch = (5 * dayOfYear + 2) / 153
        dayOfMonth = (dayOfYear - (153 * fromMarch + 2) / 5 + 1).toInt()
        monthValue = (if (fromMarch < 10) fromMarch + 3 else fromMarch - 9).toInt()
        year = (days / DAYS_PER_ERA * 400 + yearOfEra).toInt() + if (monthValue <= 2) 1 else 0
    }

    fun toEpochDay() = epochDay
    fun lengthOfMonth() = YearMonth.from(this).lengthOfMonth()
    fun withDayOfMonth(day: Int) = of(year, monthValue, day)
    fun plusDays(days: Long) = LocalDate(epochDay + days)
    fun minusDays(days: Long) = LocalDate(epochDay - days)

    /** 31일의 한 달 뒤처럼 없는 날짜는 그 달의 말일로 맞춘다. */
    fun plusMonths(months: Long) = YearMonth.from(this).plusMonths(months).let { it.atDay(minOf(dayOfMonth, it.lengthOfMonth())) }
    fun minusMonths(months: Long) = plusMonths(-months)

    override fun compareTo(other: LocalDate) = epochDay.compareTo(other.epochDay)
    override fun equals(other: Any?) = other is LocalDate && other.epochDay == epochDay
    override fun hashCode() = epochDay.hashCode()
    override fun toString() = "${YearMonth.from(this)}-${dayOfMonth.toString().padStart(2, '0')}"

    companion object {
        private const val DAYS_PER_ERA = 146_097L
        private const val MARCH_FIRST_OF_YEAR_0 = 719_468L
        private const val FIRST_DAY = -719_162L
        private const val LAST_DAY = 2_932_896L

        fun ofEpochDay(epochDay: Long) = LocalDate(epochDay)

        fun of(year: Int, month: Int, day: Int): LocalDate {
            require(day in 1..YearMonth.of(year, month).lengthOfMonth()) { "없는 날짜예요" }
            val shifted = if (month <= 2) year - 1 else year
            val yearOfEra = shifted % 400L
            val dayOfYear = (153 * (if (month > 2) month - 3 else month + 9) + 2) / 5 + day - 1
            return LocalDate(shifted / 400 * DAYS_PER_ERA + yearOfEra * 365 + yearOfEra / 4 - yearOfEra / 100 + dayOfYear - MARCH_FIRST_OF_YEAR_0)
        }
    }
}

/** 날짜가 없는 달. 저장 파일에는 [toString]의 "2026-12" 형식으로 적는다. */
class YearMonth private constructor(private val months: Int) : Comparable<YearMonth> {
    val year get() = months / 12
    val monthValue get() = months % 12 + 1

    fun lengthOfMonth() = when (monthValue) {
        2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }
    fun atDay(day: Int) = LocalDate.of(year, monthValue, day)
    fun atEndOfMonth() = atDay(lengthOfMonth())
    fun plusMonths(count: Long): YearMonth {
        require(count in -LAST_MONTH..LAST_MONTH && months + count in FIRST_MONTH..LAST_MONTH) { "다룰 수 없는 달이에요" }
        return YearMonth((months + count).toInt())
    }
    fun minusMonths(count: Long) = plusMonths(-count)

    /** [other]까지 남은 달 수. [other]가 먼저면 음수다. */
    fun monthsUntil(other: YearMonth) = (other.months - months).toLong()

    override fun compareTo(other: YearMonth) = months.compareTo(other.months)
    override fun equals(other: Any?) = other is YearMonth && other.months == months
    override fun hashCode() = months
    override fun toString() = "${year.toString().padStart(4, '0')}-${monthValue.toString().padStart(2, '0')}"

    companion object {
        private const val FIRST_MONTH = 12L
        private const val LAST_MONTH = 9999 * 12L + 11
        private val written = Regex("[0-9]{4}-[0-9]{2}")

        fun of(year: Int, month: Int): YearMonth {
            require(year in 1..9999 && month in 1..12) { "없는 달이에요" }
            return YearMonth(year * 12 + month - 1)
        }
        fun from(date: LocalDate) = of(date.year, date.monthValue)
        fun parse(text: String): YearMonth {
            require(written.matches(text)) { "달은 2026-12처럼 적어요" }
            return of(text.take(4).toInt(), text.takeLast(2).toInt())
        }
    }
}
