package io.github.xkg4real.leap.automation

/**
 * 결제 목록에서 회사 로고 대신 보여 주는 그림의 종류. 그림은 pictograms/art.py에서 만들어 두 앱에 넣는다.
 * 업종을 모르면 [OTHER]다. 틀린 그림보다 영수증 그림이 낫다.
 */
enum class PayeeCategory {
    AI, VIDEO, MUSIC, BOOK, GAME, TICKET, CLOUD, SHOPPING, GROCERY, CONVENIENCE, CAFE, DINING, DELIVERY, FASHION, BEAUTY, HOME, ELECTRONICS,
    KIDS, PET, HOBBY, SPORTS, TRANSIT, CAR, TRAVEL, HEALTH, WASH, TELECOM, UTILITY, INSURANCE, FINANCE, EDUCATION, GIVING, BUSINESS, OTHER;

    /** 두 앱에서 그림을 찾는 이름. */
    val mark = "pay-${name.lowercase()}"
}

/** 누구나 쓰도록 허락한 회사의 로고. 허락 문구와 조건은 docs/brand-services.md에 있다. */
private val logos = mapOf("FIGMA" to "brand-figma")

/** 두 앱에 있어야 하는 그림. */
val payeeMarks = PayeeCategory.entries.map { it.mark } + logos.values

/** 이름 옆에 보여 줄 그림. 앞의 이름으로 모르면 다음 이름으로 찾는다. */
fun payeeMark(vararg names: String): String =
    names.firstNotNullOfOrNull { name -> logos[squash(name)] ?: payeeCategory(name).takeIf { it != PayeeCategory.OTHER }?.mark }
        ?: PayeeCategory.OTHER.mark

private class Rule(val word: String, val category: PayeeCategory)

/** 긴 말부터 본다. "카카오T"보다 "카카오톡선물하기"가 먼저다. */
private fun rules(table: Map<PayeeCategory, String>) =
    table.flatMap { (category, list) -> list.split(' ').map { Rule(it, category) } }.sortedByDescending { it.word.length }

private val exact by lazy { rules(exactRules).associate { it.word to it.category } }
private val brands by lazy { rules(brandRules) }
private val ends by lazy { rules(endRules) }
private val words by lazy { rules(wordRules) }

private val Char.isGap get() = isWhitespace() || this == '·' || this == '_'
private fun squash(name: String) = name.uppercase().filterNot { it.isGap }

private val company = Regex("\\(주\\)|㈜|주식회사|\\(유\\)|유한(?:책임)?회사")
/** "(서초)", " 서초점", "2호점", "본점". 붙여 쓴 "공차전주점"과 "공차강서점"은 주점이나 서점이 아니라 지점이다. */
private val branch = Regex("(?:(?<=[가-힣A-Za-z0-9]{2})(?:남양주|[전청제광파원양여진경상나충영공]주|[강달수]서)점|\\s*[(\\[][^)\\]]{1,20}[)\\]]|\\s+[가-힣A-Za-z0-9]{1,12}점|(?<=[가-힣A-Z])\\s*[0-9]+호점|\\s*(?:본점|직영점))$")

/** 카드 알림의 가맹점명이나 사용자가 적은 정기지출의 이름으로 종류를 고른다. */
fun payeeCategory(name: String): PayeeCategory {
    val full = name.replace(company, " ").trim()
    exact[squash(full)]?.let { return it }
    var stem = full
    do {
        val before = stem
        // "달빛 정육점"의 정육점은 지점 이름이 아니라 업종이다.
        stem = before.replace(branch) { if (isTrade(it.value)) it.value else "" }.trim()
    } while (stem != before)
    val whole = squash(stem)
    exact[whole]?.let { return it }
    val end = endOf(stem)
    val (brand, apart) = brandOf(stem.uppercase())
    return when {
        // 상표에 다른 업종이 붙은 이름은 끝말이 맞다. "현대해상횟집"은 횟집이고 "농협은행"은 은행이다.
        brand != null && (apart || end == null) -> brand
        end != null -> end
        else -> words.firstOrNull { it.word in whole }?.category
            // "넷플릭스 4인 가족"처럼 사용자가 상표 뒤에 덧붙여 적은 이름.
            ?: heads(stem).firstNotNullOfOrNull { exact[it] }
            ?: PayeeCategory.OTHER
    }
}

private fun isTrade(name: String) = squash(name).let { word -> ends.any { it.word == word } }

/** 뒤 낱말부터 하나씩 뗀 이름들. 붙여 쓴다. */
private fun heads(name: String) = name.split(' ').filter { it.isNotEmpty() }.let { parts ->
    (parts.size downTo 1).asSequence().map { squash(parts.take(it).joinToString("")) }
}

/** "웨이브서프샵 양양"처럼 업종 뒤에 지명이 붙으면 뒤 낱말을 떼고 다시 본다. */
private fun endOf(name: String): PayeeCategory? = heads(name).firstNotNullOfOrNull { head ->
    // 한 글자 업종은 "참회"처럼 두 글자 이름에 걸리지 않게 한다.
    if (exact[head] == PayeeCategory.OTHER) PayeeCategory.OTHER else ends.firstOrNull { head.endsWith(it.word) && (it.word.length > 1 || head.length > 2) }?.category
}

private val shortBranch = Regex("[가-힣]{2,5}점")

/** 첫머리의 상표와, 뒤에 적힌 업종보다 상표를 믿어도 되는지. */
private fun brandOf(name: String): Pair<PayeeCategory?, Boolean> {
    for (rule in brands) {
        val rest = name.after(rule.word) ?: continue
        val apart = rest.firstOrNull()?.isLetterOrDigit() != true
        // "CU"가 CURTAIN에, "자라"가 "자라나는"에 걸리지 않게 영문 상표와 두 글자 이하 상표는 뒤가 끊겨야 한다.
        val latin = rule.word.last() in 'A'..'Z'
        val joined = latin && rest.isNotEmpty() && rest[0] < '\u0080' || rule.word.length < 3 && rule.word.last() > '~'
        val trade = endOf(rest)
        // "공차강남점"처럼 지점 이름을 붙여 쓰면 두 글자 상표도 읽는다.
        val branch = shortBranch.matches(rest) && trade == null
        if (!apart && joined && !branch) continue
        val follows = squash(rest) in separateShops || rule.word in everydayBrands && trade != null
        return rule.category to (apart && !follows || rest.endsWith("점") && !isTrade(rest))
    }
    return null to false
}

/** [word]로 시작하면 그 뒤의 글, 아니면 null. 상표 안의 띄어쓰기는 건너뛴다. */
private fun String.after(word: String): String? {
    var at = 0
    for (letter in word) {
        while (at < length && this[at].isGap) at++
        if (at == length || this[at] != letter) return null
        at++
    }
    return substring(at)
}
