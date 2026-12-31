package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.assistant.Card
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

private fun key(name: String) = name.lowercase().filterNot { it.isWhitespace() }

/** 앱이 아는 구독의 이름과 다른 표기. */
private val known by lazy { subscriptionServices.flatMapTo(mutableSetOf()) { service -> (service.aliases + service.name).map(::key) } }

/** 기록에 적은 이름. 알림에서 가져온 것이라도 보낸다. */
private fun AgentBook.written(): List<String> = ledger.run {
    expenses.flatMap { listOf(it.name, it.label) } + bankPlans.map { it.label } + goals.map { it.title } + holdings.map { it.name } +
        records.map { it.service.name }
}.distinctBy(::key).filter { it.isNotBlank() }

/** 알림에서 읽은 이름 가운데 기록에 적지 않은 것. */
private fun AgentBook.overheard(): List<String> {
    val recorded = written().mapTo(mutableSetOf(), ::key)
    return ((payments + signals.map { it.payment }).shopNames() +
        signals.mapNotNull { signal -> subscriptionServices.find { it.id == signal.merchantId }?.name } +
        ledger.expenses.flatMap { it.aliases + it.merchant } + hidden).distinctBy(::key).filter { it.isNotBlank() && key(it) !in recorded }
}

/** 전송할 원장·감지 내역 없이, 질문에서 숨길 상호 사전만 기기에 유지한다. */
fun AgentBook.questionOnly(draft: Boolean = false) = AgentBook(
    io.github.xkg4real.leap.followup.Ledger(emptyList(), emptyList()), today,
    share = Share(notices = false), hidden = (overheard() + (payments + kept + signals.map { it.payment }).shopNames()).distinct(),
    draftOnly = draft,
)

/** 비서와 말할 때 알림에서 읽은 것. 앞에서 나눈 말을 다시 보내도 되는지 볼 때 지금 것과 견준다. */
data class Noticed(
    /** 결제의 번호와 금액을 섞은 수. 사용자가 이어 준 이름은 섞지 않아 기록을 고쳐도 그대로다. */
    val payments: Int = 0,
    /** 밖으로 나가는 글에서 가리는 이름. 띄어쓰기를 뺀 소문자다. */
    val veiled: Set<String> = emptySet(),
    /** 기록에 적어 가리지 않는 이름. */
    val written: Set<String> = emptySet(),
) {
    /**
     * [before]에 한 말을 [share]만큼 보내는 비서에게 지금 다시 보내도 되는지. 정식 앱에서는 그 차례에 쓰인 가게만 견준다.
     * 합계를 보내는 앱에서는 결제가 바뀌었으면 앞뒤 합계를 빼서 한 건의 금액을 알 수 있다.
     */
    fun mayRepeat(before: Noticed, share: Share): Boolean = share.shops || (!share.notices || payments == before.payments) &&
        // 줄인 이름은 긴 이름을 보고 가린다.
        before.veiled.all { name -> name in veiled || name in written || !share.notices && name in known || name.length >= SHORTEST && veiled.any { it.startsWith(name) } }

    /** 앱이 이름으로 되돌려 적은 [text]에 나오는 이름만 남긴 것. 보관할 때 다른 가게의 이름까지 적어 두지 않는다. */
    fun about(text: String): Noticed = key(text).let { words -> Noticed(payments, veiled.filterTo(mutableSetOf()) { it in words }) }
}

fun AgentBook.noticed() = Noticed(payments.map { listOf(it.id, it.amount, it.cancelled) }.hashCode(), overheard().mapTo(mutableSetOf(), ::key), written().mapTo(mutableSetOf(), ::key))

/** 줄여 부른 이름으로 볼 가장 짧은 길이. */
private const val SHORTEST = 4

private val numbered = Regex("\\[가게 ?([0-9]{1,6})\\]")
private val marks = Regex("〔(가게 ?[0-9]{1,6})〕")

/**
 * 정식 앱의 앞말. 처음 보낸 질문과 화면에 되돌려 쓴 이름을 그때의 번호로 보관한다.
 * 번호표에는 그 차례에서 실제로 쓴 이름만 남기며, 비서나 기록 전체를 붙들지 않는다.
 */
class OriginalWords internal constructor(
    private val question: String?,
    private val answer: String?,
    private val cards: List<Card>,
    private val shops: Map<String, String>,
) {
    private fun move(text: String, number: (String) -> String) = numbered.replace(text) { token ->
        shops[token.groupValues[1]]?.let(number) ?: token.value
    }

    internal fun repeat(said: Said, number: (String) -> String): Said {
        if (said.mine) return Said(true, move(requireNotNull(question), number))
        return Said(false, move(answer ?: "앱이 답함", number), cards.map { card -> card.covered { move(it, number) } }, said.state)
    }

    /** 확인 카드에서 값을 고쳐 저장했다. 질문과 답은 그대로 두고 새 카드만 처음 보낼 때 한 번 가린다. */
    fun edited(card: Card, book: AgentBook): OriginalWords {
        val curtain = Curtain(book.within(Share(notices = false)))
        val asked = question?.let { move(it, curtain::number) }
        val replied = answer?.let { move(it, curtain::number) }
        shops.values.forEach(curtain::number)
        // 저장 뒤 지운 항목도 제목의 긴 숫자를 가린다. 금액과 날짜는 그대로 둔다.
        val saved = Card(card.entry, curtain.echo(curtain.answered(card.title)),
            card.rows.map { (label, value) -> label to curtain.answered(value) })
        return original(curtain.given, asked, replied, listOf(saved), maskedAnswer = true)
    }

    /** 내역을 지운 이름이 든 차례만 빼고, 말에 없던 결제처가 사라진 경우는 잇는다. */
    fun noticed(before: Noticed) = Noticed(before.payments, shops.values.mapTo(mutableSetOf(), ::key))
}

internal fun Card.covered(hide: (String) -> String) =
    Card(entry, hide(title), rows.map { (label, value) -> label to hide(value) })

/** 이 요청에서 붙인 번호만 되살린다. 이후에 알게 된 가게나 새로 바뀐 할 일은 참조하지 않는다. */
internal fun original(shops: List<String>, asked: String?, answer: String?, cards: List<Card>, maskedAnswer: Boolean = false): OriginalWords {
    // 짧은 이름도 조사와 상관없이 되돌린다. 번호 옆에 다른 글자가 붙어도 원래는 번호였다.
    val given = shops.withIndex().filter { it.value.isNotEmpty() }.sortedByDescending { it.value.length }
    fun hide(text: String): String = buildString {
        var i = 0
        while (i < text.length) {
            val match = given.firstOrNull { text.startsWith(it.value, i) }
            if (match == null) append(text[i++])
            else {
                append("[가게${match.index + 1}]")
                i += match.value.length
            }
        }
    }
    val hidden = if (maskedAnswer) answer else answer?.let(::hide)
    val used = mutableMapOf<String, String>()
    fun keep(text: String) {
        for (token in numbered.findAll(text)) shops.getOrNull(token.groupValues[1].toInt() - 1)?.let { used[token.groupValues[1]] = it }
    }
    asked?.let(::keep)
    hidden?.let(::keep)
    cards.forEach { card -> keep(card.title); card.rows.forEach { keep(it.second) } }
    return OriginalWords(asked, hidden, cards, used)
}

/** 먼저 살펴본 글은 질문이 없다. 기기에 잠가 둔 글을 다시 열어도 그때 되돌린 이름만 가린다. */
fun AgentOutcome.Reviewed.original(text: String): OriginalWords? =
    restored?.let { original(it, null, text, if (cards.isEmpty()) emptyList() else maskedCards) }

/** 비서가 켜진 상태에서 기기가 먼저 답한 질문도 처음 내보낼 때의 글을 보관한다. */
fun AgentBook.localQuestions(): (String) -> OriginalWords? {
    val curtain = Curtain(within(Share(notices = false)))
    return { question -> curtain.question(question)?.let { original(curtain.given, it, null, emptyList()) } }
}

/**
 * 밖으로 나가는 모든 글이 지나는 곳. 계좌번호로 보이는 말과 보내기로 하지 않은 결제처의 이름을 거른다.
 * 알림에서 읽은 것을 보내지 않는 앱에서는 이용자의 말과 할 일의 제목에서만 결제처를 찾는다. 비서가 어림해 적은 이름까지 번호로 바꾸면 그곳에서 결제했는지 드러난다.
 */
internal class Curtain(private val book: AgentBook) {
    /** 글에서 찾을 이름. [key]는 띄어쓰기를 뺀 소문자다. [shop]이 있으면 그 번호로, 없으면 [shown]으로 바꾸고, 둘 다 null이면 그대로 둔다. [whole]은 앞뒤가 끊긴 낱말일 때만 이름으로 본다. */
    private class Name(val key: String, val whole: Boolean, val shop: String? = null, val shown: () -> String? = { null })

    private val silent = !book.share.notices
    /** 번호로 바꿀 결제처. 차례가 번호다. 알림에서 읽은 것을 보내지 않는 앱에서는 몇 곳에서 썼는지 드러나지 않게, 글에 처음 나올 때 넣는다. */
    private val shops: MutableList<String>
    val given: List<String> get() = shops
    /** 첫 글자로 나눠 둔 이름. 긴 이름을 먼저 본다. */
    private val names: Map<Char, List<Name>>
    /** 그 가운데 기록의 이름. 알림에서 무엇을 읽었든 같다. */
    private val recorded: Map<Char, List<Name>>

    init {
        val own = book.written()
        val services = subscriptionServices.map { it.aliases + it.name }
        // 알림에서 읽은 것을 보내지 않는 앱은 앱이 아는 구독의 이름을 결제했든 아니든 그대로 보낸다.
        val read = book.overheard().filter { !silent || key(it) !in known }
        shops = (if (silent || book.share.shops) emptyList() else read).toMutableList()
        val hidden = if (book.share.shops) emptyList() else read.filter { key(it) !in everyday }
        // "별빛정신과의원"을 "별빛정신과"로 줄여 불러도 알아본다. "GOOGLE CLOUD"의 앞부분은 해지 안내의 "Google Play"와 겹쳐서 뺀다.
        val shortened = hidden.flatMap { shop -> key(shop).let { key -> (SHORTEST until key.length).map { Name(key.take(it), whole = true, shop) } } }
            .filter { it.key[0].isLetter() && it.key !in everyday && it.key != "google" && it.key != "apple" }
        // "쿠팡"에서 쓴 돈이 있어도 "쿠팡 와우"는 누구나 아는 구독의 이름이다. 가린 구독은 "Netflix"처럼 다른 표기도 같은 번호로 바꾼다.
        val public = (services + cancelPlaces.map { it.aliases + it.name }).flatMap { names ->
            val shop = hidden.find { shop -> names.any { key(it) == key(shop) } }
            names.map { found(it, shop) }
        }
        val mine = own.map { masking(it) }
        val all = mine + hidden.map { found(it, it) } + read.filter { masked(it) != it }.map { masking(it) } + public + shortened
        val plain = byLetter(all)
        recorded = byLetter(mine)
        // 할 일의 제목은 앱과 비서도 결제처의 이름을 넣어 짓는다. 통째로 지나가면 그 이름이 드러나므로 가릴 숫자가 있는 제목만 찾는다.
        names = byLetter(book.ledger.tasks.map { it.title }.filter { masked(it) != it }.map { title -> found(title) { masked(cover(title, plain)) } } + all)
    }

    private fun byLetter(all: List<Name>) = all.distinctBy { it.key }.sortedByDescending { it.key.length }.groupBy { it.key.first() }

    private fun found(name: String, shop: String? = null, shown: () -> String? = { null }) =
        key(name).let { key -> Name(key, whole = key.length < 3 || key.none { it.isLetter() }, shop, shown) }
    /** 숫자를 가릴 것이 없으면 적힌 그대로 둔다. */
    private fun masking(name: String) = masked(name).takeIf { it != name }.let { shown -> found(name) { shown } }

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

    /** 이름이 섞인 글. */
    fun text(raw: String): String = covered(raw, names)

    /** 도구의 답과 고쳐 쓰라는 말. 알림에서 읽은 것을 보내지 않는 앱에서는 비서가 적은 이름을 적은 그대로 돌려준다. */
    fun result(raw: String): String = covered(raw, if (silent) recorded else names)

    /** 비서가 적었거나 기록에 있는 이름 하나를 도구의 답에 적을 때. */
    fun echo(raw: String): String = masked(result(raw))

    /** 비서가 앞에서 한 답. 이름을 되돌려 둔 글이라, 이용자가 말했거나 할 일의 제목에 있는 가게만 번호로 바꾼다. 나머지는 비서가 스스로 적은 이름이다. */
    fun answered(raw: String): String {
        if (!silent) return text(raw)
        book.ledger.tasks.forEach { cover(it.title) }
        val known = shops.toSet()
        return cover(raw, names) { it.shop == null || it.shop in known }
    }

    fun repeat(said: Said): Said? = said.original?.repeat(said, ::number)

    /** JSON이면 값만 바꾸고 형식은 그대로 둔다. */
    private fun covered(raw: String, names: Map<Char, List<Name>>): String {
        if (!raw.startsWith("{") || runCatching { parseJson(raw) as JsonObject }.isFailure) return cover(raw, names)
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
                append(if (raw.getOrNull(end) == ':') quoted else JsonList(listOf(cover(parseJson(quoted) as String, names))).toString().drop(1).dropLast(1))
                at = end
            }
        }
    }

    /** "[가게1]"이 가리키는 결제처. */
    fun place(token: String): String? = token.trim().removeSurrounding("[", "]").takeIf { it.startsWith("가게") }
        ?.drop(2)?.trim()?.toIntOrNull()?.let { shops.getOrNull(it - 1) }

    /** 화면에 보일 답에서 "[가게1]"을 이름으로 되돌린다. */
    fun reveal(raw: String): String = numbered.replace(raw) { place(it.value) ?: it.value }

    /** 이름으로 되돌리는 대신 앱이 준 번호라고만 표시한다. 지어낸 번호는 그대로 둔다. [unmarked]로 되돌린다. */
    fun marked(raw: String): String = numbered.replace(raw) { found -> place(found.value)?.let { "〔${found.value.drop(1).dropLast(1)}〕" } ?: found.value }

    /** 오늘치 글에서 쓰지 않은 번호를 빼고, 카드에서 쓰는 번호를 같은 표에 맞춘다. */
    fun renumber(text: String, kept: MutableList<String>) = numbered.replace(text) { token ->
        place(token.value)?.let { number(it, kept) } ?: token.value
    }

    fun number(shop: String): String = number(shop, shops)

    private fun number(shop: String, list: MutableList<String>): String {
        if (shop !in list) list += shop
        return "[가게${list.indexOf(shop) + 1}]"
    }

    private fun cover(text: String, names: Map<Char, List<Name>> = this.names, sought: (Name) -> Boolean = { true }): String = buildString {
        var at = 0
        while (at < text.length) {
            val found = names[text[at].lowercaseChar()]?.firstNotNullOfOrNull { name -> if (sought(name)) text.endOf(name, at)?.let { name to it } else null }
            if (found == null) append(text[at++])
            else {
                val (name, end) = found
                append(name.shop?.let(::number) ?: name.shown() ?: text.substring(at, end))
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

internal fun String.unmarked() = marks.replace(this, "[$1]")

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
