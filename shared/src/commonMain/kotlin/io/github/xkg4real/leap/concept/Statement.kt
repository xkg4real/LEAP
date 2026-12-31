package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.automation.PayeeCategory.*
import io.github.xkg4real.leap.automation.payeeCategory
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/** 입력 행, 계좌, 거래 상대, 파일명은 분석 중에만 읽고 결과에 넣지 않는다. */
data class StatementTotals(
    val rows: Int,
    val income: Long,
    val spending: Long,
    val categories: Map<String, Long>,
)

data class StatementMonth(val month: YearMonth, val unique: StatementTotals, val all: StatementTotals) {
    val duplicates get() = all.rows - unique.rows
}

data class StatementAnalysis(val months: List<StatementMonth>, val skipped: Int, val reversals: Int)

const val STATEMENT_LIMIT = 2 * 1024 * 1024

private class Totals {
    var rows = 0
    var income = 0L
    var spending = 0L
    val categories = mutableMapOf<String, Long>()

    fun add(amount: Long, category: String) {
        rows++
        if (amount > 0) income += amount
        else {
            spending -= amount
            categories[category] = (categories[category] ?: 0L) - amount
        }
    }

    fun result() = StatementTotals(rows, income, spending, categories.toMap())
}

private class MonthTotals {
    val unique = Totals()
    val all = Totals()
}

/** 한 파일씩 독립적으로 센다. 같은 날 같은 금액이어도 모든 열이 같을 때에만 중복 후보로 본다. */
fun parseStatement(csv: String): StatementAnalysis {
    require(csv.length <= STATEMENT_LIMIT && '\u0000' !in csv)
    var header: Columns? = null
    var lines = 0
    var skipped = 0
    var reversals = 0
    val seen = hashSetOf<List<String>>()
    val totals = mutableMapOf<YearMonth, MonthTotals>()
    readCsv(csv.removePrefix("\uFEFF")) { row ->
        val columns = header
        if (columns == null) {
            require(++lines <= 16)
            header = columnsOf(row)
            return@readCsv
        }
        val month = if (row.size == columns.size) monthOf(row[columns.date]) else null
        if (month == null || !columns.isWon(row)) {
            skipped++
            return@readCsv
        }
        if (columns.reversed(row)) {
            reversals++
            return@readCsv
        }
        val amount = columns.amount(row)
        if (amount == null || amount == 0L) {
            skipped++
            return@readCsv
        }
        val category = if (amount > 0) "" else columns.category(row)
        val group = totals.getOrPut(month) { MonthTotals() }
        group.all.add(amount, category)
        if (seen.add(row)) group.unique.add(amount, category)
    }
    require(totals.isNotEmpty())
    val months = totals.map { (month, group) -> StatementMonth(month, group.unique.result(), group.all.result()) }
    return StatementAnalysis(months.sortedByDescending { it.month }, skipped, reversals)
}

// 따옴표 안의 쉼표, ""와 줄바꿈은 같은 셀이다. 열이 밀릴 위험이 있으면 파일 전체를 거절한다.
private fun readCsv(text: String, consume: (List<String>) -> Unit) {
    var i = 0
    var rows = 0
    while (i < text.length) {
        require(++rows <= 10_000)
        val line = mutableListOf<String>()
        do {
            require(line.size < 96)
            val cell = StringBuilder()
            if (text.getOrNull(i) == '"') {
                i++
                while (true) {
                    require(i < text.length && cell.length <= 4096)
                    val c = text[i++]
                    if (c != '"') cell.append(c)
                    else if (text.getOrNull(i) == '"') {
                        cell.append('"')
                        i++
                    } else break
                }
                while (text.getOrNull(i) == ' ' || text.getOrNull(i) == '\t') i++
            } else {
                while (i < text.length && text[i] !in ",\r\n") {
                    require(text[i] != '"' && cell.length < 4096)
                    cell.append(text[i++])
                }
            }
            line += cell.toString().trim()
            if (text.getOrNull(i) != ',') break
            i++
        } while (true)
        require(i == text.length || text[i] in "\r\n")
        if (text.getOrNull(i) == '\r') i++
        if (text.getOrNull(i) == '\n') i++
        if (line.any { it.isNotEmpty() }) consume(line)
    }
}

private val dayPattern = Regex("""([0-9]{4})([-./])([0-9]{1,2})\2([0-9]{1,2})(?:[ T](?:[01][0-9]|2[0-3]):[0-5][0-9](?::[0-5][0-9])?)?""")
private val compactDay = Regex("""[0-9]{8}(?:(?:[01][0-9]|2[0-3])[0-5][0-9][0-5][0-9])?""")

private fun monthOf(text: String): YearMonth? {
    val date = if (compactDay.matches(text)) text.take(8)
    else {
        val parts = dayPattern.matchEntire(text)?.groupValues ?: return null
        parts[1] + parts[3].padStart(2, '0') + parts[4].padStart(2, '0')
    }
    return runCatching {
        YearMonth.from(LocalDate.of(date.take(4).toInt(), date.substring(4, 6).toInt(), date.takeLast(2).toInt()))
    }.getOrNull()
}

private val wonPattern = Regex("""[+-]?(?:[0-9]{1,12}|[0-9]{1,3}(?:,[0-9]{3}){1,3})""")
private fun String.won(): Long? {
    if (isEmpty() || this == "-") return 0L
    val value = removePrefix("₩").removeSuffix("원").trim()
    if (!wonPattern.matches(value)) return null
    return value.replace(",", "").toLongOrNull()
}

private fun String.tight() = filterNot { it.isWhitespace() }

private val dates = listOf("거래일시", "거래일자", "거래일", "거래날짜", "이용일시", "이용일자", "이용일",
    "승인일시", "승인일자", "승인일", "사용일시", "사용일자", "사용일", "결제일자", "결제일", "일자", "날짜")
private val incoming = listOf("입금", "입금액", "입금금액", "맡기신금액", "맡기신돈", "들어온돈")
private val outgoing = listOf("출금", "출금액", "출금금액", "찾으신금액", "찾으신돈", "나간돈")
private val purchases = listOf("이용금액", "사용금액", "승인금액", "결제금액", "이용액", "이용금액(원화)")
private val kinds = listOf("입출금구분", "입출금", "구분", "거래구분", "거래유형", "이용구분", "승인구분", "승인상태",
    "거래상태", "상태", "취소여부", "취소구분", "승인/취소")
private val merchants = listOf("카테고리", "업종", "업종명", "가맹점업종", "가맹점명", "가맹점", "이용가맹점",
    "이용가맹점명", "사용처", "거래내용", "내용", "적요", "거래처", "거래내역")
private val units = listOf("통화", "통화코드", "통화구분", "이용통화", "승인통화", "거래통화")

private fun columnsOf(row: List<String>): Columns? {
    val names = row.map { it.tight().removeSuffix("(원)").removeSuffix("(KRW)") }
    val date = dates.firstNotNullOfOrNull { names.indexOf(it).takeIf { index -> index >= 0 } } ?: return null
    fun indices(aliases: List<String>) = names.indices.filter { names[it] in aliases }
    val deposits = indices(incoming)
    val withdrawals = indices(outgoing)
    val split = deposits.isNotEmpty() || withdrawals.isNotEmpty()
    val money = indices(purchases + listOf("금액", "거래금액", "입출금액"))
    if (!split && money.isEmpty()) return null
    require(names.count { it == names[date] } == 1)
    if (split) require(deposits.size == 1 && withdrawals.size == 1)
    else require(money.size == 1)
    val single = if (split) -1 else money.single()
    return Columns(names, date, deposits.singleOrNull(), withdrawals.singleOrNull(), single,
        names.getOrNull(single) in purchases, indices(kinds), indices(units), indices(merchants))
}

private class Columns(
    val names: List<String>, val date: Int, val deposit: Int?, val withdrawal: Int?, val single: Int,
    val card: Boolean, val kind: List<Int>, val currency: List<Int>, val merchant: List<Int>,
) {
    val size = names.size

    fun isWon(row: List<String>) = currency.all { row[it].uppercase() in listOf("원", "원화", "KRW", "₩") }

    fun reversed(row: List<String>) = kind.any {
        val value = row[it].tight()
        (value !in listOf("미취소", "취소아님") && ("취소" in value || "환불" in value || "반품" in value)) ||
            (names[it] == "취소여부" && value.uppercase() in listOf("Y", "YES", "1", "O"))
    } || (card && (row[single].won() ?: 0L) < 0L)

    /** 입금은 양수, 출금은 음수. 방향을 알 수 없는 금액, 부호와 방향이 충돌하는 금액은 빼 둔다. */
    fun amount(row: List<String>): Long? {
        val flags = kind.map { row[it].tight() }
        if (flags.any { "거절" in it || "실패" in it || "보류" in it || "예정" in it || "대기" in it }) return null
        val credit = flags.any { it in incoming }
        val debit = flags.any { it in outgoing }
        if (credit && debit) return null
        if (deposit != null && withdrawal != null) {
            val plus = row[deposit].won() ?: return null
            val minus = row[withdrawal].won() ?: return null
            return when {
                plus > 0 && minus == 0L && !debit -> plus
                minus > 0 && plus == 0L && !credit -> -minus
                else -> null
            }
        }
        val raw = row[single]
        val amount = raw.won() ?: return null
        val explicitPlus = raw.removePrefix("₩").trimStart().startsWith("+")
        return when {
            card || debit -> if (credit || explicitPlus) null else -kotlin.math.abs(amount)
            credit -> amount.takeIf { it > 0L }
            explicitPlus || amount < 0 -> amount
            else -> null
        }
    }

    fun category(row: List<String>): String {
        for (index in merchant) {
            val name = row[index].take(60)
            if (name.isBlank()) continue
            if (name in listOf("이체", "자동이체", "카드대금", "적금")) return "금융·이체"
            if (name in listOf("식비", "식음료", "외식", "카페")) return "식비·카페"
            when (payeeCategory(name)) {
                AI, VIDEO, MUSIC, BOOK, GAME, TICKET, CLOUD -> return "콘텐츠·서비스"
                GROCERY, CAFE, DINING, DELIVERY, CONVENIENCE -> return "식비·카페"
                SHOPPING, FASHION, BEAUTY, HOME, ELECTRONICS -> return "쇼핑"
                TRANSIT, CAR, TRAVEL -> return "교통·여행"
                TELECOM, UTILITY, INSURANCE -> return "생활요금"
                FINANCE -> return "금융·이체"
                HEALTH -> return "의료"
                EDUCATION -> return "교육"
                else -> Unit
            }
        }
        return "기타"
    }
}
