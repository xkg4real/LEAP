package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.shopBrand

/** 뜻을 정하는 낱말. 이 말의 오타만 바로잡는다. 다른 말의 오타는 답을 바꾸지 않으므로 그대로 둔다. */
private val meaning = ("정기지출 정기결제 전기요금 멤버십 고정비 통신비 보험료 구독료 이번달 지난달 저번달 결제일 몇가지 몇개 몇건 몇번 얼마 언제 며칠 " +
    "구독 월급 적금 예금 대출 결제 지출 자산 목표 만기 목록 비교").split(' ')

/** 위의 말과 자모 하나만 다르지만 따로 뜻이 있는 말. 이 말로 시작하면 고치지 않는다. */
private val lookalikes = ("일마다 지난날 이번날 엄마 설마 열마리 어제 인제 이제 언저리 요금 야금 예감 저금 지금 작금 적극 대충 대추 매출 배출 제출 기출 자신 재산 자선 자상 자사 자살 가산 " +
    "자손 적음 얼만 언젠 경제 견제 비료 반기 안기 말기 목포 구동 구속 구도 고독 기독 교정").split(' ')

// 짧은 말은 뒤에 조사처럼 붙는 글자가 올 때만 고친다. 묻는 말은 뒤에 무엇이 붙어도 뜻이 같다.
private const val TAILS = "은는이가을를도만료비일액로에의랑하중한된됐될해날들씩용"
private val asks = setOf("얼마", "언제", "며칠", "몇개", "몇건", "몇번")
private val linking = Regex("^(이랑|하고|까지|에서|은|는|이|가|을|를|도|랑|로|에|의|만)")

private val past = Regex("(?<!무)[썻앗엇햇됏됫냇줫졋랏잇삿봣](?=[어지니나냐는다던더음습네을])|[썻햇됏됫줫졋봣](?![가-힣])")
private val pastFixed = mapOf('썻' to '썼', '앗' to '았', '엇' to '었', '햇' to '했', '됏' to '됐', '됫' to '됐', '냇' to '냈', '줫' to '줬', '졋' to '졌',
    '랏' to '랐', '잇' to '있', '삿' to '샀', '봣' to '봤')
private val much = Regex("(?<![가-힣])(젤|제일|가장)?마니(?![가-힣])")
private val howMany = Regex("몇\\s*[게걔](?=[야에요죠지나임냐\\s?:]|$)")
private val stray = Regex("(?<=[가-힣])[ㄱ-ㅎㅏ-ㅣ]+")
private val quitting = Regex("(헤지|햬지|해쥐)(?=[하해방신은는]|\\s|$)")

/** 한글 한 글자의 첫소리, 가운뎃소리, 받침. */
private fun parts(char: Char) = (char.code - 0xAC00).let { Triple(it / 588, it % 588 / 28, it % 28) }

/** 글자 수가 같은 두 말에서 다른 자모의 수. 한글이 아닌 글자가 다르면 아주 다른 말로 본다. */
internal fun gap(a: String, b: String) = a.indices.sumOf { at ->
    if (a[at] == b[at]) 0 else if (a[at] !in '가'..'힣' || b[at] !in '가'..'힣') 9
    else { val (lead, vowel, tail) = parts(a[at]); parts(b[at]).let { (if (it.first != lead) 1 else 0) + (if (it.second != vowel) 1 else 0) + (if (it.third != tail) 1 else 0) } }
}

/** ㅑ와 ㅏ처럼 겹쳐 눌러 생기는 모음 하나만 다른지. 두 글자 이름은 다른 이름과 헷갈리기 쉬워 이때만 고친다. */
private fun slip(a: String, b: String) = gap(a, b) == 1 && a.indices.first { a[it] != b[it] }.let { at -> listOf(parts(a[at]).second, parts(b[at]).second).sorted() in slips }
private val slips = listOf(listOf(0, 2), listOf(4, 6), listOf(8, 12), listOf(13, 17), listOf(1, 5), listOf(3, 7))

/** "헬스 얼마야"의 헬스는 적어 둔 헬스장이다. "헬스 끊어 둔 거"는 그만둔 것이 아니라 등록한 것이다. 묻는 말을 읽을 때만 쓴다. */
internal fun Assistant.fullNames(said: String): String = samples.orEmpty().map { it.name }.distinct()
    .filter { name -> name.length >= 3 && name.last() in "장비료" && name.all { it in '가'..'힣' } && name !in said }
    .groupBy { it.dropLast(1) }.filterValues { it.size == 1 }.entries.fold(signedUp.replace(said, "등록한")) { text, (short, full) ->
        // "헬스 회비"와 "헬스비"는 헬스장에 내는 돈이다. "보험 요금"처럼 다른 것일 수 있는 말은 그대로 둔다.
        if (full.single().endsWith("장")) Regex("(?<![가-힣])$short\\s*(회비|이용료|이용권|회원권|비용|요금|비)(?=(은|는|이|가|도|를|을|랑|이랑|하고|만)?(\\s|[?.!,]|$))").replace(text) { "${full.single()} 회비" }.let { if (it != text) return@fold it }
        Regex("(?<![가-힣])$short(?=(은|는|이|가|도|를|을|랑|이랑|하고|만)?(\\s|[?.!,]|$))(?!\\s*(요금|회비|비|료|값|월세|적금|대출|목표|통장|카드|자금))").replace(text) { full.single() }
    }

private val signedUp = Regex("끊어\\s*(논|놓은|놨던|둔)(?=\\s|거|건|게)")

/**
 * 자모 하나만 어긋난 "구돗", "언재", "통신미"를 아는 말로 바로잡는다. 두 가지로 읽히거나 따로 뜻이 있는 말이면 그대로 둔다.
 * 묻는 말을 읽을 때만 쓴다. 고친 문장으로 기록하지 않는다.
 */
internal fun Assistant.repaired(asked: String, more: List<String> = emptyList()): String {
    val names = (more + samples.orEmpty().flatMap { listOf(it.name, it.label) } + plans.map { it.label } + assets.map { it.name } + goals.map { it.title } +
        receipts.filter { it.merchantId == "shop" }.map { shopBrand(it.displayMerchant) } + IntentModel.serviceAliases.values.flatten())
        .distinct().filter { name -> name.count { it != ' ' } >= 2 && name.all { it == ' ' || it in '가'..'힣' } }
    val keys = names.map { it.replace(" ", "") }
    val habits = past.replace(asked) { pastFixed.getValue(it.value[0]).toString() }.replace(Regex("[멏몆몃멷]"), "몇").replace("빠저", "빠져").replace(stray, "").replace(quitting, "해지")
        .let { much.replace(it) { found -> found.value.replace("마니", "많이") } }.let { howMany.replace(it) { found -> found.value.dropLast(1) + "개" } }
    val named = names.fold(habits) { text, name -> named(text, name, keys) }
    // "5일마다"의 "일마"는 "얼마"가 아니다.
    return Regex("(?<![0-9가-힣])[가-힣]+").replace(named) { fixed(it.value, keys) }
}

/** 직접 지은 이름이나 알림에서 읽은 가맹점을 한 글자 틀리게 적은 말인지. */
internal fun Assistant.misspelled(asked: String) = dictation.holdsPrivate(repaired(asked, dictation.ownWords))

/** "여행자긍"처럼 띄어쓰기까지 다른 이름도 그 이름으로 본다. */
private fun named(text: String, name: String, names: List<String>): String {
    val key = name.replace(" ", "")
    val at = text.indices.filter { text[it] != ' ' }
    for (start in 0..at.size - key.length) {
        val from = at[start]
        val end = at[start + key.length - 1]
        // 낱말 가운데에서 시작하는 말은 다른 낱말의 일부다.
        if (from > 0 && text[from - 1] != ' ' || end - from >= key.length + 1) continue
        val said = at.subList(start, start + key.length).map { text[it] }.joinToString("")
        if (if (key.length == 2) !slip(said, key) else gap(said, key) != 1) continue
        if ((meaning + lookalikes).any(said::startsWith) || names.any { it != key && (said.startsWith(it) || it.length == key.length && gap(said, it) == 1) }) continue
        return text.replaceRange(from, end + 1, name)
    }
    return text
}

private fun fixed(word: String, names: List<String>): String {
    val out = StringBuilder()
    var at = 0
    while (at < word.length) {
        val rest = word.substring(at)
        if (lookalikes.any(rest::startsWith)) break
        val exact = (meaning + names).filter(rest::startsWith).maxByOrNull { it.length }
        val near = meaning.filter { it.length <= rest.length && gap(rest.take(it.length), it) == 1 }
        val one = exact ?: near.singleOrNull { found -> found.length == near.maxOf { it.length } } ?: break
        val tail = rest.drop(one.length)
        if (exact == null && one.length == 2 && one !in asks && tail.isNotEmpty() && tail[0] !in TAILS && meaning.none(tail::startsWith)) break
        // 조사 뒤에 이어 붙인 "통신비는얼머야"도 읽는다.
        val particle = linking.find(tail)?.value.orEmpty()
        out.append(one).append(particle)
        at += one.length + particle.length
    }
    return out.append(word.substring(at)).toString()
}
