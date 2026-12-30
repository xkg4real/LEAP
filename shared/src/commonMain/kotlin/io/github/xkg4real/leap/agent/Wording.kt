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

private val taxes = listOf("세금", "세액공제", "소득공제", "연말정산", "소득세", "종소세", "부가세", "부가가치세", "양도세", "증여세", "상속세", "재산세", "종부세", "공제대상")
/** "월세 공제"처럼 공제와 함께 말하면 세금 이야기인 것. "월급에서 보험료가 공제돼요"는 아니다. */
private val claims = listOf("월세", "의료비", "교육비", "기부금", "신용카드", "체크카드", "현금영수증", "연금저축", "안경")
/** 이 사람이 그렇다고 정하는 끝말. "대상인지 확인하세요"나 "대상은 해마다 달라요"는 아니다. */
private fun target(word: String) = listOf("이에요", "예요", "이세요", "입니다", "이라", "이니", "이고", "이아니", "에들어", "에포함", "이될수있", "이돼", "이됩", "이맞", "인것같", "으로보").map { "${word}대상$it" }
/** 신고해야 한다는 말. 적어 둔 할 일을 읽어 줄 때도 쓴다. */
private val duties = listOf("신고", "신고를", "신고도", "신고는").flatMap { word -> listOf("하세요", "하시면", "하십시오", "해야", "하셔야", "해주", "해보", "하면돼").map { word + it } }
/** 하지 않아도 된다거나 더 내야 한다는 말. */
private val rulings = listOf("신고", "신고를", "신고는").flatMap { word -> listOf("하지않아도", "안해도", "따로안해도", "필요없").map { word + it } } + listOf("신고할필요없", "신고할필요가없", "신고할필요는없",
    "신고의무가", "신고의무는", "더내야", "추가로내야", "세금을안내", "세금은안내", "세금을내지않아도", "세금은내지않아도")
private val deductions = listOf("공제돼", "공제가돼", "공제됩", "공제가능해", "공제가가능해", "공제가능합", "공제신청하세요", "공제를신청하세요", "환급돼", "환급됩", "환급이예상") + target("공제") + target("환급")
private val refundsOfTax = listOf("공제", "공제를", "돌려", "환급", "환급을").flatMap { word ->
    listOf("받을수있어", "받을수있습", "받을수있으", "받을수있고", "받을수있을거", "받을수있을것", "받을수있겠", "받을가능성이", "받으실수있", "받을수없", "받으실수없", "받아요", "받습니다", "받으세요", "받으시면", "받게돼", "받게됩", "받을거예", "받을것", "받아야").map { word + it }
}
/** 금액을 함께 적었을 때만 정해 주는 말이다. */
private val amounts = listOf("환급액은", "환급금은", "환급액이", "환급금이") + listOf("공제", "돌려", "환급").flatMap { listOf("${it}받을금액은", "${it}받을돈은") }
private val savings = listOf("줄일수있", "아낄수있", "절약할수있", "줄어요", "줄어들어요", "줄어들거", "줄어듭")
private val filings = target("신고")
private val decisions = duties + rulings + filings + deductions + refundsOfTax
/** 홈택스를 함께 말해도 그대로 따르게 되는 말. */
private val orders = duties.filterNot { it.endsWith("야") } + rulings + listOf("공제신청하세요", "공제를신청하세요")

/** "받을 수 있는지는 확인하세요"나 "더 내야 할 수 있어요"는 정해 주는 말이 아니다. */
private val doubts = listOf("는지", "은지", "을지", "할지", "될지", "인지", "일지")
/** "공제 대상이라고 말할 수는 없어요". */
private val refusals = listOf("말할수", "말씀드릴수", "단정", "정할수", "장담", "알수없")
private fun String.doubtful() = take(6).let { after -> doubts.any { it in after } } || startsWith("할수") || take(14).let { after -> refusals.any { it in after } }

/** 누구에게나 하는 설명. */
private val generally = listOf("보통", "일반적으로", "대개", "대체로", "원칙적으로", "경우", "따라", "한도 안", "한도까지", "이하", "미만", "초과", "넘는", "넘은", "만큼만", "때만") +
    listOf("사람", "분", "근로자", "직장인", "세대주", "세입자", "무주택자", "프리랜서", "사업자", "가구").flatMap { who -> listOf("은", "는", "이", "가", "도", "만", "들", "에게").map { who + it } } + listOf("누구나", "누구든")
/** 이 사람의 기록이나 사정을 까닭으로 드는 말. 빈칸은 낱말이 나뉘는 자리다. */
private val yours = listOf("정도", "만큼", "소득", "금액", "월급", "연봉", "지출", "비용", "월세", "돈").map { " 이 $it" } +
    listOf(" 이정도", " 그 정도", " 그정도", " 이만큼", " 이대로", " 지금처럼", " 기록대로", " 기록을 보", " 기록으로 보", " 기록상", " 적어 둔", " 적어둔", " 적어 두신", " 적으신", " 내신", " 쓰신", " 내고 계", " 쓰고 계", " 넣고 계", " 살고 계") +
    listOf("으니 ", "시니 ", "니까 ", "므로 ", "라서 ", "고객님", "회원님", "사용자님")
/** 조건 없이 정해 주는 말과 함께 있으면 이 사람의 이야기다. */
private val now = listOf(" 이번", " 올해", " 내년", " 지금", " 현재", " 이미 ", " 이건", " 이것")
private val pointing = setOf("이", "그", "이런", "그런", "지금", "현재", "올해", "이번")
/** 자격을 가정한 말이 아닌 "신고하면", "이 정도면", "정리하면". */
private val steps = listOf("신고", "신청", "제출", "챙기", "올리", "등록하", "입력하", "확인하", "조회하", "정도", "만큼", "대로", "그러면", "이러면", "아니면", "보면", "정리하", "요약하", "계산하", "말하", "더하", "합하", "합치", "따지", "반면", "어쩌면", "화면")
private val times = setOf("이번에는", "올해는", "지금은", "이제는", "그래도", "적어도", "아마도", "또는", "혹은", "오늘은", "그건", "이건")
private val offices = listOf("홈택스", "세무사", "세무서", "국세청")
private val asks = listOf("확인", "물어", "문의", "상담", "알아보")
/** 세금 다음에 나와도 세금 이야기가 아닌 것. "카드사에 신고하세요"와 "보증금은 돌려받을 수 있어요". */
private val elsewhere = listOf("카드사", "구독", "보험사", "보험금", "보험을", "보험은", "보증금", "전세금", "해지", "환불", "결제", "취소", "가맹점", "고객센터", "캐시백", "포인트", "적금", "예금", "대출", "요금", "분실", "도용", "경찰", "금융감독")

internal fun String.aboutTax() = compact().let { said -> taxes.any { it in said } || "공제" in said && claims.any { it in said } }
/** 세금 이야기에 이어 "그럼 얼마 돌려받아?"라고 묻는 말인지. */
internal fun String.asksBack() = compact().let { said -> listOf("공제", "환급", "돌려", "신고").any { it in said } }

/** 금액과 띄어쓰기를 뺀 문장과, 그 안에서 낱말과 절이 나뉘는 자리. "공제를 약 30만 원 받아요"를 "공제를 받아요"로 읽는다. */
private class Clauses(sentence: String, today: LocalDate) {
    val said: String
    val words: List<Pair<String, IntRange>>
    /** 문장부호를 빼고 앞뒤에도 빈칸을 둔 문장. */
    val spaced get() = spaced(0 until said.length)
    private val breaks: List<Int>
    private val money: List<Int>

    init {
        val figures = figures(sentence, today).filter { it is Figure.Money && it.currency != null }.map { it.at }
        val text = sentence.toCharArray()
        for (figure in figures) {
            val rest = sentence.drop(figure.last + 1)
            val tail = listOf("정도", "가량", "쯤", "씩").firstOrNull { rest.trimStart().startsWith(it) }?.let { rest.indexOf(it) + it.length } ?: 0
            for (index in figure.first..figure.last + tail + if (rest.startsWith("을", tail) || rest.startsWith("를", tail)) 1 else 0) text[index] = ' '
            if (sentence.take(figure.first).trimEnd().let { it == "약" || it.endsWith(" 약") }) text[sentence.lastIndexOf('약', figure.first)] = ' '
        }
        val plain = text.concatToString()
        said = plain.compact()
        var at = 0
        val parts = plain.split(' ', '\n').map { it.compact() }.filter { it.isNotEmpty() }.map { word -> word to (at until at + word.length).also { at += word.length } }
        words = parts.map { (word, range) -> word.trim { !it.isLetterOrDigit() } to range }
        // "모두 더하면 8,400,000원이고 조건이 맞으면 받을 수 있어요"의 금액은 뒷말의 것이 아니다.
        breaks = listOf(0) + parts.filterIndexed { index, (word, _) ->
            val end = words[index].first
            listOf("고", "며", "지만", "는데", "은데", "인데").any(end::endsWith) && !end.endsWith("신고") || word.endsWith(',') && (end.isEmpty() || end.endsWith("요") || end.endsWith("다"))
        }.map { it.second.last + 1 }
        money = figures.map { minOf(plain.take(it.first).compact().length, said.length - 1) }
    }

    private fun around(at: Int) = breaks.last { it <= at } until (breaks.firstOrNull { it > at } ?: said.length)
    private fun spaced(range: IntRange) = words.filter { it.second.first in range }.joinToString(" ", " ", " ") { it.first }
    fun clause(at: Int) = spaced(around(at)).replace("따라서", "")
    fun priced(at: Int) = around(at).let { range -> money.any { it in range } }

    /** 자격이나 사정을 가정한 말이 있는지. "이 정도면"과 "신고하면"은 아니다. */
    fun conditional(until: Int): Boolean = words.withIndex().any { (index, part) ->
        val (word, range) = part
        range.last < until && (word.endsWith("면") || word.endsWith("야")) && word != "하면" && steps.none { it in word } && words.getOrNull(index - 1)?.first !in pointing
    }
    /** "안경값도 공제돼요"처럼 이 사람이 아니라 물건을 두고 하는 말인지. */
    fun ofThing(at: Int): Boolean = around(at).let { range -> words.any { (word, place) ->
        place.first >= range.first && place.last < at && word.length > 1 && word.last() in "는은도만" && word !in times && taxes.none { it in word }
    } }
}

/**
 * 무엇을 신고하고 공제받고 돌려받는지 정해 주는 말이 있는지. 이 사람에 대한 결론이면 참, 누구 이야기인지 흐리면 거짓이고 없으면 null이다.
 * 일반 조건과, 고지서나 적어 둔 할 일을 읽어 주는 말은 없는 것으로 본다. [names]에 든 말은 비서의 말이 아니다. [asked]면 세금을 물은 말의 답이다.
 */
internal fun rulesOnTax(text: String, names: Collection<String>, today: LocalDate, asked: Boolean = false): Boolean? {
    var plain = text
    for (name in names) if (name.aboutTax() && name.compact().let { said -> decisions.any { it in said } }) plain = plain.replace(name, "$HOLE")
    val planned = names.filter { "신고" in it }.flatMapTo(mutableSetOf()) { it.taxNames() }
    val sentences = plain.sentences()
    val checked = sentences.any { sentence -> sentence.compact().let { said -> offices.any { it in said } && asks.any { it in said } } }
    var before = false
    var explained = false
    var last = emptyList<String>()
    var found: Boolean? = null
    for (sentence in sentences) {
        val parts = Clauses(sentence, today)
        val said = parts.said
        val about = said.aboutTax()
        // "그러면 공제받을 수 있어요"는 앞에서 설명한 조건을 잇는 말이다.
        val general = generally.any { it in parts.spaced.withoutPointing() } || explained && follows.any(said::startsWith)
        val away = !about && (elsewhere.any { it in said } || knownNames.any { it in said })
        fun judge(stem: String, records: List<String>, always: Boolean = true) {
            if (!about && !before && !asked || away && !stem.startsWith("공제")) return
            for (at in said.occurrences(stem)) {
                val after = said.substring(at + stem.length)
                val priced = parts.priced(at)
                if (after.doubtful() || records.any { it in after } || !always && !priced) continue
                val unclear = checked && stem !in orders || stem in duties && offices.any { it in said } || (stem in deductions || stem in refundsOfTax) && parts.ofThing(at)
                if (priced || yours.any { it in parts.clause(at) }) found = true
                else if (!general && !parts.conditional(at)) found = found == true || !unclear || now.any { it in parts.spaced }
            }
        }
        last = sentence.taxNames().ifEmpty { last }
        if (planned.isEmpty() || !last.all { it == "세금" || it in planned }) duties.forEach { judge(it, scheduled) }
        (rulings + filings + deductions).forEach { judge(it, scheduled) }
        refundsOfTax.forEach { judge(it, recorded) }
        // 들어올 환급금을 일정에 적어 두었으면 그 금액을 읽어 주는 말이다.
        if (names.none { "환급" in it }) amounts.forEach { judge(it, scheduled, always = false) }
        if (savings.any { word -> said.occurrences(word).any { at -> parts.priced(at) && said.take(at).ofTax() } }) found = true
        before = about
        explained = about && (general || parts.conditional(said.length))
    }
    return found
}

private val recorded = listOf("적혀", "등록")
private val scheduled = recorded + listOf("들어올", "들어와", "들어왔", "예정", "일정")

/** 같은 세금은 한 이름으로 부른다. */
private fun String.taxNames() = compact().let { said -> taxes.filter { it in said } }.map { when (it) { "종소세" -> "소득세"; "부가가치세" -> "부가세"; else -> it } }
private val follows = listOf("그러면", "그럼", "그래야", "이때", "이경우", "이런경우", "그경우", "그런경우")
/** "이런 경우"의 경우, "부분은"의 분, "따라서"의 따라는 누구에게나 하는 말이 아니다. */
private fun String.withoutPointing() = listOf("이 경우", "이런 경우", "그 경우", "그런 경우", "부분", " 따라서").fold(this) { said, word -> said.replace(word, "") }
/** 줄어드는 것이 세금인지. "세금을 내려면 배달비를 50,000원 줄일 수 있어요"는 아니다. */
private fun String.ofTax(): Boolean {
    val at = listOf("세금을", "세금이", "세금은", "세금도", "세액을", "세액이").maxOf { word -> lastIndexOf(word).let { if (it < 0) it else it + word.length } }
    return at >= 0 && "이자" !in this && drop(at).none { it == '을' || it == '를' }
}

private fun String.occurrences(word: String): List<Int> = indices.filter { startsWith(word, it) }
