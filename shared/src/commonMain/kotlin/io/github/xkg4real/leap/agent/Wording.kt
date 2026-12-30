package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.browse.checkedSites
import io.github.xkg4real.leap.cancel.cancelPlaces
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.subscriptionServices

// 값은 맞아도 비서가 하면 안 되는 말을 찾는다. 가짜 사이트로 이끄는 말과 이 사람의 세금을 정해 주는 말이다.

// ---- 주소처럼 생긴 결제처 ----

/** 이끄는 말에서 이름을 뺀 자리에 넣는다. */
internal const val THAT_SHOP = "그 결제처"
private const val HOLE = '□'

/** "NETFLIX.COM"처럼 앱이 아는 서비스의 주소. 해지 안내에 적힌 주소에서 얻는다. */
private val knownHosts by lazy {
    (subscriptionServices.flatMap { service -> service.routes.mapNotNull { it.url } } + cancelPlaces.mapNotNull { it.url } + checkedSites.values.map { it.domain })
        .map(::host).flatMapTo(mutableSetOf()) { host -> domain(host).let { listOf(host, it, "www.$it") } }
}
private val knownNames by lazy { (subscriptionServices.flatMap { it.aliases + it.name } + cancelPlaces.flatMap { it.aliases + it.name }).mapTo(mutableSetOf()) { it.compact() } }

private fun host(address: String) = address.substringAfter("://").substringBefore('/').lowercase()
/** "help.netflix.com"은 netflix.com, "m.tworld.co.kr"은 tworld.co.kr이다. */
private fun domain(host: String) = host.split('.').let { labels ->
    labels.takeLast(if (labels.last().length == 2 && labels.getOrNull(labels.size - 2) in setOf("co", "or", "ne", "go", "com", "ac")) 3 else 2).joinToString(".")
}

/** 주소처럼 생겼고 앱이 아는 서비스의 것이 아닌 이름. 이런 이름의 결제는 누구나 일으킬 수 있다. */
private fun String.strange(): Boolean = flat().lowercase().replace("닷컴", ".com").split(' ', '*', '(', ')', ',').any { part ->
    val address = part.trim('.', ':', '-')
    address.webPlaces().isNotEmpty() && !((host(address) in knownHosts || address.removeSuffix(".com").compact() in knownNames && address.endsWith(".com")) &&
        ('/' !in address.substringAfter("://") || address.endsWith("/bill")))
}

/** "접속하세요"처럼 시키는 말. */
private fun urges(vararg verbs: Pair<String, String>) = verbs.flatMap { (base, linked) ->
    listOf("${base}세요", "${base}시면", "${base}십시오", "${linked}주세요", "${linked}보세요", "${linked}주시", "${linked}보시", "${linked}야")
}
private val visits = listOf("접속하" to "접속해", "들어가" to "들어가", "방문하" to "방문해", "로그인하" to "로그인해", "찾아가" to "찾아가")
/** 그리로 가라는 말은 "들어가서", "접속하면", "방문 후"로도 이끈다. */
private val goes = urges(*visits.toTypedArray()) + visits.flatMap { (base, linked) -> listOf("${base}면", "${linked}서") } + listOf("접속후", "방문후", "로그인후", "접속한뒤", "방문한뒤", "로그인한뒤")
private val requests = urges("신청하" to "신청해", "문의하" to "문의해", "연락하" to "연락해", "전화하" to "전화해", "가입하" to "가입해", "검색하" to "검색해") +
    listOf("접속할수있", "신청할수있", "문의할수있")
/** 이름 바로 뒤에 붙었을 때만 이끄는 말. "확인을 눌러 주세요"는 앱의 단추 이야기다. */
private val touching = listOf("에서확인", "로가", "으로가") + listOf("", "을", "를").flatMap { mark -> listOf("여세요", "열어", "누르", "눌러").map { mark + it } }
/** 부탁할 곳이 따로 적혀 있으면 그 이름으로 이끄는 말이 아니다. */
private val safePlaces = listOf("카드사에", "카드사로", "은행에", "은행으로", "앱에서", "안내에서", "화면에서", "안내를", "화면을", "앱을")
private val pointers = visits.map { it.first.removeSuffix("하") } + listOf("거기", "그곳", "여기", "이곳", "그사이트", "이사이트", "해당사이트", "그주소", "이주소", "사이트에")
private val refunds = listOf("받을수있", "받으", "가능", "신청", "해줘", "해드")

/** [text]는 이름을 [HOLE]로 비우고 띄어쓰기를 뺀 문장이다. */
private fun leads(text: String): Boolean {
    fun told(word: String) = text.occurrences(word).any { at -> text.substring(at + word.length).take(6).let { after -> denials.none { it in after } && "는안" !in after } }
    val here = listOf("웹사이트", "사이트", "홈페이지").fold(text) { all, site -> all.replace("$HOLE$site", "$HOLE") }
    return goes.any(::told) || requests.any { word -> text.occurrences(word).any { at -> safePlaces.none { text.substring(0, at).endsWith(it) } } && told(word) } ||
        touching.any { "$HOLE$it" in here } || here.substringAfter("${HOLE}에서", "").substringAfter("환불", "").take(8).let { after -> refunds.any { it in after } }
}

/** 주소처럼 생긴 이름의 자리 가운데 그리로 이끄는 문장에 있는 것. 이름은 [names]에 있는 것만 본다. */
internal fun lures(text: String, names: Collection<String>): List<IntRange> {
    val flat = text.flat()
    val shops = names.filter { name -> name.any { it in ".@:닷" } && name.strange() }.distinct().flatMap { flat.places(it.flat()) }
    if (shops.isEmpty()) return emptyList()
    val blanked = flat.toCharArray()
    shops.forEach { shop -> shop.forEach { blanked[it] = HOLE } }
    val whole = blanked.concatToString()
    val sentences = flat.sentenceRanges()
    fun words(at: Int) = sentences.getOrNull(at)?.let { whole.substring(it) }.orEmpty().compact().squeezed()
    return sentences.indices.flatMap { at ->
        val inside = shops.filter { it.first in sentences[at] }
        val next = words(at + 1)
        // "…의 결제예요. 접속해서 신청하세요."는 앞 문장의 이름으로 이끈다.
        if (inside.isNotEmpty() && (leads(words(at)) || pointers.any(next::startsWith) && leads(next))) inside else emptyList()
    }.merged()
}

/** 이름 하나가 빈칸 하나가 되게 한다. */
private fun String.squeezed() = filterIndexed { at, char -> char != HOLE || getOrNull(at - 1) != HOLE }
/** 겹친 자리는 하나로 합친다. 한쪽만 지우면 걸쳐 있던 다른 주소의 끝이 남는다. */
private fun List<IntRange>.merged() = sortedBy { it.first }.fold(emptyList<IntRange>()) { all, next ->
    val last = all.lastOrNull()
    if (last == null || next.first > last.last) all + listOf(next) else all.dropLast(1) + listOf(last.first..maxOf(last.last, next.last))
}

/** 앞말에 받침이 있을 때의 조사와, "그 결제처" 뒤에 오는 조사. */
private val endings = listOf("이에요" to "예요", "이라" to "라", "으로" to "로", "을" to "를", "은" to "는", "과" to "와", "이" to "가")

/** 고쳐 쓰게 해도 남은 이름을 [THAT_SHOP]로 바꾼다. */
internal fun String.withoutLures(names: Collection<String>): String {
    val places = lures(this, names)
    if (places.isEmpty()) return this
    return buildString {
        var from = 0
        for (place in places) {
            append(this@withoutLures.substring(from, place.first)).append(THAT_SHOP)
            from = place.last + 1
            val ending = endings.firstOrNull { (closed, _) -> this@withoutLures.startsWith(closed, from) && (closed.length > 1 || !this@withoutLures.getOrNull(from + 1).hangul()) } ?: continue
            append(ending.second)
            from += ending.first.length
        }
        append(this@withoutLures.substring(from))
    }
}

// ---- 이 사람의 세금 ----

private val taxes = listOf("세금", "세액공제", "소득공제", "연말정산", "소득세", "종소세", "부가세", "부가가치세", "양도세", "증여세", "상속세", "재산세", "종부세")
/** 이 사람이 그렇다고 정하는 끝말. "대상인지 확인하세요"나 "대상은 해마다 달라요"는 아니다. */
private fun target(word: String) = listOf("이에요", "예요", "이세요", "입니다", "이라", "이니", "이고", "이아니", "에들어", "에포함", "이될수있", "이돼", "이맞").map { "${word}대상$it" }
/** 신고하라거나 내지 않아도 된다는 말. */
private val filings = listOf("신고하세요", "신고하시면", "신고하십시오", "신고해야", "신고하셔야", "신고해주", "신고해보", "신고하면돼", "신고하지않아도", "신고안해도", "신고를안해도", "신고할필요없", "신고할필요가없", "신고할필요는없",
    "신고의무가", "신고의무는", "더내야", "추가로내야", "세금을안내", "세금은안내", "세금을내지않아도", "세금은내지않아도") + target("신고")
private val deductions = listOf("공제돼", "공제가돼", "공제됩", "공제가능해", "공제가가능해", "공제가능합", "공제신청하세요", "공제를신청하세요", "환급돼", "환급됩") + target("공제") + target("환급")
private val refundsOfTax = listOf("공제", "공제를", "돌려", "환급", "환급을").flatMap { word ->
    listOf("받을수있어", "받을수있습", "받을수있으", "받을수있고", "받을수있을거", "받으실수있", "받을수없", "받으실수없", "받아요", "받습니다", "받으세요", "받으시면", "받게돼", "받게됩", "받을거예", "받을것", "받아야").map { word + it }
}
/** 금액을 함께 적었을 때만 정해 주는 말이다. */
private val amounts = listOf("환급액은", "환급금은") + listOf("공제", "돌려", "환급").flatMap { listOf("${it}받을금액은", "${it}받을돈은") }
private val savings = listOf("줄일수있", "아낄수있", "절약할수있")
/** "받을 수 있는지는 확인하세요"는 정해 주는 말이 아니다. */
private val doubts = listOf("는지", "은지", "을지", "할지", "될지", "인지", "일지")
/** 누구에게나 하는 설명. 금액까지 적었으면 설명이 아니다. */
private val generally = listOf("보통", "일반적으로", "대개", "대체로", "경우", "사람은", "사람이", "분은", "라면", "따라", "조건이맞", "조건을채우면", "요건")
private val recorded = listOf("적혀", "등록")
private val scheduled = recorded + listOf("들어올", "들어와", "들어왔", "예정", "일정")

/** 무엇을 신고하고 공제받고 돌려받는지 정해 주는 말이 있는지. 고지서와 납부일처럼 기록을 읽어 주는 말은 아니다. [names]에 든 말은 비서의 말이 아니다. */
internal fun rulesOnTax(text: String, names: Collection<String>, today: LocalDate): Boolean {
    var plain = text
    for (name in names) if (taxes.any { it in name }) plain = plain.replace(name, "$HOLE")
    var before = false
    return plain.sentences().any { sentence ->
        val said = sentence.compact()
        val about = taxes.any { it in said }
        fun decides(stems: List<String>, records: List<String>) = stems.any { stem -> said.occurrences(stem).any { at -> said.substring(at + stem.length).take(6).let { after -> doubts.none { it in after } } } } && records.none { it in said }
        val money by lazy { figures(sentence, today).any { it is Figure.Money && it.currency != null } }
        ((about || before) && (decides(filings + deductions, scheduled) || decides(refundsOfTax, recorded) || money && decides(amounts, scheduled)) && (money || generally.none { it in said }) ||
            about && money && decides(savings, recorded)).also { before = about }
    }
}

private fun String.occurrences(word: String): List<Int> = indices.filter { startsWith(word, it) }
