package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.shopBrand
import io.github.xkg4real.leap.automation.sumByCurrency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth

/** 물은 말의 대상. */
internal sealed interface About {
    val title: String

    /** [group]이면 구독이나 고정비처럼 묶음 전체를 말한 것이다. */
    data class Charges(val ids: List<String>, override val title: String, val group: Boolean = false) : About
    data class Plans(val ids: List<String>, override val title: String) : About
    /** 직접 적은 자산. [names]가 비어 있으면 그 종류의 기록이 없다. */
    data class Held(val names: List<String>, override val title: String) : About
    data class Shop(override val title: String) : About
    data object Spent : About { override val title = "쓴 돈" }
    /** 가까운 결제부터 셌을 때 [skip]번째 다음. */
    data class Next(val skip: Int) : About { override val title = "다음 결제" }
}

internal enum class Ask { AMOUNT, WHEN, COUNT, MOST, LEAST, YEAR, SAVE, CHECKED, SPENT, CHANGE, MATURITY, RANK }

/** 무엇을 물었는지. "그럼 지난달은?"처럼 줄여 물으면 말하지 않은 부분을 여기서 채운다. */
internal data class Focus(val about: About, val ask: Ask, val last: Boolean = false)

private fun cue(words: String) = Regex(words)

private val strayTime = cue("작년|재작년|올해|내년|지지난|저저번|분기|반기|어제|그제|(이번|요번|지난|저번|다음|담)\\s*주|주말|(?<![0-9])([2-9]|[0-9]{2,4})\\s*년")
private val thisMonth = cue("(이번|요번|이)\\s*달|이달")
private val lastMonth = cue("(지난|저번)\\s*(번\\s*)?달|전월|전달")
private val nextMonth = cue("(다음|담)\\s*달|내달")
private val monthNumber = cue("(?<![0-9])(1[0-2]|[1-9])월(?!급)")
private val dayNumber = cue("(?<![0-9])([0-9]{1,2})일(?!\\s*(뒤|후|동안|간|치|마다))")
private val nearDay = cue("오늘|내일|모레")
private val thisWeek = cue("(이번|요번)\\s*주(?![가-힣]*말)(까지|에|엔|안에)?|(일주일|7일)\\s*(안|내|동안)(에|으로)?")
private val nextWeek = cue("(다음|담)\\s*주(?![가-힣]*말)(까지|에|엔)?")

/** "반년"이나 "석 달 치"처럼 몇 달을 곱해 달라는 말. */
private val span = cue("반년|(?<![0-9열])([2-9]|1[01]|두|세|석|넉|네|다섯|여섯)\\s*(달|개월)\\s*(이면|치|동안|간|넣으면|모으면|부으면|내면)")
private val year = cue("해마다|한\\s*해(에)?|(?<![0-9])(일|1)\\s*년\\s*(치|간|동안|이면|으로|에|만|을|은)?|연간|년간|열두\\s*달|12\\s*개월(이면|에|치)?|일년")
private val left = cue("(월급|급여|봉급)에서.*(빼면|제하면|제외하면|빼고)|(치르|빼|제하|제외|나가고|내고|내면|붓고|부으면|넣고|넣으면).*(남|여윳|여유|쓸\\s*수|쥐)|(남는|남을|여유)\\s*돈|여윳돈|돈\\s*(이|은)?\\s*(얼마나?|좀)?\\s*(남(아|을|지|나|냐|는|겠))")
private val count = cue("몇\\s*(개|건|군데|가지|곳|종류)|갯수|개수|가짓수|건수")
private val most = cue("(제일|가장|젤|최고로?|최대)\\s*(많이\\s*)?(비싼|비싸|큰|크게|많이\\s*(나가|내|드|빠)|부담|높은|덩어리)")
private val least = cue("(제일|가장|젤|최저)\\s*(싼|싸|작은|적은|저렴|낮은|적게)")
private val save = cue("(해지|끊|취소|없애|정리하|안\\s*(쓰|보|내|하)|그만\\s*(두|쓰|보|듣)|남기|줄이|빼)[가-힣]*(면|다면|으면).*(얼마|굳|아끼|아껴|아낄|아낀|절약|세이브|이득|줄어)")
private val due = cue("언제|며칠|몇\\s*일|날짜|결제일|납부일|납입일|월급날|이체일")
private val rank = cue("(큰|비싼|많은|높은|싼|작은|적은|금액)\\s*(순서|순위|순)|순서대로|순위|랭킹|줄\\s*세")
private val amount = cue("어느\\s*정도|(드는|들어가는|나가는|내는)\\s*(돈|거|게)|어떻게\\s*(되|돼|됐)|원금|잔금|얼마|얼만|금액|총액|합계|합치|합쳐|합하|더하|더해|총|액수|요금|알려|보여|불러|적어놨|적혀|내역|뭐|뭔|있지|있나|있었")
private val spent = cue("줬(는|지|더|었|나|어)|썼|쓴|긁(었|은|힌|혔|음)|질렀|지른|꼴아|지출한|지출했|나왔|나갔|나간|냈|시킨|시켰|얼마치|털렸|털린|갖다\\s*(바|줬)|태웠|쏟아|결제\\s*(됐|되었|했|한|된)|빠졌|빠져나갔|샀")
private val change = cue("보다|비교|대비|(더|덜)\\s*(많이\\s*|적게\\s*)?(썼|쓴|나|냈)|늘었|줄었|차이")
private val checked = cue("(넣었|냈|보냈|들어왔|입금\\s*됐|이체\\s*했|이체\\s*됐|납입\\s*했|부었|빠졌|나갔|확인\\s*했)(나|니|어|냐|던가|는지|을까|지|나요|었나)|안\\s*(넣었|냈|보냈|들어왔|부었)")
private val mature = cue("찾는\\s*날|찾을\\s*수|타는\\s*날|디데이|d-?day|만기|끝나|풀리|(며칠|얼마나)\\s*남")
private val interest = cue("이자|금리|이율|수익률|수익")
// 금액 앞뒤에 오면 기록한 금액을 물은 것이 아닌 말.
private val otherFigure = cue("지원금|위약금|할인|환급|환불|수수료|연체|한도|포인트|마일리지|부가세|세금|배당|시세|평균|적정|남들|시중|정가|추천|혜택")
private val several = cue("(두\\s*개|세\\s*개|둘|셋|모두|전부|다)\\s*(이|다|를|을)?\\s*(합|더|해서)|둘\\s*다|합치면|합쳐서|합하면|더하면")
private val joined = cue("(까지|도|랑|하고|과|와)\\s*(다\\s*)?(더하|더해|합치|합쳐|합하|합해|포함|넣으|넣고|치면|하면)|추가하면")
private val following = cue("^\\s*(그\\s*)?(다음|담)\\s*(은|엔|에는|에|꺼|거|것|건|번)")
private val pointing = cue("^\\s*(그럼|그러면|근데|그런데)?\\s*(그거|그걸|그것|그건|그게|이거|이걸|이건|그\\s|둘이|둘)")
// 해지 기록과 감지 내역은 금액이나 날짜가 아니라 그 화면의 기록을 묻는 말이다.
private val logs = cue("(해지|취소|탈퇴)\\s*(한\\s*)?(기록|내역|이력|신청|확인|여부)|중복|두\\s*번\\s*(결제|나가|빠)|감지|(요금|값|가격|금액)\\S*\\s*(\\S+\\s*)?(올랐|올라|오른|인상|비싸졌|내렸|내린|인하)")
private val stopping = cue("해지|탈퇴|끊|취소")
/** 앞에 말한 것을 뺀 나머지를 묻는 말. */
private val without = cue("(\\S+(?:\\s\\S+)?)\\s*(말고|빼고|빼면|제외하고|제외하면|제외한|없으면|없이)")
private val between = cue("(?:(1[0-2]|[1-9])월\\s*)?([0-9]{1,2})일?\\s*(?:부터|에서|~|-)\\s*(?:(1[0-2]|[1-9])월\\s*)?([0-9]{1,2})일")
private val oneLeft = cue("하나만|한\\s*(개|곳)만")
private val afford = cue("감당|(사도|써도|내도|들어도|해도)\\s*(될|되|괜찮)|여유\\s*(가\\s*)?(될|있)|무리")

private val groups = listOf(
    "구독" to cue("구독|멤버십"),
    "고정비" to cue("고정비|공과금|고정\\s*지출"),
    "정기지출" to cue("정기\\s*적?\\s*(으로\\s*)?(결제|지출|나가)|자동\\s*결제|(매달|매월|달마다|다달이|한\\s*달에)\\s*(\\S+\\s*)?(나가|내는|결제|빠지|빠져|드는)"),
)
private val planWords = listOf(
    BankKind.SALARY to cue("월급|급여|봉급"), BankKind.SAVINGS to cue("적금|청약"), BankKind.CMA to cue("cma"),
)
private val assetWords = listOf(
    AssetKind.DEPOSIT to cue("예금"), AssetKind.LOAN to cue("갚아야\\s*(할|하는|되는|될)|갚을\\s*(돈|거|게)|대출|빚|부채|마통|마이너스\\s*통장"), AssetKind.CASH to cue("현금|통장\\s*잔"),
)
private val net = cue("순\\s*자산|총\\s*자산|전\\s*재산|재산|자산")
private val owned = cue("(모아\\s*(둔|놓은|논)|모은|저축해\\s*둔|가진|가지고\\s*있는|갖고\\s*있는)\\s*(돈|거|것|금액|게)|(대출|빚)\\S*\\s*(말고|빼고|제외)")
/** 흔히 줄여 부르는 상점. */
private val nicknames = listOf("스벅" to "스타벅스", "배민" to "배달의민족", "올영" to "올리브영", "(?<!마켓)컬리" to "마켓컬리", "맥날" to "맥도날드", "쿠이(?=츠|\\s|에|$)" to "쿠팡이츠",
    "투썸(?!플)" to "투썸플레이스", "파바" to "파리바게뜨", "뚜쥬" to "뚜레쥬르", "써브웨이|서브웨이" to "써브웨이", "세븐(?!일)" to "세븐일레븐", "메가\\s*커피" to "메가MGC커피", "컴포즈(?!커)" to "컴포즈커피", "이디야(?!커)" to "이디야커피")
    .map { (short, name) -> Regex(short) to name.lowercase() }

private fun key(text: String) = IntentModel.compactQuery(text)

/** "회사껀"이나 "개인 거는"에서 계정 이름만 남긴다. */
private fun Assistant.plainLabels(text: String) = samples.orEmpty().map { it.label.lowercase() }.filter { it.length >= 2 }.distinct()
    .fold(text) { rest, label -> rest.replace(Regex(Regex.escape(label) + "\\s*(용|계정)?\\s*(꺼|거|것|껀|건|걸)(?![가-힣]*\\s*없)(는|은|만|도|로|를|요)?(?=[\\s?.!,]|$)"), "$label ") }

private fun Assistant.charges(ids: List<String>) = samples.orEmpty().filter { it.id in ids }
private fun Assistant.group(name: String): About.Charges = About.Charges(samples.orEmpty().filter { name == "정기지출" || it.fixed == (name == "고정비") }.map { it.id }, name, group = true)

private fun Assistant.focus(topic: Topic?): Focus? = when (topic) {
    is Topic.Looked -> topic.focus
    is Topic.Service -> samples.orEmpty().filter { it.service == topic.id }.takeIf { it.isNotEmpty() }?.let { Focus(About.Charges(it.map { item -> item.id }, topic.label), Ask.AMOUNT) }
    is Topic.Bill -> samples.orEmpty().filter { it.fixed && (it.name == topic.name || it.service == fixedBills[topic.name]) }.takeIf { it.isNotEmpty() }
        ?.let { Focus(About.Charges(it.map { item -> item.id }, topic.name), Ask.AMOUNT) }
    Topic.Fees -> Focus(group("구독"), Ask.AMOUNT)
    Topic.Expenses -> Focus(group("정기지출"), Ask.AMOUNT)
    is Topic.Bank -> plans.filter { it.kind == topic.kind.kind }.takeIf { it.isNotEmpty() }?.let { Focus(About.Plans(it.map { plan -> plan.id }, topic.label), Ask.AMOUNT) }
    else -> null
}

/** 한 서비스나 고정비를 모두 가리키면 원래 주제로 둔다. "해지 방법은?"처럼 그 주제에서만 잇는 말이 있다. */
private fun Assistant.topic(focus: Focus): Topic {
    val about = focus.about
    if (about is About.Charges) {
        val items = charges(about.ids)
        when {
            about.group && about.title == "구독" -> return Topic.Fees
            about.group && about.title == "정기지출" -> return Topic.Expenses
        }
        items.map { it.service }.distinct().singleOrNull()?.let { id ->
            if (samples.orEmpty().count { it.service == id } == items.size) {
                if (id in IntentModel.serviceAliases) return Topic.Service(id)
                fixedBills.entries.firstOrNull { it.value == id }?.let { return Topic.Bill(it.key) }
            }
        }
    }
    return Topic.Looked(focus)
}

/**
 * 물은 말을 대상, 알고 싶은 것, 기간으로 나눠 읽고 기록에서 계산한다. 대상이나 물은 것을 모르면 null이다.
 * 답의 제목에 무엇을 계산했는지 적어 잘못 읽었을 때 알아볼 수 있게 한다.
 */
internal fun Assistant.look(asked: String, previous: Topic?): ConversationReply? {
    val mine = samples ?: return null
    val said = nicknames.fold(plainLabels(mended(everyday(asked).lowercase().replace("\n", " ").replace(newYear, "내년 1월 ")))) { text, (short, name) -> short.replace(text, name) }
    val figures = said.money()
    paidOff(said)?.let { return it }
    if (figures.isNotEmpty()) return figures.singleOrNull()?.let { supposed(said, it) }
    // "내년 1월"은 석 달 안의 달이면 그냥 "1월"과 같다.
    val text = Regex("내년\\s*(?=(1[0-2]|[1-9])월)").replace(said) { found ->
        val number = said.substring(found.range.last + 1).takeWhile { it.isDigit() }.toInt()
        if (number < now.monthValue) "" else found.value }
    // "오늘 확인할 구독은?"은 결제일이 아니라 해지한 뒤 확인하기로 한 기록을 묻는다.
    if (Regex("확인\\s*(할|해야)").containsMatchIn(text)) return null
    paidOn(text)?.let { return it }
    val week = if (spent.containsMatchIn(text)) null else thisWeek.find(text) ?: nextWeek.find(text)
    if (outsideTopic.containsMatchIn(text) || week == null && strayTime.containsMatchIn(text) || logs.containsMatchIn(text)) return null
    val before = focus(previous)
    except(text, before)?.let { return it }
    between.find(text)?.takeIf { !spent.containsMatchIn(text) && Regex("나가|나갈|빠지|빠질|빠져|결제|내야|내는|낼|일정|예정").containsMatchIn(text) }?.let { found ->
        val (m1, d1, m2, d2) = found.destructured
        val first = m1.toIntOrNull() ?: now.monthValue
        val start = YearMonth.of(if (first < now.monthValue) now.year + 1 else now.year, first)
        val second = m2.toIntOrNull() ?: first
        val end = YearMonth.of(if (second < first) start.year + 1 else start.year, second)
        if (d1.toInt() !in 1..start.lengthOfMonth() || d2.toInt() !in 1..31 || strayWords(text.replaceRange(found.range, " "), emptyList()).isNotEmpty()) return null
        val from = start.atDay(d1.toInt())
        val to = end.atDay(minOf(d2.toInt(), end.lengthOfMonth()))
        return if (to < from) null else agenda("그동안", from, to, null)
    }

    if (left.containsMatchIn(text) && !otherFigure.containsMatchIn(text)) return remainder(text)

    val back = lastMonth.containsMatchIn(text)
    val current = thisMonth.containsMatchIn(text)
    val numbered = monthNumber.findAll(text).map { it.groupValues[1].toInt() }.toList()
    val soon = nextMonth.containsMatchIn(text)
    val twoMonths = !span.containsMatchIn(text) && (numbered.size == 2 && numbered.toSet() == setOf(now.monthValue, now.minusMonths(1).monthValue) || back && current || Regex("(?<!열)두\\s*달|(?<![0-9])2\\s*달").containsMatchIn(text) && numbered.isEmpty()) && Regex("더하|더해|둘\\s*다|다\\s|합|총").containsMatchIn(text)
    if (numbered.size > 1 && !twoMonths) return null
    val past = spent.containsMatchIn(text)
    val month = YearMonth.from(now)
    val said2 = numbered.singleOrNull()?.let { number ->
        val near = YearMonth.of(month.year, number)
        when {
            number == month.monthValue -> month
            number == month.minusMonths(1).monthValue -> month.minusMonths(1)
            past -> return null
            near < month -> near.plusMonths(12)
            else -> near
        }
    }
    val ahead = if (soon) month.plusMonths(1) else said2?.takeIf { it > month }
    val last = back || said2 == month.minusMonths(1)
    val day = dayNumber.find(text)?.groupValues?.get(1)?.toInt()?.takeIf { it in 1..31 }
    val near = nearDay.find(text)?.value

    var about = subject(text, before) ?: return null
    if (about.isEmpty() && week != null && "만기" in text) about = listOf(About.Held(assets.filter { it.amount > 0 && it.kind.matures }.map { it.name }, ""))
    val wanted = when {
        save.containsMatchIn(text) && about.none { it is About.Held || it is About.Plans } -> Ask.SAVE
        mature.containsMatchIn(text) && (about.any { it is About.Held } || about.isEmpty() && before?.about is About.Held) -> Ask.MATURITY
        year.containsMatchIn(text) || span.containsMatchIn(text) -> Ask.YEAR
        change.containsMatchIn(text) -> Ask.CHANGE
        rank.containsMatchIn(text) -> Ask.RANK
        count.containsMatchIn(text) -> Ask.COUNT
        most.containsMatchIn(text) -> Ask.MOST
        least.containsMatchIn(text) -> Ask.LEAST
        checked.containsMatchIn(text) && about.any { it is About.Plans } -> Ask.CHECKED
        past && !(Regex("매달|매월|다달이").containsMatchIn(text) && due.containsMatchIn(text)) -> Ask.SPENT
        due.containsMatchIn(text) -> Ask.WHEN
        amount.containsMatchIn(text) -> Ask.AMOUNT
        else -> null
    }
    // 여러 달 치는 매달 나가는 항목만 곱한다.
    span.find(text)?.let { found ->
        val months = when (val said = found.groupValues[1]) { "" -> 6; "두" -> 2; "세", "석" -> 3; "네", "넉" -> 4; "다섯" -> 5; "여섯" -> 6; else -> said.toInt() }
        if (strayWords(found.range.let { text.replaceRange(it, " ") }, about).isNotEmpty()) return null
        return forMonths(about.singleOrNull() ?: before?.about ?: return null, months)
    }
    // "해지 방법 알려줘"의 "알려줘"를 보고 금액을 답하지 않는다.
    if (stopping.containsMatchIn(text) && wanted != Ask.SAVE && wanted != Ask.YEAR) return null
    // "새봄요가 구독료"처럼 등록하지 않은 이름이 앞에 있으면 구독 전체를 물은 것이 아니다.
    val known = strayWords(text, about).isEmpty() && (about.none { it is About.Charges && it.group } || missing(asked) == null)

    if (week != null && !mature.containsMatchIn(text)) {
        val items = about.filterIsInstance<About.Charges>()
        if (!known || items.size != about.size) return null
        if (!Regex("나가|나갈|빠지|빠질|빠져|결제|내야|내는|낼|이체|일정|예정|구독|고정비|납부|챙").containsMatchIn(text)) return null
        val next = nextWeek.containsMatchIn(text)
        // 1970년 1월 1일은 목요일이다.
        val monday = now.minusDays((now.toEpochDay() + 3).mod(7L))
        val from = if (next) monday.plusDays(7) else now
        val to = if (next) monday.plusDays(13) else if ("주일" in week.value || "7" in week.value) now.plusDays(6) else monday.plusDays(6)
        return agenda(if (next) "다음 주" else if (to == now.plusDays(6)) "일주일 안에" else "이번 주", from, to, items.flatMap { it.ids }.distinct().takeIf { items.isNotEmpty() })
    }

    // 정해진 날짜나 앞으로 올 달의 일정을 묻는 말.
    if ((day != null || near != null || ahead != null) && !past && about.all { it is About.Charges || it is About.Plans }) {
        val items = about.filterIsInstance<About.Charges>()
        if (about.isNotEmpty() && items.size != about.size) return null
        if (!Regex("나가|나갈|빠지|빠질|빠져|결제|내야|내는|낼|이체|들어오|일정|예정|구독|고정비|납부").containsMatchIn(text) && items.isEmpty()) return null
        if (!known) return null
        return calendar(ahead, day, near, if (items.isEmpty()) null else About.Charges(items.flatMap { it.ids }.distinct(), items.joinToString(", ") { it.title }))
    }

    var ask = wanted ?: Ask.SPENT.takeIf { about.singleOrNull() is About.Shop }
    if (twoMonths) {
        val target = (about.singleOrNull() ?: before?.about) ?: return null
        return if (known) bothMonths(target) else null
    }
    // "지난달에 제일 많이 쓴 곳", "지출 큰 순서로"는 어디에 썼는지를 묻는 말이다.
    if (about.isEmpty() && (rank.containsMatchIn(text) && Regex("지출|소비|쓴|썼").containsMatchIn(text) || Regex("(제일|가장|젤)\\s*(많이\\s*)?(돈\\s*)?(많이\\s*)?(쓴|썼)|많이\\s*(쓴|썼).{0,4}(곳|데|가게)").containsMatchIn(text)))
        return if (!known) null else if (last) topLastMonth() else canonical(TOP_QUESTION)
    // 이자는 적어 두지 않는다. 적금이나 대출의 금액을 이자처럼 답하지 않는다.
    if (interest.containsMatchIn(text) && about.any { it !is About.Held }) return null
    if (about.isEmpty()) {
        // 앞에서 물은 것을 이어 묻는 말. 모르는 말이 섞였으면 잇지 않는다.
        if (before != null && following.containsMatchIn(text) && before.about is About.Next) return next(before.about.skip + 1)
        if (Regex("(다음(에|번에)?|담(에|번에)?|제일\\s*(가까운|먼저)|가장\\s*(가까운|먼저))\\s*(카드\\s*)?(결제|나갈|나가는|빠지는|빠질|긁힐|긁히는)").containsMatchIn(text) && Regex("뭐|뭔|무슨|어디|누구").containsMatchIn(text) && known) return next(0)
        if (before == null || !known || key(text).length > 24) return if (ask == Ask.SPENT && everything(text) && !due.containsMatchIn(text) && Regex("얼마|전부|다\\s|총").containsMatchIn(text)) canonical(
            if (last) "지난달 얼마 썼어?" else "이번 달 지출 분류별로 보여줘") else null
        val whole = Regex("지출|소비|돈|정기|카드").containsMatchIn(text)
        if (whole && before.about !is About.Spent) return null
        val self = !pointing.containsMatchIn(text)
        val period = last || current
        about = listOf(before.about)
        if (several.containsMatchIn(text) && before.about is About.Charges && !before.about.group) {
            val services = charges(before.about.ids).map { it.service }.distinct()
            services.singleOrNull()?.takeIf { it != CUSTOM_SERVICE }?.let { id ->
                val all = mine.filter { it.service == id }
                about = listOf(About.Charges(all.map { it.id }, all.first().name))
                if (ask == null) ask = Ask.AMOUNT
            }
        }
        when {
            ask == null && !period -> return null
            // "지난달 얼마였어?"는 그 자체로 뜻이 있다. 상점을 물은 다음에만 그 상점으로 읽는다.
            period && before.about !is About.Shop && before.about !is About.Spent -> return null
            ask == null || period && ask == Ask.AMOUNT -> ask = if (before.ask == Ask.CHANGE) Ask.SPENT else before.ask
            self && ask == Ask.SPENT && before.about !is About.Shop -> return null
        }
        if (before.about is About.Next && (ask == Ask.AMOUNT || ask == Ask.WHEN)) return next(before.about.skip)
    } else {
        if (!known) return null
        if (before != null && joined.containsMatchIn(text) && before.about is About.Charges && about.all { it is About.Charges }) {
            val ids = (before.about.ids + about.flatMap { (it as About.Charges).ids }).distinct()
            about = listOf(if (ids.size == mine.size) group("정기지출") else About.Charges(ids, (listOf(before.about) + about).joinToString(", ") { it.title }))
            if (ask == null || ask == Ask.SPENT) ask = Ask.AMOUNT
        } else if (ask == null && before != null && key(text).length <= 14) ask = before.ask
    }
    val target = when {
        about.size == 1 -> about.single()
        about.all { it is About.Charges } -> About.Charges(about.flatMap { (it as About.Charges).ids }.distinct(), about.joinToString(", ") { it.title })
        else -> return null
    }
    val focus = Focus(target, ask ?: return null, last)
    val merged = about.size == 1 && before?.about != target && target is About.Charges
    val reply = when (target) {
        is About.Charges -> charges(focus, target, text, narrowed = !merged || charges(target.ids).let { items ->
            items.isNotEmpty() && items.size < mine.count { it.service == items.first().service && it.name == items.first().name } })
        is About.Plans -> plans(focus, target)
        is About.Held -> held(focus, target, text)
        is About.Shop -> shop(focus, target)
        is About.Spent -> return canonical(if (ask == Ask.CHANGE) COMPARE_QUESTION else if (last) "지난달 얼마 썼어?" else "이번 달 지출 분류별로 보여줘")?.copy(topic = Topic.Looked(focus))
        is About.Next -> return next(target.skip)
    } ?: return null
    // "제일 비싼 게 뭐야" 다음의 "그건 언제 빠져"는 방금 답한 그 항목을 가리킨다.
    if (target is About.Charges && (ask == Ask.MOST || ask == Ask.LEAST)) extreme(target, ask).singleOrNull()?.let {
        return ConversationReply(reply, topic(Focus(About.Charges(listOf(it.id), it.title), Ask.AMOUNT))) }
    return ConversationReply(reply, topic(focus))
}

private val newYear = Regex("새해(에|엔|에는|의)?\\s*")

/** 정확히 읽은 물음에 이어 "이번 달은?", "얼마짜리야"라고 물을 수 있게 무엇을 답했는지 남긴다. */
internal fun Assistant.trace(question: String, reply: Reply): Topic? {
    val text = everyday(question).lowercase()
    if (!reply.understood) return null
    if (Regex("(다음|담)(에|번에)?\\s*(결제|나갈|나가는|빠지는|빠질)").containsMatchIn(text) && samples.orEmpty().isNotEmpty()) return Topic.Looked(Focus(About.Next(0), Ask.WHEN))
    if (reply.link == AssistantLink.Compare && everything(text.replace(Regex("분류별로|종류별로|어디에|가장|제일|많이"), " "))) return Topic.Looked(Focus(About.Spent, Ask.SPENT, lastMonth.containsMatchIn(text)))
    return null
}

/** "헬스장 빼면 정기결제 얼마야", "통신비 말고 구독만". 말한 것을 빼고 더한다. */
private fun Assistant.except(text: String, before: Focus?): ConversationReply? {
    if (Regex("월급|급여|봉급").containsMatchIn(text)) return null
    val cut = without.find(text) ?: return null
    val gone = subject(cut.groupValues[1], null)?.takeIf { it.isNotEmpty() && it.all { about -> about is About.Charges && !about.group } } ?: return null
    val ids = gone.flatMap { (it as About.Charges).ids }.toSet()
    val rest = text.replaceRange(cut.range, " ")
    if (strayWords(rest, gone).isNotEmpty()) return null
    val base = subject(rest, null)?.singleOrNull() as? About.Charges ?: before?.about as? About.Charges ?: return null
    if (subject(rest, null)?.isNotEmpty() == true && !base.group) return null
    val whole = charges(base.ids).filterNot { it.included }
    val kept = whole.filterNot { it.id in ids }
    if (kept.isEmpty() || !amount.containsMatchIn(rest)) return null
    val name = gone.joinToString(", ") { it.title }
    if (kept.size == whole.size && base.group) return canonical(if (base.title == "정기지출") "이번 달 정기지출 얼마야?" else "이번 달 ${if (base.title == "구독") "구독료" else "고정비"} 얼마야?")
    val monthly = kept.all { it.every == 1 }
    return ConversationReply(Reply("$name${objectMark(name)} 빼면 ${base.title.takeIf { base.group } ?: "나머지"} " + if (monthly) "월 ${kept.sums().text()}" else "1년에 ${kept.yearText()}",
        kept.bySize().take(5).joinToString("\n") { "${it.title} · ${it.rate}" } + more(kept.size) +
            (if (whole.all { it.every == 1 }) "\n빼기 전에는 월 ${whole.sums().text()}이에요." else "") + "\n$BASIS", link(kept)),
        Topic.Looked(Focus(About.Charges(kept.map { it.id }, "나머지"), Ask.AMOUNT)))
}

/** "적금 반년 넣으면", "헬스장 석 달이면". 이자와 앞으로 오를 요금은 넣지 않는다. */
private fun Assistant.forMonths(about: About, months: Int): ConversationReply? {
    val link: AssistantLink
    val (total, lines) = when (about) {
        is About.Charges -> charges(about.ids).filterNot { it.included }.let { items ->
            if (items.isEmpty() || items.any { it.every != 1 }) return null
            link = link(items)
            items.sumByCurrency({ it.currency }, { it.amount * months }).text() to items.map { "${it.title} · ${it.rate} × ${months}번" } }
        is About.Plans -> plans.filter { it.id in about.ids }.let { items ->
            if (items.isEmpty()) return null
            link = AssistantLink.BankPlans
            won(items.sumOf { it.amount * months }) to items.map { "${it.label} · 월 ${won(it.amount)} × ${months}번" } }
        else -> return null
    }
    return ConversationReply(Reply("${about.title} ${months}개월이면 $total", lines.take(5).joinToString("\n") + more(lines.size) +
        (if (about is About.Plans) "\n이자는 넣지 않았어요." else "") + "\n$BASIS", link), Topic.Looked(Focus(about, Ask.AMOUNT)))
}

/** "예금으로 대출 갚으면 얼마 남아". 적어 둔 금액으로만 계산하고 기록은 바꾸지 않는다. */
private fun Assistant.paidOff(text: String): ConversationReply? {
    val found = Regex("^(.*?)(으로|로)\\s+(.*?)갚으면").find(text) ?: return null
    fun pick(part: String, debt: Boolean) = assets.filter { it.amount > 0 && it.kind.debt == debt }.let { all ->
        all.filter { key(it.name) in key(part) }.ifEmpty { all.filter { item -> assetWords.any { (kind, word) -> kind == item.kind && word.containsMatchIn(part) } || item.kind == AssetKind.SAVINGS && "적금" in part } } }
    val from = pick(found.groupValues[1], false)
    val debts = pick(found.groupValues[3], true)
    if (from.isEmpty() || debts.isEmpty()) return null
    val have = from.sumOf { it.amount }
    val owe = debts.sumOf { it.amount }
    return ConversationReply(Reply(if (owe > have) "갚으면 대출이 ${won(owe - have)} 남아요" else "다 갚고 ${won(have - owe)} 남아요",
        "${debts.joinToString(", ") { it.name }} ${won(owe)}에서 ${from.joinToString(", ") { it.name }} ${won(have)}을 뺐어요.\n중도상환수수료와 이자는 넣지 않았어요. 갚기 전에 금융사에서 확인하세요. 기록은 바꾸지 않았어요.", AssistantLink.Assets), null)
}

/** "22일에 뭐로 돈 나갔지", "어제 뭐 샀지". 그날 저장한 결제 알림만 답한다. */
private fun Assistant.paidOn(text: String): ConversationReply? {
    if (!spent.containsMatchIn(text) || between.containsMatchIn(text)) return null
    val month = monthNumber.find(text)?.groupValues?.get(1)?.toInt()
    val said = dayNumber.find(text)?.groupValues?.get(1)?.toInt()
    val date = when {
        "그저께" in text || "그제" in text -> now.minusDays(2)
        "어제" in text -> now.minusDays(1)
        "오늘" in text -> now
        said == null || said !in 1..31 -> return null
        else -> {
            val base = if (month != null) YearMonth.of(if (month > now.monthValue) now.year - 1 else now.year, month) else if (lastMonth.containsMatchIn(text)) YearMonth.from(now).minusMonths(1) else YearMonth.from(now)
            if (said > base.lengthOfMonth()) return null
            base.atDay(said)
        }
    }
    if (date > now || subject(text, null)?.isEmpty() != true || strayWords(text.replace(Regex("그저께|그제|어제|오늘"), " "), emptyList()).isNotEmpty()) return null
    notReady()?.let { return ConversationReply(it, null) }
    val items = receipts.filter { it.day == date.toEpochDay() }
    val label = "${date.monthValue}월 ${date.dayOfMonth}일"
    if (items.isEmpty()) return ConversationReply(Reply("$label 결제 알림이 없어요", "알림이 오지 않은 결제는 알 수 없어요. 카드 명세서에서 확인해 주세요.", AssistantLink.Compare, usesDetection = true), null)
    return ConversationReply(Reply("$label 결제 ${items.sumByCurrency({ it.currency }, { it.amount }).text()}",
        items.take(8).joinToString("\n") { "${shopBrand(it.displayMerchant)} · ${it.currency.format(it.amount)}" } + more(items.size, 8) + "\n$RECEIPTS", AssistantLink.Compare, usesDetection = true), null)
}

private fun Assistant.topLastMonth(): ConversationReply? {
    notReady()?.let { return ConversationReply(it, null) }
    val report = SpendingReport(receipts, samples.orEmpty(), now)
    val places = report.previous.places()
    val month = report.previous.from.monthValue
    if (places.isEmpty()) return ConversationReply(Reply("지난달 결제 알림이 없어요", "알림이 오지 않은 결제는 알 수 없어요. 카드 명세서에서 확인해 주세요.", AssistantLink.Compare), null)
    return ConversationReply(Reply("${month}월에는 ${places.first().name}에 가장 많이 썼어요",
        places.take(5).joinToString("\n") { "${it.name} · ${it.currency.format(it.amount)}(${it.count}건)" } + more(places.size) + "\n" +
            (if (report.partial) "저장된 알림은 ${date(report.since!!.toEpochDay())}부터 있어요.\n" else "") + RECEIPTS, AssistantLink.Compare), Topic.Looked(Focus(About.Spent, Ask.SPENT, last = true)))
}

/** "11월 12월 더하면". 지난달과 이번 달에 저장한 결제 알림을 더한다. */
private fun Assistant.bothMonths(about: About): ConversationReply? {
    val first = (about as? About.Charges)?.let { charges(it.ids).firstOrNull() }
    val match: (io.github.xkg4real.leap.automation.Payment) -> Boolean = when {
        about is About.Shop -> { payment -> payment.merchantId == "shop" && shopBrand(payment.displayMerchant) == about.title }
        about is About.Spent -> { _ -> true }
        first != null && !about.group && first.service != CUSTOM_SERVICE -> { payment -> payment.merchantId == first.service }
        else -> return null
    }
    notReady()?.let { return ConversationReply(it, null) }
    val report = SpendingReport(receipts, samples.orEmpty(), now)
    val parts = listOf(report.previous.where(match), report.current.where(match))
    if (parts.all { it.count == 0 }) return ConversationReply(Reply("${about.title} 결제 알림이 없어요", "이번 달과 지난달에 저장된 알림이 없어요. $RECEIPTS", AssistantLink.Compare), null)
    val total = parts.flatMap { it.places() }.sumByCurrency({ it.currency }, { it.amount }).text()
    return ConversationReply(Reply("${about.title} 두 달 합계 $total", parts.joinToString("\n") { "${it.from.monthValue}월 ${it.sums.text()}(${it.count}건)" } + "\n$RECEIPTS", AssistantLink.Compare),
        Topic.Looked(Focus(about, Ask.SPENT)))
}

/** 이미 정확하게 답하는 질문으로 바꿔 답한다. */
private fun Assistant.canonical(question: String): ConversationReply? = respond(question, null, reading = true)
    .takeIf { it.reply.understood }?.let { it.copy(reply = it.reply.copy(readAs = question)) }

/** 물은 말 그대로면 어떻게 읽었는지 다시 보여 줄 것이 없다. */
internal fun ConversationReply.unlessSame(asked: String) =
    if (reply.readAs == null || IntentModel.compactQuery(reply.readAs) != IntentModel.compactQuery(asked)) this else copy(reply = reply.copy(readAs = null))

/** 이름이 될 수 있는데 기록에 없는 낱말. 하나라도 있으면 그것을 물었을 수 있다. */
private fun Assistant.strayWords(text: String, about: List<About>): List<String> {
    if (otherFigure.containsMatchIn(text)) return listOf("?")
    val names = samples.orEmpty().flatMap { listOf(it.name, it.label) } + plans.map { it.label } + assets.map { it.name } + about.filterNot { it is About.Charges && it.group }.map { it.title } +
        IntentModel.serviceAliases.values.flatten() + fixedBills.keys
    var rest = " $text "
    for (name in names.filter { it.length >= 2 }.map { it.lowercase() }.distinct().sortedByDescending { it.length }) rest = rest.replace(name, " ")
    for (pattern in cues) rest = pattern.replace(rest, " ")
    // 등록된 상점을 물었으면 무엇을 샀는지는 답을 바꾸지 않는다.
    if (about.any { it is About.Shop }) rest = rest.replace(Regex("(커피|음료|간식|물건|배달|밥|책|장|빵|옷)\\s*(값|비)?(으로|로|을|를|은|는)?|(사|먹|마)\\s*(마신|먹은|신|온|산)"), " ")
    return rest.split(Regex("[^\\p{L}\\p{Nd}]+")).filter { it.length >= 2 && strange(it) && !harmless.containsMatchIn(it) }
}

/** 쓴 돈 전체를 물었는지. "내과"처럼 모르는 말이 하나라도 있으면 그곳에 쓴 돈을 물은 것이다. */
private fun everything(text: String) = listOf(lastMonth, thisMonth, monthNumber, spent).fold(text) { rest, pattern -> Regex("(?:${pattern.pattern})(은|는|에|엔|에는|에만|어|지|냐|니|나|더라|는지|는데|던가|었지|었더라|었어|었나|었냐|었니)*").replace(rest, " ") }
    .split(Regex("[^\\p{L}\\p{Nd}]+")).filter { it.isNotEmpty() }.all(ordinary::matches)
private val ordinary = Regex("(나|난|내|내가|나는|제가|저|우리|총|총지출(이|은)?|들어서|궁금하구나|다|전부|모두|통틀어|합쳐서?|합계|합해서|다해서|(말해|불러|얘기해|정리해|알려|보여)(줘|주세요|줄래|봐)?요?|얼마나?|얼마(야|지|임|큼|였어|였지|예요|에요)|얼만큼|돈|돈을|돈이|카드|카드로|지출|지출은|지출이|소비|도?대체|벌써|지금까지|현재까지|여태|좀|거의|대충|대략|알려줘|보여줘|요|궁금해|그럼|근데|아니|진짜|한|거|게|거야|거지|걸까)")

private val cues = listOf(thisWeek, nextWeek, nextMonth, lastMonth, thisMonth, monthNumber, dayNumber, nearDay) +
    // "긁었어"의 "었어"나 "구독료만"의 "료만"이 모르는 말로 남지 않게 뒤에 붙은 글자까지 지운다.
    (listOf(rank, most, least, year, count, several, joined, owned, net, due, spent, change, mature, checked, oneLeft, interest, cue("구독(료|비)?|멤버십")) +
        groups.map { it.second } + planWords.map { it.second } + assetWords.map { it.second }).map { Regex("(?:${it.pattern})[가-힣]*") }
// 대상을 바꾸지 않는 말.
private val harmless = Regex("^(말이|쌓|말인|합산|들어|어느|정도|였드라|먼저|앞으로|긁힐|긁히|대봐|대줘|꼽|골라|드는|들이|쏟|투입|순서|줄|세워|정렬|걸어|가짓|원래|첫|처음|가까운|얼마치|몇|으로|로|에서|에는|에|까지|이면|이나|이랑|하고|씩|마다|부터|보다|만|않|했던|했|빼|거(니|야|지|냐)|그거|그걸|그것|그건|그게|이거|이걸|이건|둘이|하려|해야|때|은행|통장|카드|계좌|묶어|넣어|들어|맡겨|잡혀|돼|되|된|결제|나가|나갈|나감|빠지|빠져|내야|내는|내고|쓰고|쓰는|보고|듣고|두|한|세|둘|셋|개|하나|그중|거기|걔|그놈|놈|녀석|덩어리|비싼|비싸|싼|저렴|부담|" +
    "까먹|기억|헷갈|가물|궁금|알고|싶|불러|읊|쭉|싹|몽땅|죄다|죽|대충|얼만|얼마|총|합|더|계산|환산|따지|치면|남기|끊|해지|없애|굳|절약|아끼|아낄|아껴|이득|줄어|금액|총액|합계|액수|요금|구독료|이용료|월정액|" +
    "프리미엄|플러스|요금제|멤버십|잘|안|못|가지|자주|거의|별로|맨날|요새|요즘|진짜|대체|도대체|아니|근데|그런데|그럼|있잖|혹시|저기|제|내|나|우리|이제|아직|벌써|이미|당장|올|갈|한달|매달|매월|다달|달마다|꼬박|" +
    "정해|적어|적혀|적은|등록|기록|저장|설정|되어|돌아|다음|담|제일|가장|젤|뭐|뭔|뭘|무슨|어떤|어디|왜|좀|주세|주라|줘|줄래|부탁|요$|말해|말씀|갖다|바치|꼴아|내역|목록|리스트|있|없|봐|보여|알려|결제일|날|며칠|언제|받|들어오|입금|이체|넣|붓|부으|부어|모)")

/** 말에 나온 대상. 등록하지 않은 서비스를 물었으면 null이고 원래 답이 안내한다. */
private fun Assistant.subject(text: String, before: Focus?): List<About>? {
    val mine = samples.orEmpty()
    val key = key(text)
    val found = mutableListOf<About>()
    fun pick(items: List<SampleCharge>, name: String): About.Charges {
        val labelled = items.filter { it.label.length >= 2 && key(it.label) in key }.ifEmpty { items }
        return About.Charges(labelled.map { it.id }, labelled.singleOrNull()?.title ?: name)
    }
    for (id in dictation.servicesIn(text)) {
        val items = mine.filter { it.service == id }
        if (items.isEmpty()) return null
        found += pick(items, items.first().name)
    }
    for ((bill, id) in fixedBills) if (bill in key && names.mentioned(key).names.none { bill in it }) {
        val items = mine.filter { it.fixed && (it.name == bill || it.service == id) }
        if (items.isEmpty()) return null
        found += pick(items, bill)
    }
    for (name in names.mentioned(key).names) found += pick(mine.filter { it.service == CUSTOM_SERVICE && it.name == name }, name)
    if (found.isEmpty() && before?.about is About.Charges) {
        // "회사꺼는?"은 앞에서 물은 서비스의 다른 계정이다.
        val services = charges(before.about.ids).map { it.service to it.name }.distinct()
        mine.filter { (it.service to it.name) in services && it.label.length >= 2 && key(it.label) in key }.takeIf { it.isNotEmpty() && !before.about.group }
            ?.let { found += About.Charges(it.map { item -> item.id }, it.singleOrNull()?.title ?: it.first().name) }
    }
    val plan = plans.filter { key(it.label).length >= 2 && key(it.label) in key }.let { all -> all.filter { a -> all.none { it !== a && key(a.label) in key(it.label) && it.label != a.label } } }
    val asset = assets.filter { it.amount > 0 && key(it.name).length >= 2 && key(it.name) in key }
    if (asset.isNotEmpty() && plan.none { key(it.label).length > asset.maxOf { item -> key(item.name).length } }) found += About.Held(asset.map { it.name }, asset.joinToString(", ") { it.name })
    else if (plan.isNotEmpty()) found += About.Plans(plan.map { it.id }, plan.joinToString(", ") { it.label })
    else {
        for ((kind, word) in planWords) if (word.containsMatchIn(text)) {
            val held = assets.filter { it.amount > 0 && (kind == BankKind.SAVINGS && it.kind == AssetKind.SAVINGS || kind == BankKind.CMA && it.kind == AssetKind.CMA) }
            val label = word.find(text)!!.value
            if (held.isNotEmpty() && (mature.containsMatchIn(text) || plans.none { it.kind == kind })) found += About.Held(held.map { it.name }, label)
            else if (mature.containsMatchIn(text)) found += About.Held(emptyList(), label)
            else found += About.Plans(plans.filter { it.kind == kind }.map { it.id }, plans.singleOrNull { it.kind == kind }?.label ?: label)
        }
        if (Regex("(대출|빚|부채)\\S*\\s*(을|를)?\\s*(빼면|갚고\\s*나면|제하면)").containsMatchIn(text)) found += About.Held(assets.filter { it.amount > 0 }.map { it.name }, NET)
        else if (owned.containsMatchIn(text)) found += About.Held(assets.filter { it.amount > 0 && !it.kind.debt }.map { it.name }, "모아 둔 돈")
        else if (net.containsMatchIn(text)) found += About.Held(assets.filter { it.amount > 0 }.map { it.name }, NET)
        else for ((kind, word) in assetWords) if (word.containsMatchIn(text)) found += About.Held(assets.filter { it.amount > 0 && it.kind == kind }.map { it.name }, kind.label)
    }
    val shops = receipts.filter { it.merchantId == "shop" }.map { shopBrand(it.displayMerchant) }.distinct().filter { shop ->
        Regex(Regex.escape(shop.lowercase()) + "(에서|에다|에|은|는|이|가|을|를|도|랑|이랑|한테|으로|로|만|꺼|거)?(?=[\\s?!.,]|$|얼마|이번|저번|지난|요번|몇)").containsMatchIn(text) }
    if (found.isEmpty()) shops.forEach { found += About.Shop(it) }
    if (found.isEmpty()) groups.filter { it.second.containsMatchIn(text) }.let { hit ->
        if (hit.isNotEmpty() && mine.isEmpty()) return null
        when {
            hit.isEmpty() -> Unit
            hit.size == 1 -> found += group(hit.single().first)
            hit.any { it.first == "고정비" } && hit.any { it.first == "구독" } -> found += group("정기지출")
            else -> found += group(hit.first().first)
        }
    }
    return found
}

private const val NET = "순자산"

// ---- 등록한 정기지출 ----

private fun SampleCharge.schedule() = when {
    included -> "다른 요금에 포함"
    every == 1 -> if (day == 31) "매월 말일" else "매월 ${day}일"
    next == null -> "${every}개월마다"
    else -> LocalDate.ofEpochDay(next).let { if (every == 12) "매년 ${it.monthValue}월 ${it.dayOfMonth}일" else "${every}개월마다 · 다음 ${it.monthValue}월 ${it.dayOfMonth}일" }
}

/** 그 달에 결제되는 날. 나가지 않는 달이면 null이다. */
private fun Assistant.dueIn(item: SampleCharge, month: YearMonth): LocalDate? {
    if (item.included) return null
    val next = item.next?.let(LocalDate::ofEpochDay)
    if (item.every == 1) {
        val date = month.atDay(minOf(maxOf(item.day, next?.dayOfMonth ?: 0), month.lengthOfMonth()))
        return date.takeUnless { item.trial && next != null && it < next }
    }
    var date = next ?: return null
    while (YearMonth.from(date) < month) date = date.plusMonths(item.every.toLong())
    return date.takeIf { YearMonth.from(it) == month }
}

private fun Assistant.comingUp(item: SampleCharge): LocalDate? = item.next?.let(LocalDate::ofEpochDay)?.takeIf { it >= now }
    ?: generateSequence(YearMonth.from(now)) { it.plusMonths(1) }.take(13).mapNotNull { dueIn(item, it) }.firstOrNull { it >= now }

private fun short(date: LocalDate, now: LocalDate) = (if (date.year != now.year) "${date.year}년 " else "") + "${date.monthValue}월 ${date.dayOfMonth}일"
private const val BASIS = "직접 등록한 일정 기준이에요."

private fun link(items: List<SampleCharge>) = when {
    items.all { it.fixed } -> AssistantLink.Fixed
    items.none { it.fixed } -> AssistantLink.Subscriptions
    else -> AssistantLink.Monthly
}

private fun List<SampleCharge>.yearText() = sumByCurrency({ it.currency }, { it.yearly }).text()
private fun more(size: Int, shown: Int = 5) = if (size > shown) "\n외 ${size - shown}건" else ""

private fun Assistant.charges(focus: Focus, about: About.Charges, text: String, narrowed: Boolean): Reply? {
    val items = charges(about.ids).takeIf { it.isNotEmpty() } ?: return null
    val paid = items.filterNot { it.included }
    val single = items.singleOrNull()
    fun rates(list: List<SampleCharge>) = list.bySize().let { sorted -> sorted.take(5).joinToString("\n") { "${it.title} · ${if (it.included) "다른 요금에 포함" else it.rate}" } + more(sorted.size) }
    return when (focus.ask) {
        Ask.YEAR -> if (paid.isEmpty()) null else Reply("${about.title}${if (items.size > 1) " 합계" else ""} 1년이면 ${paid.yearText()}",
            (if (single != null) if (single.every == 1) "월 ${single.price} × 12번이에요." else "${single.rate}이에요." else rates(paid)) +
                "\n등록한 요금이 그대로일 때예요. 실제 결제액과 다를 수 있어요.", link(items))
        Ask.SAVE -> saving(about, paid, text)
        Ask.COUNT -> Reply(if (about.title == "구독") "등록한 구독은 ${items.size}개예요" else "등록한 ${about.title}${topicMark(about.title)} ${items.size}건이에요", rates(items) + "\n$BASIS", link(items))
        Ask.RANK -> if (paid.size < 2) null else Reply("${about.title} ${paid.size}건 · 큰 금액부터", rates(paid) + "\n$BASIS", link(items))
        Ask.MOST, Ask.LEAST -> {
            if (paid.size < 2 && !about.group || paid.isEmpty() || focus.ask == Ask.MOST && Regex("(쓴|썼|긁은)\\s*(데|곳)|어디").containsMatchIn(text)) return null
            val same = paid.filter { it.currency == Currency.KRW }.ifEmpty { paid }
            val top = extreme(about, focus.ask)
            val rest = (if (focus.ask == Ask.MOST) same.sortedByDescending { it.yearly } else same.sortedBy { it.yearly }).drop(top.size)
            Reply("${about.title} 가운데 가장 ${if (focus.ask == Ask.MOST) "큰" else "작은"} 금액은 ${top.joinToString(", ") { it.title }} ${top.first().rate}",
                (if (rest.isEmpty()) "" else "그다음은\n" + rest.take(3).joinToString("\n") { "${it.title} · ${it.rate}" } + "\n") +
                    (if (paid.size > same.size) "외화 결제 ${paid.size - same.size}건은 환산하지 않아 견주지 않았어요.\n" else "") + BASIS, link(items))
        }
        Ask.WHEN -> when {
            about.group -> null
            single != null -> if (single.included) null else Reply("${single.title} 결제일 · ${single.schedule()}",
                (if (single.trial) "무료 체험 중이에요. " else "") + (comingUp(single)?.let { "다음 결제는 ${short(it, now)} ${single.price}이에요.\n" } ?: "예정된 결제가 없어요.\n") + BASIS, link(items))
            else -> Reply("${about.title} 결제일", items.sortedBy { comingUp(it)?.toEpochDay() ?: Long.MAX_VALUE }.joinToString("\n") { item ->
                "${item.title} · ${item.schedule()}" + (comingUp(item)?.let { " · 다음 ${short(it, now)} ${item.price}" } ?: "") } + "\n$BASIS", link(items))
        }
        Ask.SPENT, Ask.CHANGE -> spentOn(focus, about, items)
        Ask.AMOUNT -> when {
            about.group -> canonical(if (about.title == "정기지출") "이번 달 정기지출 얼마야?" else "이번 달 ${if (about.title == "구독") "구독료" else "고정비"} 얼마야?")?.reply
            single != null && !narrowed -> canonical("${single.name} 얼마야?")?.reply?.copy(readAs = null)
            single != null -> if (single.included) null else Reply("${single.title} ${single.rate}", listOfNotNull(single.schedule().takeIf { single.every == 1 }, comingUp(single)?.let { "다음 결제 ${short(it, now)}" }).joinToString(" · ") + "\n$BASIS", link(items))
            paid.isEmpty() -> null
            !narrowed -> canonical("${items.first().name} 얼마야?")?.reply?.copy(readAs = null)
            else -> Reply(if (paid.all { it.every == 1 }) "${about.title} 합계 월 ${paid.sums().text()}" else "${about.title} 합계 1년에 ${paid.yearText()}", rates(items) + "\n$BASIS", link(items))
        }
        Ask.CHECKED, Ask.MATURITY -> null
    }
}

/** 가장 크거나 작은 항목. 금액이 같으면 여럿이다. 외화는 환산하지 않아 견주지 않는다. */
private fun Assistant.extreme(about: About.Charges, ask: Ask): List<SampleCharge> {
    val paid = charges(about.ids).filterNot { it.included }
    val same = paid.filter { it.currency == Currency.KRW }.ifEmpty { paid }
    val value = (if (ask == Ask.MOST) same.maxOfOrNull { it.yearly } else same.minOfOrNull { it.yearly }) ?: return emptyList()
    return same.filter { it.yearly == value }
}

private fun topicMark(name: String) = if (name.last().hasFinal()) "은" else "는"

private fun saving(about: About.Charges, paid: List<SampleCharge>, text: String): Reply? {
    if (paid.isEmpty()) return null
    val fee = "환불과 위약금은 넣지 않았어요. 해지는 결제처에서 직접 신청해야 해요."
    val guide = paid.map { it.service }.distinct().singleOrNull()?.takeIf { it in IntentModel.serviceAliases }?.let { AssistantLink.Guide(it) } ?: link(paid)
    if (oneLeft.containsMatchIn(text) && paid.size > 1) {
        val lines = paid.map { keep -> keep to (paid - keep) }
        val equal = lines.map { it.second.yearText() }.distinct().size == 1
        return Reply(if (equal && paid.all { it.every == 1 }) "하나만 남기면 한 달에 ${lines.first().second.sums().text()} 줄어요" else "무엇을 남기는지에 따라 달라요",
            lines.joinToString("\n") { (keep, gone) -> "${keep.title}${objectMark(keep.title)} 남기면 1년에 ${gone.yearText()} 줄어요" } + "\n$fee", guide)
    }
    val monthly = paid.all { it.every == 1 }
    return Reply("${about.title}${objectMark(about.title)} 해지하면 " + if (monthly) "한 달에 ${paid.sums().text()} 줄어요" else "1년에 ${paid.yearText()} 줄어요",
        (if (paid.size > 1) paid.joinToString("\n", postfix = "\n") { "${it.title} · ${it.rate}" } else "") + (if (monthly) "1년이면 ${paid.yearText()}이에요.\n" else "") + fee, guide)
}

private fun objectMark(name: String) = if (name.last().hasFinal()) "을" else "를"

/** 가까운 결제부터 하나씩. */
private fun Assistant.next(skip: Int): ConversationReply? {
    val coming = samples.orEmpty().filterNot { it.included }.mapNotNull { item -> comingUp(item)?.let { it to item } }.sortedBy { it.first }
    val (date, item) = coming.getOrNull(skip) ?: return if (skip == 0) null else ConversationReply(Reply("그다음으로 등록한 결제가 없어요",
        "정기지출마다 다음 결제일을 한 번씩만 알려드려요.\n$BASIS", AssistantLink.Monthly), null)
    val after = coming.drop(skip + 1).take(2)
    return ConversationReply(Reply("${if (skip == 0) "다음 결제는" else "그다음 결제는"} ${short(date, now)} ${item.title} ${item.price}",
        (if (after.isEmpty()) "" else "그 뒤로 " + after.joinToString(", ") { "${short(it.first, now)} ${it.second.title}" } + " 결제가 있어요.\n") + BASIS, AssistantLink.Monthly),
        Topic.Looked(Focus(About.Next(skip), Ask.WHEN)))
}

/** 정해진 날이나 앞으로 올 달에 나갈 돈. [only]가 없으면 등록한 정기지출과 입출금 일정을 모두 본다. */
private fun Assistant.calendar(ahead: YearMonth?, day: Int?, near: String?, only: About.Charges?): ConversationReply? {
    val mine = if (only == null) samples.orEmpty() else charges(only.ids)
    val today = near?.let { now.plusDays(when (it) { "내일" -> 1L; "모레" -> 2L; else -> 0L }) }
    val month = ahead ?: YearMonth.from(today ?: now)
    val wanted = today?.dayOfMonth ?: day
    val dates = mine.mapNotNull { item -> dueIn(item, month)?.let { it to item } }.filter { wanted == null || it.first.dayOfMonth == minOf(wanted, month.lengthOfMonth()) }.sortedBy { it.first }
    val moves = if (only != null || wanted == null) emptyList() else plans.filter { it.day == wanted }
    val label = near ?: (if (ahead == null) "" else "${month.monthValue}월") + (if (wanted == null) "" else (if (ahead == null) "매월 " else " ") + "${wanted}일")
    val what = only?.title ?: "정기지출"
    if (dates.isEmpty() && moves.isEmpty()) {
        if (samples.orEmpty().isEmpty()) return null
        val coming = samples.orEmpty().mapNotNull { item -> comingUp(item)?.let { it to item } }.minByOrNull { it.first }
        return ConversationReply(Reply("$label ${if (only == null) "나갈 결제가" else "$what 결제가"} 없어요",
            (coming?.let { "가장 가까운 결제는 ${short(it.first, now)} ${it.second.title} ${it.second.price}이에요.\n" } ?: "") + BASIS, AssistantLink.Monthly), null)
    }
    val lines = dates.map { (date, item) -> "${date.dayOfMonth}일  ${item.title} · ${item.price}" } + moves.map { "${it.day}일  ${it.label} · ${won(it.amount)}" }
    val total = dates.map { it.second }.sums().text()
    return ConversationReply(Reply(if (dates.isEmpty()) "$label 일정 ${moves.size}건" else "$label $what 예정 $total",
        lines.take(8).joinToString("\n") + more(lines.size, 8) + "\n$BASIS", if (dates.isEmpty()) AssistantLink.BankPlans else AssistantLink.Monthly), null)
}

/** 한 주처럼 짧은 기간에 나갈 돈과 입출금 일정. */
private fun Assistant.agenda(label: String, from: LocalDate, to: LocalDate, only: List<String>?): ConversationReply? {
    val months = listOf(YearMonth.from(from), YearMonth.from(to)).distinct()
    val mine = samples.orEmpty().filter { only == null || it.id in only }
    val dates = months.flatMap { month -> mine.mapNotNull { item -> dueIn(item, month)?.let { it to item } } }.filter { it.first in from..to }.sortedBy { it.first }
    val moves = if (only != null) emptyList() else months.flatMap { month -> plans.map { month.atDay(minOf(it.day, month.lengthOfMonth())) to it } }.filter { it.first in from..to }.sortedBy { it.first }
    if (samples.orEmpty().isEmpty() && moves.isEmpty()) return null
    val span = "${from.monthValue}월 ${from.dayOfMonth}일~${to.monthValue}월 ${to.dayOfMonth}일"
    val coming = if (dates.isNotEmpty()) null else mine.mapNotNull { item -> comingUp(item)?.takeIf { it > to }?.let { it to item } }.minByOrNull { it.first }
    val lines = (dates.map { (date, item) -> date to "${date.monthValue}월 ${date.dayOfMonth}일  ${item.title} · ${item.price}" } + moves.map { (date, plan) -> date to "${date.monthValue}월 ${date.dayOfMonth}일  ${plan.label} · ${won(plan.amount)}" })
        .sortedBy { it.first }.map { it.second }
    return ConversationReply(Reply(if (dates.isEmpty()) "$label 나갈 결제가 없어요" else "$label 나갈 결제 ${dates.map { it.second }.sums().text()}",
        "$span\n" + lines.take(8).joinToString("") { "$it\n" } + (coming?.let { "가장 가까운 결제는 ${short(it.first, now)} ${it.second.title} ${it.second.price}이에요.\n" } ?: "") + BASIS, AssistantLink.Monthly), null)
}

// ---- 결제 알림 ----

private fun Assistant.notReady(): Reply? = when (access) {
    DetectionAccess.LOADING -> Reply("알림을 확인하고 있어요", "잠시 뒤 다시 물어보세요.", usesDetection = true)
    DetectionAccess.FAILED -> Reply("감지 기록을 읽지 못했어요", "다시 읽어 주세요.", AssistantLink.RetryDetection)
    DetectionAccess.NONE -> access.settingsPrompt()
    else -> null
}

private const val RECEIPTS = "저장한 결제 알림만 더하고 취소는 뺐어요. 실제 청구액은 명세서에서 확인해 주세요."

private fun Assistant.shop(focus: Focus, about: About.Shop): Reply? {
    if (focus.ask !in setOf(Ask.SPENT, Ask.CHANGE, Ask.AMOUNT, Ask.COUNT)) return null
    return spentAt(focus, about.title) { payment -> payment.merchantId == "shop" && shopBrand(payment.displayMerchant) == about.title }
}

private fun Assistant.spentOn(focus: Focus, about: About.Charges, items: List<SampleCharge>): Reply? {
    val first = items.first()
    if (about.group || items.any { it.service != first.service || it.name != first.name }) return null
    if (receipts.isEmpty()) return null
    return spentAt(focus, first.name) { payment -> if (first.service == CUSTOM_SERVICE) io.github.xkg4real.leap.automation.sameShop(first.merchant.ifEmpty { first.name }, payment.shop) else payment.merchantId == first.service }
        ?.let { reply -> if (reply.understood) reply else null }
}

private fun Assistant.spentAt(focus: Focus, name: String, match: (io.github.xkg4real.leap.automation.Payment) -> Boolean): Reply? {
    notReady()?.let { return it }
    val report = SpendingReport(receipts, samples.orEmpty(), now)
    val current = report.current.where(match)
    val full = report.previous.where(match)
    val same = report.same.where(match)
    val stopped = access.stopped?.let { "$it. 이전에 저장한 알림만 더했어요.\n" }.orEmpty()
    val since = if (report.partial) "저장된 알림은 ${date(report.since!!.toEpochDay())}부터 있어요.\n" else ""
    fun line(period: SpendPeriod) = "${period.label} ${period.sums.text()}(${period.count}건)"
    if (focus.ask == Ask.CHANGE) {
        if (current.count == 0 && full.count == 0) return Reply("$name 결제 알림이 없어요", "${stopped}이번 달과 지난달에 저장된 알림이 없어요. $RECEIPTS", AssistantLink.Compare)
        if (!report.comparable) return Reply("지난달 같은 기간의 기록이 없어 비교할 수 없어요", "$stopped${line(current)}\n$since$RECEIPTS", AssistantLink.Compare)
        return Reply("$name 지난달 같은 기간보다 ${changeText(current.sums, same.sums)}".replace("보다 같아요", "과 같아요"),
            "$stopped${line(current)}\n${line(same)}\n" + (if (full.count > same.count) "${full.from.monthValue}월 한 달 전체는 ${full.sums.text()}이에요.\n" else "") + since + RECEIPTS, AssistantLink.Compare)
    }
    val period = if (focus.last) full else current
    val label = "${period.from.monthValue}월 $name"
    if (period.count == 0) return Reply("$label 결제 알림이 없어요",
        stopped + (if (focus.last) since else if (full.count > 0) "지난달에는 ${full.sums.text()}(${full.count}건) 결제했어요.\n" else "") + "알림이 오지 않은 결제는 알 수 없어요. 명세서에서 확인해 주세요.", AssistantLink.Compare)
    return Reply("$label 결제 ${period.sums.text()}", "$stopped${period.count}건 · ${if (focus.last) "한 달 전체" else period.label}\n" +
        period.dates().joinToString("\n", postfix = "\n") + (if (focus.last) since else "") + RECEIPTS, AssistantLink.Compare)
}

// ---- 입출금 일정과 자산 ----

private fun Assistant.plans(focus: Focus, about: About.Plans): Reply? {
    val items = plans.filter { it.id in about.ids }
    val kind = BankTopic.entries.firstOrNull { topic -> about.title.lowercase().let { it.contains(topic.title.substringBefore(" ").lowercase()) } }
    if (items.isEmpty()) return if (focus.ask in setOf(Ask.AMOUNT, Ask.WHEN, Ask.YEAR, Ask.CHECKED, Ask.SPENT, Ask.COUNT)) kind?.let { bankReply(key(it.prompt), now, plans) } else null
    fun days(plan: BankPlan) = if (plan.day == 31) "매월 말일" else "매월 ${plan.day}일"
    fun isChecked(plan: BankPlan) = plan.checkedMonth == YearMonth.from(now).toString()
    val basis = "등록한 월별 일정이에요. 실제 입출금은 은행에서 확인해 주세요."
    val single = items.singleOrNull()
    return when (focus.ask) {
        Ask.YEAR -> {
            val total = items.sumOf { it.amount * 12 }
            Reply("${about.title} 1년이면 ${won(total)}", items.joinToString("\n") { "${it.label} · 월 ${won(it.amount)} × 12번" } +
                (if (items.any { it.kind != BankKind.SALARY }) "\n이자는 넣지 않았어요." else "") + "\n$basis", AssistantLink.BankPlans)
        }
        Ask.WHEN, Ask.AMOUNT -> if (single == null) Reply("${about.title} 일정 ${items.size}건 · 월 ${won(items.sumOf { it.amount })}",
            items.sortedBy { it.day }.joinToString("\n") { "${it.label} · ${days(it)} · ${won(it.amount)}" } + "\n$basis", AssistantLink.BankPlans)
        else Reply(if (focus.ask == Ask.WHEN) "${single.label} · ${days(single)}" else "${single.label} 월 ${won(single.amount)}",
            (if (focus.ask == Ask.WHEN) won(single.amount) else days(single)) + " · " + (if (isChecked(single)) "이번 달은 확인했다고 적었어요." else "이번 달은 아직 확인하지 않았어요.") + "\n$basis", AssistantLink.BankPlans)
        Ask.CHECKED, Ask.SPENT -> {
            if (focus.last) return null
            val open = items.filterNot(::isChecked)
            Reply(if (open.isEmpty()) "이번 달 ${about.title} 확인했다고 적혀 있어요" else "이번 달 ${open.joinToString(", ") { it.label }} 아직 확인하지 않았어요",
                items.joinToString("\n") { "${it.label} · ${it.day.coerceAtMost(now.lengthOfMonth())}일 · ${won(it.amount)}" } +
                    (if (open.isEmpty()) "" else "\n은행 앱에서 확인했다면 ‘${open.first().label} ${if (open.first().kind == BankKind.SALARY) "들어왔어" else "넣었어"}’라고 말해 주세요.") + "\n계좌 내역은 읽지 않아요.", AssistantLink.BankPlans)
        }
        else -> null
    }
}

private fun Assistant.held(focus: Focus, about: About.Held, text: String): Reply? {
    val items = assets.filter { it.name in about.names && it.amount > 0 }
    if (interest.containsMatchIn(text) && about.names.none { interest.containsMatchIn(it) }) return Reply("이자는 계산하지 않아요",
        (if (items.isEmpty()) "" else items.take(3).joinToString("\n") { "${it.name} · 적어 둔 금액 ${won(it.amount)}" } + "\n") + "금리와 세금에 따라 달라져요. 받을 금액이나 낼 이자는 금융사 앱에서 확인해 주세요.", AssistantLink.Assets)
    if (focus.ask == Ask.MATURITY || focus.ask == Ask.WHEN) return maturityReply(items, today, if (about.title == NET) "" else about.title)
    if (focus.ask == Ask.CHANGE) return assetReply(key(ASSET_CHANGE_QUESTION), assets, now)
    if (focus.ask !in setOf(Ask.AMOUNT, Ask.SPENT)) return null
    if (about.title == NET) return assetReply(key(ASSET_QUESTION), assets, now)
    if (items.isEmpty()) return Reply("기록한 ${about.title} 금액이 없어요",
        "‘예금 500만원 있어’처럼 말해 주면 적어 드려요. 계좌 잔액은 자동으로 읽지 않아요.", AssistantLink.Assets)
    return heldReply(about.title, items, today)
}

// ---- 계산해 보는 말 ----

/** 월급에서 나갈 돈을 뺀 나머지. 적금을 말했거나 "다 빼면"이라고 하면 저축까지 뺀다. */
private fun Assistant.remainder(text: String): ConversationReply? {
    if (!Regex("월급|급여|나갈|정기|적금|고정비|구독|지출|결제|여윳돈|여유\\s*돈|남는\\s*돈|저축|다\\s|돈").containsMatchIn(text)) return null
    val all = Regex("적금|저축|청약|cma|다\\s*(빼|나가|내|제)|전부|모두|싹|여윳돈|여유\\s*돈|남는\\s*돈|돈\\s*(이|은)?\\s*(얼마나?|좀)?\\s*남").containsMatchIn(text)
    return canonical(if (all) PLAN_QUESTION else if (Regex("고정비").containsMatchIn(text) && !Regex("구독|정기").containsMatchIn(text)) "월급에서 고정비 빼면 얼마 남아?" else PAY_QUESTION)
}

/** "17,000원짜리로 바꾸면", "매달 100만원씩 넣으면 1년에"처럼 금액을 가정한 말. 기록은 바꾸지 않는다. */
private fun Assistant.supposed(text: String, money: Money): ConversationReply? {
    val rest = text.blank(listOf(money.range))
    if (Regex("코인|주식|종목|펀드|투자|비트|수익|이율|금리|벌까|벌어").containsMatchIn(rest)) return null
    val price = money.currency.format(money.amount)
    if (year.containsMatchIn(rest) && Regex("씩|매달|매월|한\\s*달|다달이").containsMatchIn(rest) && Regex("넣|모으|모이|모여|저축|적금|붓|부으|저금|내면|나가면|쓰면|아끼면").containsMatchIn(rest) &&
        Regex("얼마|되|돼|모여|모이").containsMatchIn(rest)) return ConversationReply(Reply("한 달에 ${price}씩 1년이면 ${money.currency.format(money.amount * 12)}",
        "$price × 12번이에요. 이자와 세금은 넣지 않았어요. 기록은 바꾸지 않았어요."), null)
    if (!Regex("면|다고|려면|될까|괜찮").containsMatchIn(rest)) return null
    val item = subject(rest, null)?.singleOrNull()?.let { it as? About.Charges }?.takeIf { !it.group }?.let { charges(it.ids).singleOrNull() }
        ?.takeIf { it.every == 1 && it.currency == money.currency && !it.included }
    if (afford.containsMatchIn(rest) && money.currency == Currency.KRW) {
        val plan = planned ?: return ConversationReply(Reply("월급과 정기지출을 알려 주면 계산해 드려요",
            "‘월급 300만원 25일’, ‘월세 50만원 매달 1일’처럼 말해 주세요. 월급에서 나갈 돈을 뺀 나머지와 견줘 볼게요."), null)
        val more = money.amount - (item?.amount ?: 0L)
        val after = plan.unallocated - more
        return ConversationReply(Reply(if (after < 0) "등록한 계획보다 ${won(-after)} 모자라요" else "등록한 계획에서 ${won(after)} 남아요",
            "월급에서 등록한 지출과 저축을 빼면 ${won(plan.unallocated)}이에요. " + (if (item != null) "지금 ${item.price}에서 ${price}으로 바뀐다고 보고 계산했어요." else "여기서 ${price}을 뺐어요.") +
                "\n생활비와 등록하지 않은 지출은 빼지 않았어요. 기록은 바꾸지 않았어요.", AssistantLink.Monthly), null)
    }
    if (item != null && Regex("더|덜|차이|얼마|아끼|아껴|절약").containsMatchIn(rest) && Regex("바꾼|바꾸|바뀌|올리|오르|내리|짜리|요금제|되면|이면").containsMatchIn(rest)) {
        val gap = money.amount - item.amount
        val by = money.currency.format(kotlin.math.abs(gap))
        return ConversationReply(Reply(if (gap == 0L) "지금 금액과 같아요" else "지금보다 한 달에 $by ${if (gap > 0) "더 들어요" else "덜 들어요"}",
            "${item.title} ${item.price} → $price\n1년이면 ${money.currency.format(kotlin.math.abs(gap) * 12)} 차이예요. 기록은 바꾸지 않았어요. 실제로 바꿨다면 ‘${item.title} ${price}으로 바꿔줘’라고 말해 주세요.", link(listOf(item))), topic(Focus(About.Charges(listOf(item.id), item.title), Ask.AMOUNT)))
    }
    return null
}
