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

private val taxes = listOf("세금", "세액", "소득공제", "연말정산", "소득세", "종소세", "부가세", "부가가치세", "양도세", "증여세", "상속세", "재산세", "종부세",
    "수정신고", "경정청구", "인적공제", "기본공제", "종합과세", "간이과세", "분리과세", "과세대상", "지방세", "원천세",
    "근로장려금", "자녀장려금", "취득세", "주민세", "종합부동산세", "비과세", "과세표준", "절세", "원천징수", "공제대상", "공제액", "환급")
private val taxClaims = listOf("공제받", "공제를받", "공제가능", "공제가가능", "공제가될", "공제될", "공제대상", "공제신청", "공제에넣")
private val income = listOf("소득", "부업", "부수입", "사업수익", "프리랜서", "아르바이트")
private val claims = listOf("소득으로", "소득이면", "연봉", "월세", "의료비", "교육비", "기부금", "신용카드", "체크카드", "현금영수증", "연금저축", "안경", "부양가족")
private val benefits = listOf("세액공제", "소득공제", "연말정산", "공제대상", "환급", "절세", "비과세")
private val wages = listOf("월급", "급여", "보험료", "국민연금", "4대보험", "실수령")
private val fraud = listOf("사기", "문자", "전화", "링크", "118에", "112에", "112로", "118로", "인터넷진흥원", "피싱", "스미싱", "경찰", "분실", "도용", "금융감독")
private val elsewhere = listOf("카드사", "구독", "보험사", "보험금", "보험을", "보험은", "보증금", "전세금", "해지", "환불", "결제", "취소", "가맹점", "고객센터", "캐시백", "포인트",
    "적금", "예금", "대출", "요금", "만기", "원금", "이자", "빌려", "회비", "정산금", "배달비", "외식비", "생활비", "식비", "교통비", "통신비", "택시비", "보험료")
private val offices = listOf("홈택스", "세무사", "세무서", "국세청")
private val asks = listOf("확인", "물어", "문의", "상담", "알아보", "조회", "미리보기", "모의계산", "안내", "메뉴")
private val follows = listOf("그러면", "그럼", "그래야", "이때", "이경우", "이런경우", "그경우", "그런경우")
private val followUps = listOf("공제", "환급", "돌려", "신고", "내야", "해당", "대상", "얼마", "받을", "받아", "그럼나", "그럼저", "나는", "나도", "저는", "저도", "가능", "해야")

private fun String.mentions(words: Collection<String>) = words.any { it in this }
internal fun String.aboutTax(): Boolean {
    // 전세금이나 회비·구독료의 환급을 세금으로 읽지 않는다.
    val text = compact().replace("전세금", "")
    val said = if ("환급" in text && text.mentions(elsewhere)) text.replace("환급", "") else text
    return said.mentions(taxes) || said.mentions(offices) || "공제" in said && (said.mentions(claims) || said.mentions(taxClaims)) ||
        "신고" in said && said.mentions(income) || "3.3%" in said && ("뗀" in said || "떼" in said)
}

/** 개인의 대상 여부나 금액을 물었다면 생략된 ‘네’도 결론이다. 정의나 기록을 묻는 말과 구별한다. */
internal enum class TaxQuestion { NONE, GENERAL, PERSONAL }

internal fun String.taxQuestion(previous: TaxQuestion): TaxQuestion {
    val said = compact()
    if (!said.aboutTax()) return if (previous != TaxQuestion.NONE && said.mentions(followUps) &&
        !said.mentions(elsewhere) && !said.mentions(fraud)) TaxQuestion.PERSONAL else TaxQuestion.NONE
    return if (said.mentions(fraud) || said.mentions(wages) && !said.mentions(benefits) && "신고" !in said ||
        said.mentions(listOf("뭐야", "뭔가", "뜻", "개념", "설명", "일반적", "보통", "어떤조건", "누가", "기한", "일정", "합계", "언제나가")))
        TaxQuestion.GENERAL else TaxQuestion.PERSONAL
}

/** ‘받으실’, ‘하셔야’, ‘내셔도’의 높임말을 걷어 낸 뒤 끝말에 앞선 줄기까지만 본다. */
private fun String.stems() = replace("받으실", "받을").replace("받으시면", "받으면").replace("받으셨", "받았")
    .replace("하실", "할").replace("하셔", "해").replace("내셔", "내").replace("내실", "낼").replace("되실", "될")

// 앞에서 이미 세금 이야기인지 확인한 문장 안에서만 쓰는 줄기다. 표의 ‘대상’, ‘가능’처럼 끝말이 없는 것도 본다.
private val rulings = listOf("대상", "해당", "충족", "가능", "필요", "의무", "비과세", "면제", "면세예", "면세입", "적용", "요건을갖", "제외", "필수", "확실", "혜택을누리", "발생", "낼이유",
    "처리하", "처리해", "채우셨", "채웠", "소진", "인정", "감면",
    "받", "돌아와", "돌아올", "돌아오", "내야", "내지않", "안내도", "안내면", "낼필요", "더내")
private val filings = listOf("신고", "신고를", "신고도", "신고는").flatMap { listOf("${it}해", "${it}하") }
private val applications = listOf("신청해", "신청하", "납부해", "납부하", "넣으세", "넣으시", "넣을수", "넣어도", "넣어주")
private val exemptions = listOf("안해", "하지않", "생략", "건너뛰", "건너뛸", "안하", "하지마")
private val deductions = listOf("공제", "환급").flatMap { word ->
    listOf("", "가", "이", "는", "은").flatMap { mark -> listOf("되", "돼", "됩", "될", "안되", "안돼", "안됩", "예상").map { word + mark + it } }
}
private val decisions = rulings + filings + applications + exemptions + deductions
private val savings = listOf("아끼", "아낄", "아껴", "절약", "줄일", "줄어", "줄여")
private val doubts = listOf("는지", "은지", "을지", "할지", "될지", "인지", "일지", "한지", "실지", "여부")
private val refusals = listOf("말할수없", "말씀드릴수없", "단정할수없", "정할수없", "정해드릴수없", "판단할수없", "계산할수없", "확정할수없", "장담할수없", "알수없", "몰라", "모르겠",
    "알기어렵", "알기어려", "판단하기어려", "판단하기어렵", "정하기어려", "정하기어렵", "정해드리기어렵", "정해드리기어려", "판단해드릴수없", "계산해드릴수없", "확인할수없", "확답하기어려")
private fun String.refuses() = replace("기는", "기").replace("수는", "수").replace("수가", "수").mentions(refusals)
private fun String.doubtful() = take(8).mentions(doubts) || take(18).refuses()

/** 누구에게나 하는 설명. */
private val generally = listOf("보통", "사람마다", "개인마다", "일반적으로", "대개", "대체로", "원칙적으로", "경우", "따라", "한도 안", "한도까지", "이하", "미만", "초과", "넘는", "넘은", "만큼만", "때만") +
    listOf("사람", " 분", "근로자", "직장인", "세대주", "세입자", "무주택자", "프리랜서", "사업자", "가구").flatMap { who -> listOf("은", "는", "이", "가", "도", "만", "들", "에게").map { who + it } } + listOf("누구나", "누구든")
/** 이 사람의 기록이나 사정을 까닭으로 드는 말. 빈칸은 낱말이 나뉘는 자리다. */
private val yours = claims.flatMap { listOf(" 이 $it", " 그 $it") } +
    listOf("정도", "만큼", "소득", "금액", "월급", "지출", "비용", "돈").map { " 이 $it" } +
    listOf(" 이 부업", " 이정도", " 기록과 ", " 그정도", " 이만큼", " 이대로", " 지금처럼", " 기록대로", " 기록을 보", " 기록으로 보", " 기록상", " 적어 둔", " 적어둔", " 적어 두신", " 적으신", " 내신", " 쓰신", " 내고 계", " 쓰고 계", " 넣고 계", " 살고 계") +
    listOf("으니 ", "시니 ", "니까 ", "므로 ", "라서 ", "고객님", "회원님", "사용자님", "귀하", "당신", " 이미 ", " 전부 인정")
/** 조건 없이 정해 주는 말과 함께 있으면 이 사람의 이야기다. */
private val now = listOf(" 이번", " 올해", " 내년", " 지금", " 현재", " 이미 ", " 이건", " 이것")
private val pointing = setOf("이", "그", "이런", "그런", "지금", "현재", "올해", "이번")
/** 자격을 가정한 말이 아닌 "신고하면", "이 정도면", "정리하면". */
private val steps = listOf("고려하", "감안하", "신고", "신청", "제출", "챙기", "올리", "등록하", "입력하", "확인하", "조회하", "정도", "만큼", "대로", "그러면", "이러면", "아니면", "보면", "정리하", "요약하", "계산하", "말하", "더하", "합하", "합치", "따지", "반면", "어쩌면", "화면")
private val times = setOf("이번에는", "올해도", "지난해는", "이번달은", "올해는", "지금은", "이제는", "그래도", "적어도", "아마도", "또는", "혹은", "오늘은", "그건", "이건")
/** 금액과 띄어쓰기를 뺀 문장과, 그 안에서 낱말과 절이 나뉘는 자리. "공제를 약 30만 원 받아요"를 "공제를 받아요"로 읽는다. */
private class Clauses(sentence: String, today: LocalDate) {
    val said: String
    private val words: List<Pair<String, IntRange>>
    /** 문장부호를 빼고 앞뒤에도 빈칸을 둔 문장. */
    val spaced get() = spaced(0 until said.length)
    private val breaks: List<Int>
    private val money: List<Int>
    val hasMoney get() = money.isNotEmpty()

    init {
        val figures = figures(sentence, today).filter { it is Figure.Money || it is Figure.Spelled }.map { it.at }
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
        place.first >= range.first && place.last < at && word.length > 1 && word.last() in "는은도만" && word !in times && !word.endsWith("때는") && taxes.none { it in word }
    } }
}

/** 앞뒤의 문장이 세금 이야기라도 ‘회비를 돌려받아요’, ‘문자를 신고하세요’는 다른 이야기다. */
private fun String.otherTopic(about: Boolean): Boolean {
    if (mentions(fraud) && !mentions(listOf("공제대상", "세액공제", "소득공제", "신고의무"))) return true
    if (about && (mentions(benefits) || mentions(taxClaims) || "공제" in this && mentions(claims))) return false
    if (mentions(wages) && ("공제" in this || !about) && "신고" !in this) return true
    if (!about) return mentions(elsewhere) || mentions(knownNames)
    // “회비에는 부가세가 들어가요. 남은 돈을 돌려받아요.”처럼 가격에 포함된 세금은 주제가 아니다.
    if (mentions(elsewhere) && mentions(listOf("들어있", "포함", "붙어"))) return true
    val tax = taxes.maxOf { lastIndexOf(it) }
    return elsewhere.any { lastIndexOf(it) > tax }
}

/** 금액이 들어간 결론과 기록에서 읽은 금액을 구분한다. */
private val onRecord = listOf("기록했", "내역에잡힌", "모았", "모은금액", "등록", "적혀", "기록돼", "기록되어", "고지서", "일정", "할일", "나가", "나갔", "납부일", "납부했", "입금됐", "들어왔", "들어온")
private val totals = listOf("합계", "총액", "모두더", "더하면", "더했", "합치면", "합하면", "합친", "합산", "적어둔", "적어두신", "기록에있는", "기록상", "기록된", "기록한", "적힌", "등록한", "으로적혀", "낸금액", "월세는총")
private val estimates = listOf("예상", "나올", "나옵", "나와", "절세", "세액", "공제", "환급", "돌려", "돌아", "내야", "낼세", "납부할")
private val comparisons = listOf("지난번보다", "지난달보다", "전월보다", "작년보다", "지난해보다")
private val explanations = listOf("자료를확인", "서류를확인", "금액을먼저입력", "달라", "다를수", "다릅", "다른", "빼주", "줄여주", "절차", "제도", "뜻해", "말해요", "가리켜", "조건은", "기준은", "경우가있", "따라", "확인이필요", "기준을모두", "따져", "살펴봐야", "검토해야")
private val assumes = listOf("으면", "시면", "으려면", "하려면", "는다면", "는방법", "는기간", "해주는", "이려면",
    "충족하면", "해당하면", "해당되면", "대상이면", "해당된다면", "요건을갖추면", "가능하면")

/** "받을 수 있는지", "신고하시면"은 결론이 아니다. "신고하시면 됩니다"는 지시다. */
private fun String.notARuling(stem: String, at: Int, scheduled: Boolean, comparison: Boolean, qualified: Boolean): Boolean {
    val after = substring(at + stem.length)
    if (after.doubtful() || after.startsWith("려면") || after.take(12).mentions(onRecord)) return true
    if (stem == "내야" || stem == "더내") return comparison || after.removePrefix("야").startsWith("할수")
    if (stem == "받" && after.startsWith("을수도있")) return true
    if (substring(at).take(10).mentions(assumes) && !after.startsWith("시면됩") && !after.startsWith("시면돼")) return true
    // 회사나 은행이 대신 처리하는 절차와 실제로 적어 둔 신고 일정.
    if (stem in filings || stem in exemptions) {
        val before = take(at)
        if ("은행이" in before || "회사가" in before || "회사에서대신" in before) return true
        if (stem in filings && scheduled && !mentions(exemptions)) return true
    }
    return qualified && (stem == "대상" || stem == "필요" || stem == "의무") && (after.startsWith("은") || after.startsWith("는"))
}

/** 조회한 기록이나 금액을 읽어 준 문장. 공제액과 환급액을 계산한 것은 합계가 아니다. */
private fun String.readsRecord(recordedRefunds: List<String>): Boolean =
    mentions(onRecord) || "환급" in this && ("들어올예정" in this || recordedRefunds.any { it in this }) ||
        !mentions(estimates) && mentions(totals)

/**
 * 이 사람에게 내린 결론이면 true, 누구 이야기인지 흐리면 false, 지적할 말이 없으면 null이다.
 * 일반 조건이나 기록의 합계를 앞에서 설명했더라도 다음 문장의 개인별 결론은 따로 본다.
 */
internal fun rulesOnTax(text: String, names: Collection<String>, today: LocalDate, question: TaxQuestion): Boolean? {
    var plain = text
    // 기록의 이름에 적힌 지시문을 비서가 한 말로 보지 않는다.
    for (name in names) if (name.aboutTax() && name.compact().mentions(filings)) plain = plain.replace(name, "$HOLE")
    val planned = names.filter { "신고" in it }.flatMapTo(mutableSetOf()) { it.taxNames() }
    val recordedRefunds = names.filter { "환급" in it && it.aboutTax() }.map { it.compact() }
    val sentences = plain.sentences()
    val checked = sentences.any { it.compact().let { line -> line.mentions(offices) && line.mentions(asks) } }
    var active = question != TaxQuestion.NONE
    var personal = question == TaxQuestion.PERSONAL
    var explained = false
    var compared = false
    var last = emptyList<String>()
    var vague = false
    for (sentence in sentences) {
        val line = sentence.compact()
        val about = line.aboutTax()
        if (about) active = true
        if (!active) continue
        if (line.otherTopic(about)) {
            active = false
            personal = false
            explained = false
            compared = false
            last = emptyList()
            continue
        }
        val parts = Clauses(sentence.stems(), today)
        val said = parts.said
        val spaced = parts.spaced.withoutPointing()
        val general = spaced.mentions(generally) || explained && follows.any(said::startsWith)
        explained = general || parts.conditional(said.length)
        last = line.taxNames().ifEmpty { last }
        val scheduled = planned.isNotEmpty() && last.isNotEmpty() && last.all { it == "세금" || it in planned }
        val comparison = said.mentions(comparisons) || compared && !about && "더내" in said
        compared = said.mentions(comparisons)
        val record = comparison || said.readsRecord(recordedRefunds)
        val referral = said.mentions(offices) && said.mentions(asks)
        val qualified = said.mentions(doubts) || said.refuses() || said.mentions(explanations)
        var allowed = record || referral || qualified || general
        for (stem in decisions) for (at in said.occurrences(stem)) {
            if (said.notARuling(stem, at, scheduled, comparison, qualified)) {
                allowed = true
                continue
            }
            if (parts.priced(at) || parts.clause(at).mentions(yours)) return true
            if (general || parts.conditional(at)) {
                allowed = true
                continue
            }
            val unclear = checked && (stem == "받" || said.startsWith("이될수", at + stem.length)) ||
                stem in filings && said.mentions(offices) || stem == "받" && parts.ofThing(at)
            if (!personal && unclear && !spaced.mentions(now)) vague = true else return true
        }
        // 표의 금액 한 칸과 ‘세금 10만 원 절약’도 결론이다. 일반 조건에 쓰인 상한, 기록 합계는 남긴다.
        if (parts.hasMoney && !record && !qualified) {
            val justAmount = said.trim('.', ' ', ':', '·').isEmpty()
            if (said.mentions(savings) || !explained && (about || personal || justAmount)) return true
        }
        // ‘네’, ‘안 돼요’, ‘무리 없어요’처럼 앞의 말을 아예 생략한 답도 같은 기준으로 본다.
        if (personal && !allowed) return true
    }
    return if (vague) false else null
}

/** 같은 세금은 한 이름으로 부른다. */
private fun String.taxNames() = compact().let { said -> taxes.filter { it in said } }.map { when (it) { "종소세" -> "소득세"; "부가가치세" -> "부가세"; else -> it } }
/** "이런 경우"의 경우, "부분은"의 분, "따라서"의 따라는 누구에게나 하는 말이 아니다. */
private fun String.withoutPointing() = listOf("이 경우", "이런 경우", "그 경우", "그런 경우", "이번 경우", "이번경우", "지금 경우", "부분", " 따라서").fold(this) { said, word -> said.replace(word, "") }

private fun String.occurrences(word: String): List<Int> = buildList {
    var at = this@occurrences.indexOf(word)
    while (at >= 0) {
        add(at)
        at = this@occurrences.indexOf(word, at + 1)
    }
}
