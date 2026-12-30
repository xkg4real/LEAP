package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.PrivateInput
import io.github.xkg4real.leap.assistant.mayHoldSecret
import io.github.xkg4real.leap.assistant.tellsSecret
import io.github.xkg4real.leap.automation.shopNames
import io.github.xkg4real.leap.cancel.cancelPlaces
import io.github.xkg4real.leap.followup.subscriptionServices
import io.github.xkg4real.leap.json.JsonList
import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson

private fun words(text: String) = text.split(' ').toSet()

/** 누구나 쓰는 말. 이런 이름의 가게를 가리면 묻는 말의 뜻이 사라지고, 가리지 않아도 가게인지 알 수 없다. */
private val everyday = words("구독 구독료 정기결제 정기지출 고정비 결제 결제일 결제내역 지출 소비 카드 카드값 현금 통장 계좌 월급 급여 저축 적금 예금 대출 투자 자산 이체 자동이체 입금 출금 " +
    "목표 계획 제안 일정 달력 할일 만기 해지 취소 환불 알림 금액 합계 요금 얼마 언제 오늘 내일 어제 이번 이번달 지난달 다음달 매달 매월 하나 전부 전체 모두 가게 상점 기록 내역 추가 삭제 수정 확인")

/** 짧은 이름 뒤에 붙어도 이름으로 보는 말. "공차에서"는 공차이고 "공차례"는 아니다. */
private val particles = words("은 는 이 가 을 를 의 도 만 에 로 와 과 랑 요 에서 에서는 에서도 에서만 에선 에는 에도 에만 에다 에다가 으로 이랑 하고 까지 부터 보다 에게 한테 야 이야 인데 " +
    "엔 나 이나 라도 이라도 라고 이라고 라는 이라는 말고 처럼 예요 이에요 였어 이었어")

private val numbered = Regex("\\[가게 ?([0-9]{1,6})\\]")

/** 밖으로 나가는 모든 글이 지나는 곳. 계좌번호로 보이는 말과 보내기로 하지 않은 결제처의 이름을 거른다. */
internal class Curtain(book: AgentBook) {
    /** 글에서 찾을 이름. [key]는 띄어쓰기를 뺀 소문자다. [shown]이 null이면 찾아도 그대로 둔다. [whole]은 앞뒤가 끊긴 낱말일 때만 이름으로 본다. */
    private class Name(val key: String, val shown: String?, val whole: Boolean)

    /** 번호로 바꿀 결제처. 차례가 번호다. */
    private val shops: List<String>
    /** 첫 글자로 나눠 둔 이름. 긴 이름을 먼저 본다. */
    private var names: Map<Char, List<Name>> = emptyMap()

    init {
        val own = book.ledger.run {
            expenses.flatMap { listOf(it.name, it.label) } + bankPlans.map { it.label } + goals.map { it.title } + holdings.map { it.name } +
                records.map { it.service.name }
        }.distinctBy(::key).filter { it.isNotBlank() }
        // 기록에 적은 이름은 알림에서 가져온 것이라도 보낸다.
        val recorded = own.mapTo(mutableSetOf(), ::key)
        val read = ((book.payments + book.signals.map { it.payment }).shopNames() +
            book.signals.mapNotNull { signal -> subscriptionServices.find { it.id == signal.merchantId }?.name } +
            book.ledger.expenses.flatMap { it.aliases + it.merchant } + book.hidden).distinctBy(::key).filter { it.isNotBlank() && key(it) !in recorded }
        shops = if (book.share.shops) emptyList() else read
        val hidden = shops.withIndex().filter { key(it.value) !in everyday }
        // "별빛정신과의원"을 "별빛정신과"로 줄여 불러도 알아본다. "GOOGLE CLOUD"의 앞부분은 해지 안내의 "Google Play"와 겹쳐서 뺀다.
        val shortened = hidden.flatMap { (at, shop) -> key(shop).let { key -> (4 until key.length).map { Name(key.take(it), "[가게${at + 1}]", whole = true) } } }
            .filter { it.key[0].isLetter() && it.key !in everyday && it.key != "google" && it.key != "apple" }
        // "쿠팡"에서 쓴 돈이 있어도 "쿠팡 와우"는 누구나 아는 구독의 이름이다. 가린 구독은 "Netflix"처럼 다른 표기도 같은 번호로 바꾼다.
        val services = (subscriptionServices.map { it.aliases + it.name } + cancelPlaces.map { it.aliases + it.name }).flatMap { names ->
            val at = hidden.find { shop -> names.any { key(it) == key(shop.value) } }?.index
            names.map { found(it, at?.let { "[가게${at + 1}]" }) }
        }
        val all = own.map { found(it, masked(it).takeIf { shown -> shown != it }) } + hidden.map { (at, shop) -> found(shop, "[가게${at + 1}]") } +
            read.filter { masked(it) != it }.map { found(it, masked(it)) } + services + shortened
        names = byLetter(all)
        // 할 일의 제목은 앱과 비서도 결제처의 이름을 넣어 짓는다. 통째로 지나가면 그 이름이 드러나므로 가릴 숫자가 있는 제목만 찾는다.
        names = byLetter(book.ledger.tasks.map { it.title }.filter { masked(it) != it }.map { found(it, name(it)) } + all)
    }

    private fun byLetter(all: List<Name>) = all.distinctBy { it.key }.sortedByDescending { it.key.length }.groupBy { it.key.first() }

    private fun key(name: String) = name.lowercase().filterNot { it.isWhitespace() }
    private fun found(name: String, shown: String?) = key(name).let { key -> Name(key, shown, whole = key.length < 3 || key.none { it.isLetter() }) }

    /** 보내면 안 되는 말이 들어 있으면 null. 끈 결제처의 이름은 "[가게1]"로 바꾼다. */
    fun question(raw: String): String? = if (mayHoldSecret(raw) || raw.holdsLongNumber()) null else cover(raw)

    /** 기록의 이름 하나. 밖으로 보낼 때만 쓴다. */
    fun name(raw: String): String = masked(cover(raw))

    /** 비밀이나 긴 숫자를 가린 이름. */
    private fun masked(raw: String): String {
        if (PrivateInput.mayContainSecret(raw) || raw.tellsSecret()) return "이름을 가린 항목"
        return buildString {
            var at = 0
            while (at < raw.length) {
                val digits = raw.drop(at).takeWhile { it.isDigit() }
                append(if (digits.length < 4 || digits.length == 4 && digits.toInt() in 1900..2099) digits.ifEmpty { raw[at].toString() } else "····")
                at += digits.length.coerceAtLeast(1)
            }
        }
    }

    /** 이름이 섞인 글. 도구의 결과와 앞말이 모두 지난다. JSON이면 값만 바꾸고 형식은 그대로 둔다. */
    fun text(raw: String): String {
        if (!raw.startsWith("{") || runCatching { parseJson(raw) as JsonObject }.isFailure) return cover(raw)
        return buildString {
            var at = 0
            while (at < raw.length) {
                if (raw[at] != '"') {
                    append(raw[at++])
                    continue
                }
                var end = at + 1
                while (raw[end] != '"') end += if (raw[end] == '\\') 2 else 1
                val quoted = raw.substring(at, ++end)
                // 항목의 이름은 앱이 지은 말이다.
                append(if (raw.getOrNull(end) == ':') quoted else JsonList(listOf(cover(parseJson(quoted) as String))).toString().drop(1).dropLast(1))
                at = end
            }
        }
    }

    /** "[가게1]"이 가리키는 결제처. */
    fun place(token: String): String? = token.trim().removeSurrounding("[", "]").takeIf { it.startsWith("가게") }
        ?.drop(2)?.trim()?.toIntOrNull()?.let { shops.getOrNull(it - 1) }

    /** 화면에 보일 답에서 "[가게1]"을 이름으로 되돌린다. */
    fun reveal(raw: String): String = numbered.replace(raw) { place(it.value) ?: it.value }

    private fun cover(text: String): String = buildString {
        var at = 0
        while (at < text.length) {
            val found = names[text[at].lowercaseChar()]?.firstNotNullOfOrNull { name -> text.endOf(name, at)?.let { name to it } }
            if (found == null) append(text[at++])
            else {
                val (name, end) = found
                append(name.shown ?: text.substring(at, end))
                at = end
            }
        }
    }

    /** [start]에서 [name]이 시작하면 끝나는 자리. 띄어쓰기와 대소문자가 달라도 같은 이름이다. */
    private fun String.endOf(name: Name, start: Int): Int? {
        var at = start
        for (letter in name.key) {
            while (at > start && at < length && this[at].isWhitespace()) at++
            if (at == length || this[at].lowercaseChar() != letter) return null
            at++
        }
        val before = getOrNull(start - 1)
        val after = getOrNull(at)
        // "KFC"를 "KFCX"에서, "365"를 "1,365원"에서 찾지 않는다.
        if (before.continues(this[start]) || after.continues(this[at - 1])) return null
        if (!name.whole) return at
        if (name.key.none { it.isLetter() } && (before.joins() || after.joins() && getOrNull(at + 1)?.isDigit() == true)) return null
        // "17,000원"의 "원"과 "[가게1]"의 "1"은 앞 글자에 이어진 말이다. "근처CU"는 아니다.
        if (before?.isLetterOrDigit() == true && (before.isDigit() || this[start].isDigit() || !before.latin && !this[start].latin)) return null
        val rest = substring(at).takeWhile { it.isLetterOrDigit() }
        return at.takeIf { rest.isEmpty() || rest in particles || this[at - 1].latin && !this[at - 1].isDigit() || rest[0].latin }
    }
}

private val Char.latin get() = code < 128
/** 영문과 숫자는 앞뒤로 이어지면 다른 낱말이다. */
private fun Char?.continues(edge: Char) = this != null && latin && isLetterOrDigit() && edge.latin && edge.isLetterOrDigit()
/** 금액, 날짜, 번호의 숫자를 잇는 글자. */
private fun Char?.joins() = this != null && this in ",.-:/"

/**
 * "원"과 쉼표 없이 이어진 아홉 자리 이상의 숫자가 있는지. 빈칸과 붙임표로 끊어 적은 것도 하나로 센다.
 * [mayHoldSecret]은 00으로 끝나는 숫자를 금액으로 보므로 계좌번호가 지나갈 수 있다.
 */
private fun String.holdsLongNumber(): Boolean {
    var digits = 0
    var gap = false
    var broken = false
    for (char in "$this\n") when {
        char.isDigit() -> {
            digits++
            broken = broken || gap
            gap = false
        }
        char == ' ' || char in "-‐‑–—−" -> gap = digits > 0
        else -> {
            if (digits >= 9 && (broken || char != '원')) return true
            digits = 0
            gap = false
            broken = false
        }
    }
    return false
}
