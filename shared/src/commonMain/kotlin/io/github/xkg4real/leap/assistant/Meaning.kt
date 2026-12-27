package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PayeeCategory
import io.github.xkg4real.leap.automation.payeeCategory
import io.github.xkg4real.leap.automation.shopBrand
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.subscriptionServices

/** 같은 계산으로 답하는 뜻의 묶음. 그 안에서 헷갈려도 보여 주는 금액은 같으므로 확률을 더한다. */
internal enum class Screen { TOTAL, SUBS, FIXED, SPENT, DUE, ASSET, GOAL }

/**
 * 문장의 뜻. 순서는 ml/ask/codes.tsv와 같고 [AskModel]이 고른 번호로 찾는다.
 * [question]은 그 뜻을 대표하는 질문이라 어떻게 읽었는지 보여 줄 때도 쓴다.
 */
internal enum class Sense(val question: String, val screen: Screen? = null) {
    TOTAL_AMOUNT("이번 달 정기지출 얼마야?", Screen.TOTAL), TOTAL_LIST("정기지출 목록 보여줘", Screen.TOTAL), TOTAL_COUNT("정기지출 몇 개야?", Screen.TOTAL),
    TOTAL_MAX("정기지출 중에 제일 비싼 건?"), TOTAL_YEAR("정기지출 1년이면 얼마야?"),
    SUBS_AMOUNT("이번 달 구독료 얼마야?", Screen.SUBS), SUBS_LIST("구독 뭐 있어?", Screen.SUBS), SUBS_COUNT("구독 몇 개야?", Screen.SUBS),
    SUBS_MAX("제일 비싼 구독은?"), SUBS_YEAR("구독료 1년이면 얼마야?"),
    FIXED_AMOUNT("이번 달 고정비 얼마야?", Screen.FIXED), FIXED_LIST("고정비 뭐 있어?", Screen.FIXED), FIXED_COUNT("고정비 몇 개야?", Screen.FIXED),
    ITEM_AMOUNT("얼마야?"), ITEM_DATE("언제 나가?"), ITEM_PAID("결제됐어?"), ITEM_LAST("얼마였지?"), ITEM_YEAR("1년이면 얼마야?"),
    ITEM_CHANGE("지난달이랑 비교해줘"), ITEM_STOP_SAVING("해지하면 1년에 얼마 아껴?"),
    CANCEL_HOW("해지 방법 알려줘"), CANCEL_LOG("해지 기록 보여줘"),
    NEXT_DUE("다음 결제는 언제야?", Screen.DUE), DUE_SOON("이번 주에 뭐 나가?", Screen.DUE), DUE_LEFT("이번 달 남은 결제 뭐야?", Screen.DUE),
    SPENT_AMOUNT("이번 달 얼마 썼어?", Screen.SPENT), SPENT_LIST("이번 달 결제 내역 보여줘", Screen.SPENT), SPENT_COUNT("이번 달에 몇 번 결제했어?", Screen.SPENT),
    SPENT_MAX("이번 달 제일 큰 결제는?"), SPENT_PLACE("이번 달 어디에 가장 많이 썼어?"), SPENT_CHANGE("지난달보다 얼마나 더 썼어?"),
    SHOP_AMOUNT("얼마 썼어?"), PAY_AMOUNT("월급 얼마야?"), PAY_DATE("월급 언제 들어와?"), MONEY_LEFT("이번 달 저축할 수 있는 돈이 얼마야?"),
    PLAN_LIST("입출금 일정 보여줘"), SAVING_PLAN("적금 얼마씩 넣어?"),
    ASSET_NET("순자산 얼마야?", Screen.ASSET), ASSET_LIST("자산 뭐 있어?", Screen.ASSET), DEPOSIT_AMOUNT("모아 둔 돈 얼마야?"), MATURITY("만기 언제야?"), LOAN_AMOUNT("대출 얼마 남았어?"),
    GOAL_PROGRESS("목표 진행 상황 보여줘", Screen.GOAL), GOAL_TARGET("목표 금액 얼마야?", Screen.GOAL),
    ADVICE("지금 뭐부터 챙겨야 해?"), SAVE_HOW("지출을 줄이려면?"), CHECK_CHARGE("중복 결제 있어?"),
    HOW_ADD("어떻게 기록해?"), HOW_DETECT("결제 알림은 어떻게 읽어?"), HELP("무엇을 할 수 있어?"), PRIVACY("내 정보는 어디에 저장돼?"),
    CHAT(""), THEN_LAST("지난달은?"), THEN_AMOUNT("얼마야?"), THEN_DATE("언제야?"), THEN_MAX("그중 제일 비싼 건?"), THEN_MORE("그다음은?"), THEN_SUM("합치면 얼마야?"),
    DO_IT(""), RECORD(""), OUT("");
}

/** 모델이 읽은 뜻과 자신 있는 정도. */
internal class Guessed(val sense: Sense, val sure: Double)

/** 그럴듯한 순서로 읽은 뜻. 같은 화면의 뜻은 하나로 모은다. 읽을 글자가 없으면 빈 목록이다. */
internal fun meanings(asked: String): List<Guessed> = AskModel.shared.let { it.read(asked, it.codeCount) }
    .groupBy { guess -> Sense.entries[guess.code].let { it.screen ?: it } }.values
    .map { same -> Guessed(Sense.entries[same.first().code], same.sumOf { it.probability }) }.sortedByDescending { it.sure }

/** 금액, 목록, 가장 큰 것, 1년처럼 묻는 것은 달라도 같은 기록을 보는 뜻. */
internal val Sense.family get() = families.indexOfFirst { this in it }
private val families = listOf(Sense.TOTAL_AMOUNT..Sense.TOTAL_YEAR, Sense.SUBS_AMOUNT..Sense.SUBS_YEAR, Sense.SPENT_AMOUNT..Sense.SPENT_CHANGE, Sense.PAY_AMOUNT..Sense.PAY_DATE)

/** 뜻 하나로 답한 것과, 무엇으로 읽었는지 보여 줄 질문. */
internal class Told(val answer: ConversationReply, val question: String)

/** 뜻 하나를 지금 기록으로 답한다. 때와 이름은 문장에서 읽고 금액은 규칙과 같은 계산에서만 나온다. 그 뜻으로는 답할 수 없으면 null이다. */
internal fun Assistant.tell(sense: Sense, said: String, previous: Topic?): Told? = Scene(this, said, previous).tell(sense)

/** 결제하는 항목이나 가게 하나를 묻는 뜻. */
internal val Sense.item get() = this in Sense.ITEM_AMOUNT..Sense.ITEM_STOP_SAVING || this == Sense.SHOP_AMOUNT

/** 이름 하나의 금액이나 날짜를 묻는 뜻. 기록에 없는 이름을 말했으면 없다고 답한다. */
internal val Sense.one get() = item || this in setOf(Sense.PAY_AMOUNT, Sense.PAY_DATE, Sense.SAVING_PLAN, Sense.DEPOSIT_AMOUNT, Sense.LOAN_AMOUNT, Sense.MATURITY, Sense.NEXT_DUE)

/** 언제의 기록인지에 따라 답이 달라지는 뜻. */
internal val Sense.timed get() = this in Sense.TOTAL_AMOUNT..Sense.FIXED_COUNT && this != Sense.TOTAL_YEAR && this != Sense.SUBS_YEAR || this in Sense.SPENT_AMOUNT..Sense.SHOP_AMOUNT ||
    this in Sense.THEN_LAST..Sense.THEN_AMOUNT || this in setOf(Sense.ITEM_LAST, Sense.ITEM_PAID, Sense.ITEM_CHANGE, Sense.ASSET_NET, Sense.ASSET_LIST, Sense.DEPOSIT_AMOUNT, Sense.LOAN_AMOUNT)

/** 기록으로 답하지 않는 뜻. */
internal val Sense.idle get() = this in setOf(Sense.CHAT, Sense.OUT, Sense.DO_IT, Sense.RECORD)

/** 문장에 또렷이 적힌 말과 어긋난 뜻을 바로잡는다. 모델은 비슷한 뜻을 헷갈려도 "구독"이나 "만기"라는 낱말은 뜻이 하나다. */
internal fun Sense.mended(said: String): Sense {
    val left = excluded.find(said)?.groupValues?.get(1)
    val subs = left != "구독" && Regex("구독|구동료|OTT|ott").containsMatchIn(said)
    val fixed = left != "고정비" && ("고정비" in said || left == "구독" && "고정" in said)
    val all = left == null && (subs && fixed || everything.containsMatchIn(said))
    val year = yearly.containsMatchIn(said)
    return when {
        this in Sense.TOTAL_AMOUNT..Sense.SUBS_YEAR && screen != null && popular.containsMatchIn(said) -> Sense.OUT
        this in Sense.TOTAL_AMOUNT..Sense.FIXED_COUNT && Regex("(월급|봉급|급여)\\S*\\s*(에서)?\\s*(-|−|빼|제하).*(남|얼마|몇)").containsMatchIn(said) -> Sense.MONEY_LEFT
        this in Sense.TOTAL_AMOUNT..Sense.TOTAL_YEAR && Regex("실제로\\s*(\\S+\\s+)?(쓴|썼|찍|긁|결제)|카드\\S*\\s*(찍힌|찍혔|긁은|긁힌)").containsMatchIn(said) -> Sense.SPENT_AMOUNT
        this in Sense.TOTAL_AMOUNT..Sense.FIXED_COUNT -> {
            val read = if (this >= Sense.FIXED_AMOUNT) ordinal - Sense.FIXED_AMOUNT.ordinal else ordinal % GROUP
            // "해마다"나 "일 년 치"라고 했으면 1년이고, 그런 말이 없으면 이번 달이다.
            val at = if (read == 0 && year && !fixed && screen != Screen.FIXED) YEAR else if (read == YEAR && !Regex("년|녀|연|(?<![가-힣])(한|매|올|이번)\\s*해(?!외)|해마다|해로|12|열두|열둘").containsMatchIn(said)) 0 else read
            val first = when {
                subs && !fixed && !all && (this < Sense.SUBS_AMOUNT || left == "고정비") -> Sense.SUBS_AMOUNT
                fixed && !subs && at < 3 && (this < Sense.SUBS_AMOUNT || left == "구독") -> Sense.FIXED_AMOUNT
                else -> Sense.entries[ordinal - read]
            }
            Sense.entries[first.ordinal + asked(said, at)]
        }
        screen == Screen.DUE && "예약" in said -> Sense.DO_IT
        this == Sense.SPENT_CHANGE && Regex("방법|(쓰는|줄이는|아끼는)\\s*(법|팁)|(줄여|아껴)\\s*(줘|주)").containsMatchIn(said) -> Sense.SAVE_HOW
        screen == Screen.DUE && Regex("(월급|봉급|급여)(날|일)?(은|이|까지|\\s|[?.!]*$)").containsMatchIn(said) && !Regex("결제|나가|나갈|빠").containsMatchIn(said) -> Sense.PAY_DATE
        // "뭐가 더 똑똑해"는 내 기록이 아니라 상품을 견줘 달라는 말이다.
        better(said) -> Sense.OUT
        this == Sense.CHECK_CHARGE && Regex("(가격|요금|금액|값)\\S*\\s*(\\S+\\s+)?(올랐|올렸|올라|인상|내렸|바뀌)").containsMatchIn(said) -> Sense.ITEM_CHANGE
        this == Sense.NEXT_DUE && "만기" in said -> Sense.MATURITY
        this == Sense.MATURITY && "적금" in said && !Regex("만기|끝|찾|타|탈").containsMatchIn(said) -> Sense.SAVING_PLAN
        this == Sense.SPENT_MAX && Regex("정기\\s*(결제|지출)|자동\\s*결제|매달|매월").containsMatchIn(said) && !Regex("지난|저번").containsMatchIn(said) -> Sense.TOTAL_MAX
        // "지난달보다"가 없고 다 더한 금액을 물었다.
        this == Sense.SPENT_CHANGE && Regex("(모두|전부|다\\s*(합|더)\\S*|합이|합계|총)\\s*얼마").containsMatchIn(said) && !Regex("보다|비교|차이|더\\s*(썼|쓴|나)|늘|줄").containsMatchIn(said) -> Sense.SPENT_AMOUNT
        this == Sense.ITEM_LAST && Regex("(총|전체|전부|모든)\\s*(소비|지출|쓴)|소비").containsMatchIn(said) -> Sense.SPENT_AMOUNT
        this == Sense.RECORD && Regex("(해지|취소|끊|탈퇴)\\S*\\s*(줘|주라|주세요|달라|줄래)").containsMatchIn(said) -> Sense.DO_IT
        this == Sense.ITEM_PAID && Regex("중복|이중|두\\s*번").containsMatchIn(said) -> Sense.CHECK_CHARGE
        this == Sense.CANCEL_LOG && Regex("구독\\s*목록").containsMatchIn(said) && !Regex("(해지|취소|끊|탈퇴)(한|했|은|었)").containsMatchIn(said) -> Sense.SUBS_LIST
        (this == Sense.SPENT_AMOUNT || this == Sense.SPENT_LIST) && (Regex("차이|비교").containsMatchIn(said) || lastMonth.containsMatchIn(said) && thisMonth.containsMatchIn(said) && !Regex("말고|빼고|아니").containsMatchIn(said)) -> Sense.SPENT_CHANGE
        // "얼마 나가?"는 앞으로 나갈 돈이고 "얼마 나갔어?"는 쓴 돈이다.
        this == Sense.SPENT_AMOUNT && Regex("(나가|빠져|빠지)(요|냐|지|나|니|는데|죠)?\\s*[?.~]*$|나갈").containsMatchIn(said) && !Regex("썼|쓴|나갔|긁|결제|결재|카드").containsMatchIn(said) -> Sense.TOTAL_AMOUNT
        else -> this
    }
}
/** 정기지출과 구독의 뜻은 금액, 목록, 개수, 가장 큰 것, 1년의 순서로 같다. 고정비는 앞의 셋만 있다. */
private const val GROUP = 5
private const val YEAR = 4
internal val yearly = Regex("(일|1)\\s*년(?!\\s*에\\s*한)|(?<![가-힣])한\\s*해(?!외)|해마다|해로|연간|연\\s*(얼마|총액|합계|단위)|(?<![0-9])12(?![0-9])\\s*(달|개월)|열두\\s*달|매년|일년")
private val monthly = Regex("(한|매)\\s*달|다달이|달달이|달마다|매월")
internal fun better(said: String) = better.containsMatchIn(said) && !Regex("얼마|요금|금액|가격|돈|비싸|비싼|싼").containsMatchIn(said)
private val better = Regex("(뭐|머|어느|어떤|누)\\S*\\s*(더|제일|젤|가장)\\s*(똑똑|재밌|재미|맛있|좋은\\s*(거|건|가)|좋아|예뻐|빨라|유명)")
private val popular = Regex("인기|재미|재밌|추천|(볼|할)\\s*만한")
/** 대출을 물은 말. "얼마 남았어"만으로는 무엇이 남았는지 모른다. */
private val owing = Regex("대출|빚|빛|부채|융자|할부|갚|상환|원금|론(?![가-힣])|꾼|꿨|빌린|빌렸|담보|학자금|마통|마이너스")
private val excluded = Regex("(구독|고정비)\\S*\\s*(말고|빼고|빼면|제외|외에)")
private val everything = Regex("정기지출|고정|다\\s*합|월세|보험|통신비|공과금|관리비|유지비|생활비|전부|전체|자동|까지|의무")
/** 금액, 목록, 개수 가운데 하나만 또렷이 물었으면 그것으로 본다. "개수 말고"처럼 뺀 것은 묻지 않은 것이다. */
private fun asked(said: String, at: Int): Int {
    if (at >= 3) return at
    val text = said.replace(Regex("\\S*(개수|갯수|숫자|금액|합계|총액|얼마|몇\\s*개|이름|목록)\\S*\\s*(\\S+\\s+)?(말고|빼고|됐고|아는데|필요)"), " ")
    val found = listOf("얼마|얼만|합계|합산|총액|총합|금액|합치면|더하면|더한|넘(어|나|는)", "뭐|무엇|목록|리스트|보여|보고|어떤|어떻게|하나씩|하나하나|내역|내용|종류|펼쳐|불러|이름|항목들|쫙|쭉",
        "(몇|한|두|세|네|열)\\s*(개|갠|건|군데|가지|종류|번|곳)|개수|갯수|건수|가짓수|숫자|세어").map { Regex(it).containsMatchIn(text) }
    return if (found.count { it } == 1) found.indexOf(true) else at
}

/** 모델이 망설여도 뜻이 하나뿐인 말. */
internal fun certain(said: String): Sense? = when {
    Regex("(주범|범인|털어\\s*간|털린|털렸).*(가게|매장|상점|업체|집이|곳)|(가게|매장|상점|업체|곳|데).*(주범|범인|털어\\s*간|털린)").containsMatchIn(said) -> Sense.SPENT_PLACE
    Regex("(정보|내용|기록|알림|내역|데이터|비밀번호)\\S*\\s*(\\S+\\s+)?(새\\s*(나가|나갈|어)|유출|빼\\s*가|넘기|넘겨|팔아|훔쳐|해킹)").containsMatchIn(said) -> Sense.PRIVACY
    Regex("돈\\s*(주는|들어오는)\\s*날|페이데이|(월급|봉급)날").containsMatchIn(said) && !Regex("얼마|까지|전|남").containsMatchIn(said) -> Sense.PAY_DATE
    else -> null
}

/** 앞 대화의 대상을 이어 묻는 뜻. */
internal val Sense.after get() = this in Sense.THEN_LAST..Sense.THEN_SUM

/** 월급, 저축, 대출을 물으며 기록에 없는 이름을 말했으면 그 이름의 기록이 없다는 답. */
internal fun Assistant.foreign(sense: Sense, said: String, previous: Topic?): Told? = Scene(this, said, previous).foreign(sense)

/** 기록 묶음의 이름과 그 금액을 묻는 말. */
private fun priceOf(group: String) = if (group == "구독") "구독료" else group

/** 이름이 달라도 같은 종류의 기록을 물은 것으로 보는 말. */
private val kind = Regex("월급|급여|봉급|예금|적금|저축|대출|빚|부채|현금|자산|모은|모아|모였|갚")

/** "낼 뭐 나가"의 "낼". "낼 돈"은 내야 할 돈이다. */
private val tomorrow = Regex("(?<![가-힣])낼(?=\\s*(뭐|또|나가|나갈|빠|결제|결재|자동|이체|출금))")
private val week = Regex("금주|이번\\s*[쥬즈](?![가-힣])")

/** 해지해 달라는 말. 대신 할 수는 없어도 방법은 알려 준다. */
private val ending = Regex("해지|취소|끊|탈퇴|해약")
internal val tired = Regex("힘들|힘드|지치|지쳐|피곤|우울|속상|슬프|슬퍼|괴로|외로|아파|아프|망했|망함|죽겠|싫다|싫어|짜증|스트레스|[ㅠㅜ]|안\\s*(돼|되)(서|네|요|$)")
private val glad = Regex("고마|고맙|감사|땡큐|ㄳ|ㄱㅅ|덕분|최고|좋(아|네|다)|잘했|수고|똑똑|대박|굿|편하")

/** 상점 이름 대신 말한 종류. 결제처 이름으로 나눈 분류에서 찾는다. */
private val goods = listOf(
    PayeeCategory.CAFE to ("카페" to Regex("커피|카페|아메리카노|라떼")), PayeeCategory.DELIVERY to ("배달" to Regex("배달")), PayeeCategory.CONVENIENCE to ("편의점" to Regex("편의점")),
    PayeeCategory.GROCERY to ("마트" to Regex("마트|장\\s*(본|보|봤)")), PayeeCategory.TRANSIT to ("교통" to Regex("택시|버스|지하철|교통")), PayeeCategory.DINING to ("음식점" to Regex("외식|식당|밥값|식비|음식점")),
    PayeeCategory.SHOPPING to ("쇼핑" to Regex("쇼핑")), PayeeCategory.HEALTH to ("병원·약국" to Regex("병원|약국|약값|치과|의원")), PayeeCategory.CAR to ("주유" to Regex("주유|기름값|기름")),
    PayeeCategory.BOOK to ("책" to Regex("책값|서점|책\\s")), PayeeCategory.FASHION to ("옷" to Regex("옷|의류|신발")),
)

private val both = Regex("([가-힣a-z0-9+]{2,}?)(이랑|랑|하고|와|과|,)\\s*([가-힣a-z0-9+]{2,}?)(은|는|이|가|에|에서|을|를|도)?(?=\\s|$)")

/** 지난달과 견준 말이지만 쓴 돈이 아닌 것. */
private val otherChange = Regex("월급|급여|저축|이자|환율|물가|집값|또래|평균|금리|주가")

private class Scene(private val me: Assistant, private val said: String, private val previous: Topic?) {
    private val text = me.plainly(said).replace(tomorrow, "내일").replace(week, "이번 주").replace("차주", "다음 주")
    private val before = me.focus(previous)
    /** 등록하지 않은 서비스를 말했으면 null이다. */
    private val about = me.subject(text, before)
    private val named = about.orEmpty().filterNot { it is About.Charges && it.group || it is About.Held && it.title == NET }
    private val group = about.orEmpty().filterIsInstance<About.Charges>().firstOrNull { it.group }
    private val time = me.timeOf(text)
    private val last = time == true
    private val span = me.span(text)
    private val smallest = least.containsMatchIn(text)
    private val month = if (last) "지난달" else "이번 달"
    /** 이번 달과 지난달이 아닌 달을 말했으면 그 달. */
    private val ahead = when {
        nextMonth.containsMatchIn(text) -> "다음 달"
        time == null -> monthNumber.find(text)?.value?.takeIf { span != null }
        else -> null
    }

    /** 결제 알림을 읽지 않는 앱은 결제한 돈을 이어 묻게 하지 않는다. */
    private fun rule(question: String): Told? = me.ruled(question)?.told(question)
    private fun ConversationReply.told(question: String) = Told(this, question)

    fun tell(sense: Sense): Told? = when {
        // 지난 기간의 기록은 없다. 지금 금액으로 바꿔 답하지 않는다.
        sense.timed && time == null && ahead == null && (span == null || sense in Sense.SPENT_AMOUNT..Sense.SHOP_AMOUNT) -> me.paidThatDay(text)?.takeIf { named.isEmpty() }?.told("") ?: away()
        else -> foreign(sense) ?: read(sense)
    }

    private fun read(sense: Sense): Told? = when (sense) {
        Sense.TOTAL_AMOUNT -> amount("정기지출")
        Sense.SUBS_AMOUNT -> amount("구독")
        Sense.FIXED_AMOUNT -> amount("고정비")
        Sense.TOTAL_LIST -> list("정기지출", sense)
        Sense.SUBS_LIST -> list("구독", sense)
        Sense.FIXED_LIST -> list("고정비", sense)
        Sense.TOTAL_COUNT -> count("정기지출", sense)
        Sense.SUBS_COUNT -> count("구독", sense)
        Sense.FIXED_COUNT -> count("고정비", sense)
        Sense.TOTAL_MAX -> most("정기지출")
        Sense.SUBS_MAX -> most("구독")
        Sense.TOTAL_YEAR -> whole("정기지출", Ask.YEAR, sense.question)
        Sense.SUBS_YEAR -> whole("구독", Ask.YEAR, sense.question)
        Sense.ITEM_AMOUNT -> item(Ask.AMOUNT, sense)
        Sense.ITEM_DATE -> item(Ask.WHEN, sense)
        Sense.ITEM_PAID -> item(Ask.CHECKED, sense)
        Sense.ITEM_LAST -> item(Ask.SPENT, sense)
        Sense.ITEM_YEAR -> item(Ask.YEAR, sense)
        Sense.ITEM_CHANGE -> item(Ask.CHANGE, sense)
        Sense.ITEM_STOP_SAVING -> item(Ask.SAVE, sense)
        Sense.CANCEL_HOW -> leave()
        Sense.CANCEL_LOG -> me.stops(said).told(sense.question)
        Sense.NEXT_DUE -> next()
        Sense.DUE_SOON -> soon()
        Sense.DUE_LEFT -> if (span != null && !span.left && ahead == null && !thisMonth.containsMatchIn(text)) soon() else ahead?.let { amount("정기지출") } ?: rule(sense.question)
        Sense.SPENT_AMOUNT -> spent { period -> if (Regex("분류|종류별|항목별").containsMatchIn(text)) sorted(period) else rule(if (period) "지난달 얼마 썼어?" else "이번 달 얼마 썼어?") }
        Sense.SPENT_LIST -> spent { period -> rule(if (period) "지난달 결제 내역 보여줘" else if (thisMonth.containsMatchIn(text) || monthNumber.containsMatchIn(text)) sense.question else "최근 결제 내역 보여줘") }
        Sense.SPENT_COUNT -> spent { period -> me.spentCount(period)?.told(if (period) "지난달에 몇 번 결제했어?" else sense.question) }
        Sense.SPENT_MAX -> spent { period -> me.biggest(period, smallest)?.told("${if (period) "지난달" else "이번 달"} 제일 ${if (smallest) "작은" else "큰"} 결제는?") }
        Sense.SPENT_PLACE -> spent(shops = false) { period -> (if (period) me.topLastMonth() else me.ruled(TOP_QUESTION))?.told(if (period) "지난달 어디에 가장 많이 썼어?" else TOP_QUESTION) }
        Sense.SPENT_CHANGE -> if (ahead == "다음 달") amount("정기지출") else if (Regex("자산|잔액|재산|통장|모은").containsMatchIn(text) && !Regex("썼|쓴|지출|소비|결제").containsMatchIn(text)) rule(ASSET_CHANGE_QUESTION)
            else if (otherChange.containsMatchIn(text)) null else if (named.isNotEmpty()) item(Ask.CHANGE, Sense.ITEM_CHANGE) else rule(COMPARE_QUESTION)
        Sense.SHOP_AMOUNT -> shop()
        Sense.PAY_AMOUNT -> plan(BankKind.SALARY, Ask.AMOUNT, sense.question)
        Sense.PAY_DATE -> plan(BankKind.SALARY, Ask.WHEN, sense.question)
        Sense.MONEY_LEFT -> rule(sense.question)
        Sense.PLAN_LIST -> rule(sense.question)
        Sense.SAVING_PLAN -> saving()
        Sense.ASSET_NET -> rule(ASSET_QUESTION)
        Sense.ASSET_LIST -> me.tally(About.Held(me.assets.filter { it.amount > 0 }.map { it.name }, NET)).told(sense.question)
        Sense.DEPOSIT_AMOUNT -> deposit()
        Sense.MATURITY -> named.filterIsInstance<About.Held>().singleOrNull()?.let { me.compute(Focus(it, Ask.MATURITY), text) }?.told("${named.single().title} 만기 언제야?") ?: rule(MATURITY_QUESTION)
        Sense.LOAN_AMOUNT -> if (!owing.containsMatchIn(text) && named.none { it is About.Held } && (before?.about as? About.Held)?.names.orEmpty().none { name -> me.assets.any { it.name == name && it.kind.debt } }) null else held(named.filterIsInstance<About.Held>().singleOrNull() ?: About.Held(me.assets.filter { it.amount > 0 && it.kind.debt }.map { it.name }, "대출"), sense.question)
        Sense.GOAL_PROGRESS, Sense.GOAL_TARGET -> if (time == null && "목표" !in text && "모은" !in text && me.goals.none { IntentModel.compactQuery(it.title) in IntentModel.compactQuery(said) }) away() else if (asksCount(text)) me.goalTally().told("목표 몇 개야?") else me.goalReply(said, previous, target = sense == Sense.GOAL_TARGET).told(sense.question)
        Sense.ADVICE -> me.adviceReply(status = false).told(sense.question)
        Sense.SAVE_HOW -> trim() ?: rule(sense.question)
        Sense.CHECK_CHARGE, Sense.HELP -> rule(sense.question)
        Sense.HOW_ADD -> ConversationReply(if (me.blank) firstRecord else sayToAdd, null).told(sense.question)
        Sense.HOW_DETECT -> ConversationReply(me.readsReply(), null).told(sense.question)
        Sense.PRIVACY -> ConversationReply(me.keptHere(), null).told(sense.question)
        Sense.CHAT -> chat().told("")
        Sense.THEN_LAST, Sense.THEN_AMOUNT, Sense.THEN_DATE, Sense.THEN_MAX, Sense.THEN_MORE, Sense.THEN_SUM -> follow(sense)
        Sense.DO_IT -> (if (ending.containsMatchIn(text)) leave() else null) ?: ConversationReply(cannotDo, null).told(sense.question)
        // "넷플릭스 17000원 더 내야 돼?"처럼 묻는 말이면 적는 방법이 아니라 그 항목의 무엇이 궁금한지 되묻는다.
        Sense.RECORD -> (if (doubting.containsMatchIn(said) || said.trimEnd().endsWith("?")) me.guess(said) else null)?.told("") ?: ConversationReply(howToRecord, null).told(sense.question)
        Sense.OUT -> ConversationReply(notMine, null).told(sense.question)
    }

    /** 쓴 돈의 자세한 말은 구독료, 고정비, 일반 결제로 나눠 적혀 있다. */
    private fun sorted(last: Boolean): Told? = if (!last) rule("이번 달 지출 분류별로 보여줘") else rule("지난달 얼마 썼어?")?.let { it.answer.copy(reply = it.answer.reply.copy(title = it.answer.reply.title.replace(Regex("^[0-9]+월 결제"), "지난달 분류별 결제"))).told("지난달 지출 분류별로 보여줘") }

    private fun Tally.told(question: String) = Told(ConversationReply(Reply(said, shown, link), topic), question)

    /** 답할 수 없는 기간이면 그렇다고 말한다. */
    private fun away(): Told? = (me.offPeriod(said) ?: if (time != null) null else if (Regex("[0-9한두세네]\\s*(년|달|개월|주)\\s*(뒤|후)|나중").containsMatchIn(text)) ConversationReply(Reply("앞으로의 금액은 알 수 없어요",
        "지금 적힌 금액과 이번 달 일정은 알려드릴 수 있어요.", choices = listOf(TOTAL_ASK, Sense.ASSET_NET.question).filter { me.offers(it) }), null) else ConversationReply(Reply("그때 기록은 가지고 있지 않아요",
        "지난달과 이번 달까지만 볼 수 있어요. 그 안에서 물어보시면 바로 답할게요.", choices = listOf(TOTAL_ASK)), null))?.told("")

    private fun amount(name: String): Told? = when {
        named.singleOrNull() is About.Charges && group == null && time != null -> item(Ask.AMOUNT, Sense.ITEM_AMOUNT)
        span != null && !span.left && ahead == null && !thisMonth.containsMatchIn(text) && !monthNumber.containsMatchIn(text) -> soon(name.takeIf { it != "정기지출" })
        ahead != null -> rule("$ahead ${priceOf(name)} 얼마야?")
        time == null -> away()
        last -> rule("지난달 ${priceOf(name)} 얼마였지?")
        else -> rule("이번 달 ${priceOf(name)} 얼마야?")
    }

    private fun list(name: String, sense: Sense): Told? = if (span != null && !thisMonth.containsMatchIn(text)) amount(name) else count(name, sense)

    private fun count(name: String, sense: Sense): Told? = when {
        named.singleOrNull() is About.Charges && me.timeKnown(text) -> me.tally(named.single() as About.Charges).told("${named.single().title} 몇 개야?")
        span != null && !thisMonth.containsMatchIn(text) && me.samples.orEmpty().isNotEmpty() -> me.dueCount(span, if (name == "정기지출") "" else name)?.told("${span.label.removeSuffix("에")} 결제 몇 건이야?")
        !me.timeKnown(text) -> me.countThen().told("")
        else -> me.tally(labelled(name)).told(sense.question)
    }

    /** "회사 구독"처럼 계정 이름을 말했으면 그 계정만. */
    private fun labelled(name: String): About.Charges = me.group(name).let { all ->
        val mine = me.charges(all.ids).filter { it.label.length >= 2 && Regex("(?<![가-힣])" + Regex.escape(it.label.lowercase())).containsMatchIn(text) }
        if (mine.isEmpty()) all else About.Charges(mine.map { it.id }, "${mine.first().label} $name")
    }

    private fun most(name: String) = whole(name, if (smallest) Ask.LEAST else Ask.MOST, "$name 중에 제일 ${if (smallest) "싼" else "비싼"} 건?")

    private fun whole(name: String, ask: Ask, question: String): Told = (me.compute(Focus(me.group(name), ask), text) ?: me.tally(me.group(name)).let { ConversationReply(Reply(it.said, it.shown, it.link), it.topic) }).told(question)

    private fun next(): Told? = if (span != null && !span.left && !thisMonth.containsMatchIn(text)) soon() else me.next(0)?.told(Sense.NEXT_DUE.question) ?: rule(Sense.NEXT_DUE.question)

    /** 가까운 날에 나갈 결제. 때를 말하지 않았으면 가장 가까운 결제부터 본다. */
    private fun soon(name: String? = null): Told? {
        val range = span?.takeIf { !it.left } ?: return me.next(0)?.told(Sense.NEXT_DUE.question) ?: rule(Sense.NEXT_DUE.question)
        val label = if (range.label.endsWith("안에")) range.label else range.label.removeSuffix("에")
        val found = me.agenda(label, range.from, range.to, name?.let { me.group(it).ids }) ?: me.tally(me.group("정기지출")).let { ConversationReply(Reply(it.said, it.shown, it.link), it.topic) }
        return found.told("$label 뭐 나가?")
    }

    // ---- 이름 하나 ----

    /** 말한 이름. 여럿이면 함께 더한다. 이름이 없으면 앞에서 말하던 것을 잇는다. */
    private val target: About? = when {
        about == null -> null
        named.size == 1 -> named.single()
        named.size > 1 -> if (named.all { it is About.Charges }) About.Charges(named.flatMap { (it as About.Charges).ids }.distinct(), named.joinToString(", ") { it.title }) else null
        else -> before?.about?.takeIf { it !is About.Next && it != About.Spent && !(it is About.Charges && it.group) && group == null }
    }

    /** "넷플릭스랑 쿠팡"처럼 함께 더할 수 없는 두 이름. 하나만 골라 답하지 않고 하나씩 이어서 답한다. */
    private fun pair(ask: Ask): Told? {
        if (ask != Ask.AMOUNT && ask != Ask.SPENT) return null
        val words = both.find(text)?.let { listOf(it.groupValues[1], it.groupValues[3]) } ?: return null
        val asks = words.map { word ->
            val on = me.subject(word, null)
            val name = if (on == null) me.dictation.servicesIn(word).singleOrNull()?.let { id -> subscriptionServices.first { it.id == id }.name } else on.singleOrNull()?.takeIf { it is About.Shop || it is About.Charges && !it.group }?.title
            name ?: return null
            name to if (on?.single() is About.Shop) "$month $name 얼마 썼어?" else if (last || ask == Ask.SPENT) "$month $name 얼마였지?" else "$name 얼마야?"
        }
        if (asks[0].first == asks[1].first) return null
        val found = asks.map { rule(it.second)?.answer?.reply ?: return null }
        val titles = found.indices.map { found[it].title.replace(Regex("^[0-9]+월(에는)? | 결제(?= [0-9])| 예정"), "").replace(Regex("^(구독료|고정비)(?= [0-9])"), asks[it].first) }
        return ConversationReply(Reply((if (last) "지난달 " else "") + titles.joinToString(", "), found.indices.joinToString("\n") { at -> found[at].detail.lines().first().let { if (asks[at].first in it) it else "${asks[at].first} · $it" } }, found.first().link), null)
            .told("$month ${asks[0].first}, ${asks[1].first} 얼마야?")
    }

    private fun item(ask: Ask, sense: Sense): Told? {
        if (about == null || named.none { it is About.Charges } || named.size == 1) pair(ask)?.let { return it }
        val about = target ?: return (if (ask == Ask.CHANGE || ask == Ask.SPENT) sort(ask) else null) ?: missing(false, ask, sense) ?: group?.let { grouped(it, ask) } ?: (if (ask == Ask.CHANGE && last && !otherChange.containsMatchIn(text) && AskModel.shared.names(said).isEmpty()) rule(COMPARE_QUESTION) else null) ?: which(sense)
        if (time == null && span == null && ask in setOf(Ask.AMOUNT, Ask.SPENT, Ask.CHECKED)) away()?.let { return it }
        val name = about.title.replace(" · ", " ")
        val past = last || ask == Ask.SPENT && !thisMonth.containsMatchIn(text)
        val wanted = when (about) {
            is About.Charges -> if (ask == Ask.CHECKED || ask == Ask.AMOUNT && last) Ask.SPENT else ask
            is About.Plans -> if (ask == Ask.SPENT) Ask.CHECKED else if (ask == Ask.CHANGE || ask == Ask.SAVE) Ask.AMOUNT else ask
            is About.Held -> if (ask == Ask.WHEN) Ask.MATURITY else if (ask == Ask.CHANGE) ask else Ask.AMOUNT
            is About.Shop -> if (ask == Ask.CHANGE) ask else Ask.SPENT
            else -> ask
        }
        val question = when (ask) {
            Ask.SPENT -> "${if (past) "지난달" else "이번 달"} $name ${if (about is About.Shop) "얼마 썼어?" else "얼마였지?"}"
            Ask.AMOUNT -> if (last) "지난달 $name 얼마였지?" else if (about is About.Shop) "이번 달 $name 얼마 썼어?" else "$name 얼마야?"
            else -> "$name ${sense.question}"
        }
        val found = me.compute(Focus(about, wanted, past), text, merged = named.size == 1 && about is About.Charges)
            ?: (if (about is About.Charges && past) me.ruled("지난달 $name 얼마였지?") else null) ?: me.compute(Focus(about, if (about is About.Shop) Ask.SPENT else Ask.AMOUNT), text, merged = named.size == 1)
        return found?.told(question)
    }

    /** "구독료 올랐어?"처럼 이름 자리에 묶음을 말한 것. */
    private fun grouped(about: About.Charges, ask: Ask): Told? = when (ask) {
        Ask.YEAR -> whole(about.title, ask, "${priceOf(about.title)} 1년이면 얼마야?")
        // "구독료 왜 이렇게 많이 나와"는 견줄 때를 말하지 않았다. 무엇이 얼마씩인지 보여 준다.
        Ask.CHANGE -> if (me.access == DetectionAccess.NONE || !Regex("지난|저번|전달|전월|올랐|올라|늘|줄|비교|변|달라").containsMatchIn(text)) amount(about.title) else rule("${priceOf(about.title)} 지난달이랑 비교해줘") ?: rule(COMPARE_QUESTION)
        Ask.WHEN -> next()
        Ask.SAVE -> rule(Sense.SAVE_HOW.question)
        else -> amount(about.title)
    }

    /** 이름을 말했는데 기록에 없을 때. 이름이 아닌 낱말을 이름이라고 하지 않게 규칙과 이름 모델이 모두 이름으로 본 것만 되풀이한다. */
    private fun missing(spent: Boolean, ask: Ask, sense: Sense): Told? {
        if (about == null) {
            val label = me.dictation.servicesIn(text).map { id -> subscriptionServices.first { it.id == id }.name }.firstOrNull { name -> me.samples.orEmpty().none { it.name == name } }
                ?: fixedBills.keys.firstOrNull { it in IntentModel.compactQuery(text) } ?: return null
            return rule(if (ask == Ask.SPENT || last) "$month $label 얼마였지?" else if (ask == Ask.SAVE) "$label ${sense.question}" else "$label 얼마야?")?.let { Told(it.answer, "$label ${sense.question}") }
        }
        val name = me.unknown(said) ?: calledIn(said)?.takeIf { me.subject(me.plainly(it), null).orEmpty().isEmpty() } ?: return null
        return me.unrecorded(Missing(name, spent)).told("$name ${sense.question}")
    }

    /** 월급, 저축, 대출을 물으며 기록에 없는 이름을 말한 것. "자동차 할부 얼마 남았어"에 전세 대출을 답하지 않는다. */
    fun foreign(sense: Sense): Told? {
        if (sense.one && about.orEmpty().any { it is About.Plans && it.ids.isEmpty() && it.title == "청약" }) return me.unrecorded(Missing(calledIn(said, "청약") ?: "청약", false)).told("")
        // 알바비나 용돈을 월급으로 적어 두었을 수 있다.
        if ((sense == Sense.PAY_AMOUNT || sense == Sense.PAY_DATE) && Regex("알바|용돈|과외비|연금|수당|보너스").containsMatchIn(text)) return null
        if (!sense.one || sense.item || sense == Sense.NEXT_DUE || about.orEmpty().any { it !is About.Shop } || kind.containsMatchIn(text)) return null
        return me.unrecorded(Missing((me.unknown(said) ?: calledIn(said) ?: Regex("(\\S+\\s)?\\S*할부").find(text)?.value ?: return null), false)).told("")
    }

    /** 이름 하나를 물은 것은 알지만 무엇인지 모를 때. 적어 둔 이름을 보여 주고 고르게 한다. */
    private fun which(sense: Sense): Told? {
        val mine = me.samples.orEmpty().map { it.name }.distinct()
        if (mine.isEmpty() || named.isNotEmpty()) return null
        // "한 달 버티려면 최소 얼마 드는데"는 이름을 말하지 않았다.
        if (sense == Sense.ITEM_AMOUNT && monthly.containsMatchIn(text) && AskModel.shared.names(said).isEmpty() && me.suspect(said).let { it == null || !nounLike(it) }) return amount("정기지출")
        val shown = mine.take(5).joinToString(", ") + if (mine.size > 5) " 등 ${mine.size}가지" else ""
        return ConversationReply(Reply("어떤 항목인지 못 찾았어요", "적어 둔 건 $shown${if (shown.last().hasFinal()) "이에요" else "예요"}. 이 이름으로 물어보시면 바로 답할게요.",
            choices = mine.take(3).map { "$it ${if (sense == Sense.ITEM_DATE) sense.question else "얼마야?"}" }.filter { me.offers(it) }, understood = false), null).told("")
    }

    private fun sort(ask: Ask): Told? = goods.firstOrNull { it.second.second.containsMatchIn(text) }?.let { (kind, word) ->
        val past = last && ask != Ask.CHANGE
        // "이디야커피"는 커피 전체가 아니라 그 가게다.
        val shop = Regex("[가-힣a-z0-9]{2,}(커피|카페|마트|식당|병원|약국|의원|서점)(?=[^가-힣a-z0-9]|에|은|는|이|가|을|를|$)").find(text)?.value
        // "배달음식"이나 "커피값"처럼 말한 그대로 답한다.
        val name = shop?.let { shopBrand(it) } ?: Regex("(${word.second.pattern})(값|비|음식)?").find(text)?.value?.takeIf { Regex("(값|비|음식|커피|배달|병원|약국|택시)$").containsMatchIn(it) } ?: word.first
        me.spentKind(kind, name, ask, past, only = shop)?.told(if (ask == Ask.CHANGE) "$name ${Sense.ITEM_CHANGE.question}" else "$month $name 얼마 썼어?") }

    /** 가게 하나나 커피처럼 한 종류에 쓴 돈. */
    private fun shop(): Told? {
        pair(Ask.SPENT)?.let { return it }
        if (target != null) return item(Ask.SPENT, Sense.SHOP_AMOUNT).let { found -> if (last || target !is About.Shop) found else me.compute(Focus(target, Ask.SPENT), text)?.told("이번 달 ${target.title} 얼마 썼어?") ?: found }
        sort(Ask.SPENT)?.let { return it }
        return missing(true, Ask.SPENT, Sense.SHOP_AMOUNT)
    }

    /** 결제 알림에서 답하는 말. 가게를 말했으면 그 가게만 본다. */
    private fun spent(shops: Boolean = true, answer: (last: Boolean) -> Told?): Told? = when {
        shops && named.singleOrNull() is About.Shop -> shop()
        shops && named.isNotEmpty() -> item(Ask.SPENT, Sense.SHOP_AMOUNT)
        shops && me.paidThatDay(text) != null -> me.paidThatDay(text)?.told("")
        ahead != null -> amount("정기지출")
        else -> answer(last)
    }

    // ---- 월급, 저축, 자산 ----

    private fun plan(kind: BankKind, ask: Ask, question: String): Told? {
        val items = me.plans.filter { it.kind == kind }
        val came = Regex("들어왔|입금\\s*됐|받았").containsMatchIn(text) && thisMonth.containsMatchIn(text)
        return me.compute(Focus(About.Plans(items.map { it.id }, items.singleOrNull()?.label ?: "월급"), if (came) Ask.CHECKED else ask), text)?.told(if (came) "이번 달 월급 들어왔어?" else question)
    }

    private fun saving(): Told? {
        if (named.any { it is About.Held } && named.none { it is About.Plans }) return deposit()
        val asks = if (Regex("언제|며칠|몇\\s*일|날짜|납입일|이체일|날(은|이)?\\s*[?.]*$").containsMatchIn(text)) Ask.WHEN else Ask.AMOUNT
        val items = named.filterIsInstance<About.Plans>().singleOrNull()?.takeIf { it.ids.isNotEmpty() } ?: me.plans.filter { it.kind != BankKind.SALARY }.let { all -> About.Plans(all.map { it.id }, all.singleOrNull()?.label ?: "적금") }
        return me.compute(Focus(items, asks), text)?.told(if (asks == Ask.WHEN) "적금 언제 나가?" else "적금 얼마씩 넣어?")
    }

    private fun deposit(): Told? = held(named.filterIsInstance<About.Held>().singleOrNull() ?: About.Held(me.assets.filter { it.amount > 0 && !it.kind.debt }.map { it.name }, "모아 둔 돈"), Sense.DEPOSIT_AMOUNT.question)

    private fun held(about: About.Held, question: String): Told? = me.compute(Focus(about, Ask.AMOUNT), text)?.told(question)

    // ---- 해지 ----

    private fun leave(): Told? {
        val service = me.dictation.servicesIn(text).singleOrNull() ?: (previous as? Topic.Service)?.id?.takeIf { named.isEmpty() } ?: (previous as? Topic.Stopping)?.id
        if (service != null) return subscriptionServices.first { it.id == service }.name.let { name -> me.cancelReply("$name 해지 방법 알려줘", previous)?.told("$name 해지 방법 알려줘") }
        me.cancelReply(said, previous)?.takeIf { !it.guessedStop || it.reply.title.removeSuffix(NO_GUIDE).let { name -> nounLike(name) && namedIn(said, name) } }?.let { return it.told("해지 방법 알려줘") }
        me.leaving(text)?.let { return it.told("해지 방법 알려줘") }
        calledIn(said)?.takeIf { nounLike(it) && it !in setOf("구독", "멤버십") }?.let { name -> me.cancelReply("$name 해지 방법 알려줘", null)?.takeIf { it.guessedStop } }?.let { return it.told("해지 방법 알려줘") }
        val mine = me.samples.orEmpty().filter { !it.fixed && it.service in IntentModel.serviceAliases }.map { it.name }.distinct().take(3)
        return ConversationReply(Reply(if (mine.isEmpty()) "해지는 결제한 곳에서 해요" else "어떤 구독을 해지하려고 하세요?",
            "영수증이나 카드 명세서에 적힌 결제처를 먼저 확인해 주세요. 스토어로 결제했다면 그 스토어의 구독 목록에서, 아니면 가입한 곳의 계정 화면에서 해지해요.", AssistantLink.Services,
            choices = mine.map { "$it 해지 방법 알려줘" }.ifEmpty { listOf("Google Play에서 해지하는 방법", "App Store에서 해지하는 방법") }), null).told("해지 방법 알려줘")
    }

    /** "전기요금 줄이는 방법"처럼 이름 하나를 말했으면 다른 항목의 금액을 늘어놓지 않는다. */
    private fun trim(): Told? {
        val one = (named.singleOrNull() as? About.Charges)?.takeIf { !both.containsMatchIn(text) } ?: return null
        val now = me.compute(Focus(one, Ask.AMOUNT), text) ?: return null
        return now.copy(reply = now.reply.copy(title = "${one.title} 요금제와 할인 조건부터 확인해 보세요", detail = now.reply.title + "\n쓰는 만큼에 맞는 요금제인지, 약정이나 결합 할인이 남아 있는지는 가입한 곳에서 볼 수 있어요.", choices = emptyList())).told("${one.title} ${Sense.SAVE_HOW.question}")
    }

    private fun chat(): ConversationReply = me.smallTalk(said) ?: ConversationReply(when {
        tired.containsMatchIn(text) -> Reply("고생 많으셨어요", "돈 걱정이라도 덜어 드릴게요. 이번 달에 나갈 돈이나 남는 돈이 궁금하면 물어봐 주세요.")
        glad.containsMatchIn(text) -> Reply("도움이 됐다니 다행이에요", "묻거나, 바뀐 금액을 말하면 돼요.")
        else -> Reply("듣고 있어요", "저는 적어 둔 구독, 월급, 저축, 목표를 알려드려요. 궁금한 게 생기면 편하게 물어보세요.")
    }, null)

    // ---- 이어 묻는 말 ----

    private fun follow(sense: Sense): Told? {
        val goal = previous as? Topic.Goal
        if (goal != null) return me.goalReply(if (sense == Sense.THEN_DATE) "언제까지야" else "", previous, target = false).told(if (sense == Sense.THEN_DATE) "목표 언제까지야?" else Sense.GOAL_PROGRESS.question)
        val focus = before ?: when (previous) {
            Topic.Budget, Topic.Allocation -> Focus(About.Spent, Ask.SPENT).takeIf { sense == Sense.THEN_LAST }
            else -> null
        } ?: return if (named.isNotEmpty()) item(when (sense) { Sense.THEN_DATE -> Ask.WHEN; Sense.THEN_LAST -> Ask.SPENT; else -> Ask.AMOUNT }, when (sense) { Sense.THEN_DATE -> Sense.ITEM_DATE; Sense.THEN_LAST -> Sense.ITEM_LAST; else -> Sense.ITEM_AMOUNT }) else ask(sense)
        val on = named.singleOrNull() ?: focus.about
        val name = on.title.replace(" · ", " ")
        fun compute(ask: Ask, last: Boolean = false, about: About = on) = me.compute(Focus(about, ask, last), text, merged = about is About.Charges)
        return when (sense) {
            Sense.THEN_LAST -> when (on) {
                is About.Charges -> if (on.group) rule("$month ${priceOf(on.title)} ${if (last) "얼마였지" else "얼마야"}?") else compute(Ask.SPENT, last)?.told("$month $name 얼마였지?") ?: rule("$month $name 얼마였지?")
                About.Spent -> compute(if (focus.ask == Ask.MOST) Ask.MOST else Ask.SPENT, last)?.told(if (focus.ask == Ask.MOST) "$month 어디에 가장 많이 썼어?" else "$month 얼마 썼어?")
                is About.Shop -> compute(Ask.SPENT, last)?.told("$month $name 얼마 썼어?")
                else -> compute(Ask.AMOUNT)?.told("$name 얼마야?")
            }
            Sense.THEN_AMOUNT -> when (on) {
                About.Spent -> if (focus.ask == Ask.MOST) me.topPlace(focus.last)?.let { top -> compute(Ask.SPENT, focus.last, About.Shop(top)) ?: compute(Ask.SPENT, focus.last) }?.told("어디에 가장 많이 썼어?")
                    else compute(Ask.SPENT, focus.last)?.told("${if (focus.last) "지난달" else "이번 달"} 얼마 썼어?")
                is About.Shop -> compute(Ask.SPENT, focus.last)?.told("${if (focus.last) "지난달" else "이번 달"} $name 얼마 썼어?")
                is About.Next -> me.next(on.skip)?.told(Sense.NEXT_DUE.question)
                else -> compute(Ask.AMOUNT)?.told("$name 얼마야?")
            }
            Sense.THEN_DATE -> when (on) {
                is About.Charges -> if (on.group) next() else compute(Ask.WHEN)?.told("$name 언제 나가?")
                is About.Held -> compute(Ask.MATURITY)?.told("$name 만기 언제야?")
                is About.Plans -> compute(Ask.WHEN)?.told("$name 언제야?")
                is About.Next -> me.next(on.skip)?.told(Sense.NEXT_DUE.question)
                is About.Shop -> compute(Ask.SPENT, focus.last)?.told("$name 언제 결제했어?")
                About.Spent -> rule(if (focus.last) "지난달 결제 내역 보여줘" else "이번 달 결제 내역 보여줘")
            }
            Sense.THEN_MAX -> when (on) {
                is About.Charges -> compute(if (smallest) Ask.LEAST else Ask.MOST)?.told("$name 중에 제일 ${if (smallest) "싼" else "비싼"} 건?")
                About.Spent, is About.Shop -> me.biggest(focus.last, smallest)?.told("${if (focus.last) "지난달" else "이번 달"} 제일 큰 결제는?")
                is About.Held -> compute(Ask.AMOUNT)?.told("$name 얼마야?")
                is About.Next -> most("정기지출")
                is About.Plans -> compute(Ask.AMOUNT)?.told("$name 얼마야?")
            }
            Sense.THEN_MORE -> when (on) {
                is About.Next -> me.next(on.skip + 1)?.told("그다음 결제는?")
                is About.Charges -> me.tally(on).told("$name 뭐뭐 있어?")
                is About.Held -> me.tally(on).told("$name 뭐 있어?")
                is About.Plans -> me.tally(on.ids).told("$name 뭐 있어?")
                is About.Shop -> compute(Ask.SPENT, focus.last)?.told("$name 얼마 썼어?")
                About.Spent -> rule(if (focus.last) "지난달 결제 내역 보여줘" else "이번 달 결제 내역 보여줘")
            }
            else -> when (on) {
                is About.Charges -> if (on.group) amount(on.title) else compute(Ask.AMOUNT)?.told("$name 합치면 얼마야?")
                is About.Next -> amount("정기지출")
                About.Spent, is About.Shop -> compute(Ask.SPENT, focus.last)?.told("$name 얼마야?")
                else -> compute(Ask.AMOUNT)?.told("$name 합치면 얼마야?")
            }
        }
    }

    /** 앞 대화 없이 "언제야?"라고만 했을 때. */
    private fun ask(sense: Sense): Told {
        // 적은 것도 알림도 없으면 고를 것이 없다.
        if (me.blank && me.receipts.isEmpty()) return ConversationReply(Reply("아직 적어 둔 기록이 없어요", firstRecord.detail), null).told("")
        val (title, choices) = when (sense) {
            Sense.THEN_LAST -> "지난달의 무엇이 궁금하세요?" to listOf("지난달 얼마 썼어?", "지난달 구독료 얼마였지?", "지난달 어디에 가장 많이 썼어?")
            Sense.THEN_DATE -> "무엇의 날짜가 궁금하세요?" to listOf(Sense.NEXT_DUE.question, Sense.PAY_DATE.question, Sense.MATURITY.question)
            Sense.THEN_MAX -> "무엇 중에서 고를까요?" to listOf(Sense.SUBS_MAX.question, Sense.TOTAL_MAX.question, Sense.SPENT_MAX.question)
            Sense.THEN_MORE -> "어떤 걸 더 보여 드릴까요?" to listOf(Sense.NEXT_DUE.question, Sense.SUBS_LIST.question, Sense.SPENT_LIST.question)
            Sense.THEN_SUM -> "무엇을 합칠까요?" to listOf(TOTAL_ASK, Sense.SUBS_AMOUNT.question, Sense.SPENT_AMOUNT.question)
            else -> "어떤 금액이 궁금하세요?" to listOf(TOTAL_ASK, Sense.SUBS_AMOUNT.question, Sense.SPENT_AMOUNT.question)
        }
        return ConversationReply(Reply(title, "이름을 함께 말해 주셔도 돼요.", choices = choices.filter { me.offers(it) }, understood = false), null).told("")
    }
}

internal val cannotDo = Reply("그건 제가 대신 해 드릴 수 없어요", "보내기, 결제, 해지는 은행이나 결제처에서 직접 해 주세요. 저는 적어 둔 기록을 보여 드리고, 말한 내용을 확인받아 적기만 해요.", choices = listOf(TOTAL_ASK, FIRST_QUESTION), understood = false)
internal val notMine = Reply("그건 제가 답할 수 있는 게 아니에요", "저는 적어 둔 구독, 고정비, 월급, 저축, 목표만 알고 있어요.", choices = listOf(TOTAL_ASK, FIRST_QUESTION), understood = false)
private val howToRecord = Reply("이름과 금액을 함께 말해 주세요", "‘넷플릭스 17,000원 매달 5일’처럼 말하면 보여 드리고, 확인을 받은 뒤 적어요. 지울 때는 ‘넷플릭스 지워줘’처럼 말하면 돼요.")

private val days = setOf(Sense.SPENT_AMOUNT, Sense.SPENT_LIST, Sense.SPENT_COUNT, Sense.SPENT_MAX, Sense.SPENT_PLACE)

/** 답의 제목과 그 답이 풀어 준 뜻. 위에서부터 처음 맞는 것을 쓴다. */
private val answered: List<Pair<Regex, Set<Sense>>> = listOf(
    "해지하면|해지 시|모두 해지" to setOf(Sense.ITEM_STOP_SAVING),
    "해지 방법|해지 안내|해지하는 방법|그만두기 전|해지는 대신" to setOf(Sense.CANCEL_HOW, Sense.DO_IT),
    "해지했다고|해지 기록" to setOf(Sense.CANCEL_LOG, Sense.CHECK_CHARGE), "해당 기록이 없|감지 내역|문의 초안|추가 결제 기록|명세서부터" to setOf(Sense.CHECK_CHARGE),
    "따로 내지 않" to setOf(Sense.ITEM_STOP_SAVING, Sense.ITEM_AMOUNT, Sense.ITEM_YEAR), "금액이 큰 항목부터|할인 조건부터" to setOf(Sense.SAVE_HOW), "부터 살펴보세요|지금까지 기록한" to setOf(Sense.ADVICE),
    "월 (월급|적금|CMA|저축|이체).* 예정" to setOf(Sense.PAY_AMOUNT, Sense.PAY_DATE, Sense.SAVING_PLAN),
    "월급 일정" to setOf(Sense.MONEY_LEFT, Sense.PAY_AMOUNT, Sense.PAY_DATE),
    "구독.*(가장 (큰|작은) 금액|금액부터)" to setOf(Sense.SUBS_MAX, Sense.THEN_MAX),
    "정기지출.*(가장 (큰|작은) 금액|금액부터)" to setOf(Sense.TOTAL_MAX, Sense.THEN_MAX),
    "가장 (큰|작은) 금액|금액부터" to setOf(Sense.THEN_MAX, Sense.TOTAL_MAX, Sense.SUBS_MAX),
    "구독.*(1년|[0-9]+개월)" to setOf(Sense.SUBS_YEAR), "정기지출.*(1년|[0-9]+개월)" to setOf(Sense.TOTAL_YEAR), "1년|[0-9]+개월" to setOf(Sense.ITEM_YEAR),
    "빼면 구독" to setOf(Sense.SUBS_AMOUNT), "빼면 고정비" to setOf(Sense.FIXED_AMOUNT), "빼면 정기지출" to setOf(Sense.TOTAL_AMOUNT),
    "자금 계획|빼면|월급보다|견줄" to setOf(Sense.MONEY_LEFT),
    "많이 (썼|쓴)" to setOf(Sense.SPENT_PLACE), "가장 (큰|작은) 결제" to setOf(Sense.SPENT_MAX),
    "비교는 아직|비교할 수 없" to setOf(Sense.SPENT_CHANGE, Sense.ITEM_CHANGE, Sense.THEN_LAST),
    "지난달.*(보다|같)" to setOf(Sense.SPENT_CHANGE, Sense.ITEM_CHANGE, Sense.THEN_LAST),
    "만기" to setOf(Sense.MATURITY),
    "나갈|남은 결제|다음 결제|다음 예정" to setOf(Sense.NEXT_DUE, Sense.DUE_SOON, Sense.DUE_LEFT, Sense.THEN_DATE, Sense.THEN_MORE),
    "결제일" to setOf(Sense.ITEM_DATE, Sense.THEN_DATE),
    "구독료? 예정" to setOf(Sense.SUBS_AMOUNT), "정기지출 예정" to setOf(Sense.TOTAL_AMOUNT), "고정비 예정" to setOf(Sense.FIXED_AMOUNT), " 예정 " to setOf(Sense.ITEM_AMOUNT, Sense.FIXED_AMOUNT),
    "^(적어 둔 )?구독은" to setOf(Sense.SUBS_LIST, Sense.SUBS_COUNT), "^((적어 둔|등록한) )?정기지출은" to setOf(Sense.TOTAL_LIST, Sense.TOTAL_COUNT), "^(적어 둔 )?고정비는" to setOf(Sense.FIXED_LIST, Sense.FIXED_COUNT),
    "^(적어 둔 )?(자산|예금|대출|모아 둔 돈)은" to setOf(Sense.ASSET_LIST), "목표는" to setOf(Sense.GOAL_PROGRESS, Sense.GOAL_TARGET), "입출금 일정|적금은" to setOf(Sense.PLAN_LIST),
    "최근 결제 알림|결제 알림 [0-9]+건|결제는 [0-9]+건|곳에서" to setOf(Sense.SPENT_LIST, Sense.SPENT_COUNT),
    "결제됐어요" to setOf(Sense.ITEM_LAST, Sense.ITEM_PAID, Sense.SHOP_AMOUNT),
    "월 결제 [0-9]" to setOf(Sense.SPENT_AMOUNT), "[0-9]일 결제 알림" to days,
    "결제 |결제가 " to setOf(Sense.ITEM_LAST, Sense.ITEM_PAID, Sense.ITEM_CHANGE, Sense.SHOP_AMOUNT),
    "^[0-9]+월 .*([0-9]원|기록이 없어요)$" to setOf(Sense.ITEM_LAST, Sense.ITEM_PAID, Sense.SHOP_AMOUNT),
    "확인(하지|했다)" to setOf(Sense.ITEM_PAID, Sense.PAY_AMOUNT, Sense.PAY_DATE, Sense.SAVING_PLAN),
    "순자산|자산이 없" to setOf(Sense.ASSET_NET), "^(대출|갚을)" to setOf(Sense.LOAN_AMOUNT), "^(예금|적금|모아 둔 돈|현금|입출금)" to setOf(Sense.DEPOSIT_AMOUNT),
    "· 매월" to setOf(Sense.ITEM_DATE, Sense.PAY_DATE, Sense.SAVING_PLAN), " 월 [0-9]" to setOf(Sense.ITEM_AMOUNT, Sense.PAY_AMOUNT, Sense.SAVING_PLAN),
).map { (words, senses) -> Regex(words) to senses }

/** 규칙의 답이 [sense]에 대한 답인지. 규칙은 "헬스장 빼면"이나 "11월 20일"까지 읽어 더 자세하므로 뜻이 같으면 바꾸지 않는다. */
internal fun ConversationReply.tells(sense: Sense): Boolean = topic is Topic.Goal && (sense == Sense.GOAL_PROGRESS || sense == Sense.GOAL_TARGET && Regex("목표는|까지").containsMatchIn(reply.title)) || sense in answered.firstOrNull { it.first.containsMatchIn(reply.title) }?.second.orEmpty() ||
    sense == Sense.ITEM_AMOUNT && (topic is Topic.Service || topic is Topic.Bill) && Regex("예정| 월 ").containsMatchIn(reply.title)

/** 규칙만으로 답한 것. 모델은 다시 부르지 않는다. */
internal fun Assistant.ruled(question: String): ConversationReply? = understand(question, null, reading = false).answer.takeIf { it.reply.understood && it.reply.cards.isEmpty() }

/** 규칙이 이름으로 의심한 낱말. */
internal fun Assistant.suspect(said: String): String? = (missing(said)?.name ?: stranger(plainly(said))).let { if (it == null || it.length == 1) joined(said) ?: it else it }

/** "이번달수도얼마나가"처럼 붙여 쓴 문장에서 물은 말 바로 앞의 낱말. 아는 낱말로만 되어 있으면 null이다. */
internal fun Assistant.joined(said: String): String? = if (said.trim().any { it == ' ' }) null else joinedName.find(everyday(said).lowercase())?.groupValues?.get(1)
    ?.takeIf { !plainWord(it) && nounLike(it) && !Regex("매달|매월|한달|다음달|일년|전부|모두|통틀|합쳐|합해|다해|구독|고정|정기|자동|돈").containsMatchIn(it) && subject(plainly(it), null)?.isEmpty() == true }
private val joinedName = Regex("^(?:(?:이번|지난|저번|요번|이|저)달(?:에)?(?:이랑|보다)?)?([가-힣a-z]{2,7}?)(?:(?:이번|지난|저번)달(?:에|보다|이랑)?)?(?:얼마|언제|결제|비싸|늘었|줄었|비교|줄이)")

/** 이름 모델이 [word]를 이름으로 본 정도. 0보다 크면 이름에 가깝다. */
internal fun likely(said: String, word: String): Double? = AskModel.shared.nameLike(said.lowercase(), word.lowercase())

/** 기록에 없는 이름. 규칙이 이름으로 의심한 낱말을 이름 모델도 이름으로 보거나 결제처 목록에 있을 때만 돌려준다. */
internal fun Assistant.unknown(said: String): String? {
    val name = suspect(said)?.takeIf { !acting.containsMatchIn(it) && !meansTime.containsMatchIn(it) } ?: return null
    // "헬스장 회비"의 "헬스장"처럼 적어 둔 이름이나 아는 서비스는 모르는 이름이 아니다.
    val spans = AskModel.shared.names(said).filterNot { span -> subject(plainly(span), null).let { it == null || it.any { about -> about !is About.Shop && !(about is About.Charges && about.group) } } }
    return if (spans.any { it overlaps name }) calledIn(said, name) ?: name else if (AskModel.shared.names(said).isNotEmpty() && spans.isEmpty()) null
        else name.takeIf { payeeCategory(it) != PayeeCategory.OTHER || (likely(said, it) ?: 0.0) >= 0.5 && nounLike(it) }
}

/** "병원 가고", "플렉스한"처럼 움직임을 말한 것은 이름이 아니다. */
private val acting = Regex("\\s(가고|하고|먹고|타고|보고|사고)$|[가-힣]{2}한$")
/** 때나 셈, 결제하는 방법을 말한 낱말. */
private val meansTime = Regex("추석|설날|연휴|명절|휴가|주말|이맘때|마지막|처음|일녀|횟수|건수|추이|총액|평균|최소|최대|보통|토탈|합계|매출|영수증|카드$|현금|미납|번이나|몇|까요$|[0-9]원$")
/** 이름 자리에 올 수 있는 낱말인지. "왜케", "크게", "넘게", "와서"는 아니다. */
internal fun nounLike(word: String): Boolean = word.split(" ").last().let { last ->
    last.length >= 2 && !acting.containsMatchIn(word) && !meansTime.containsMatchIn(word) && !Regex("(왜케|게|케|서|고|며|면|까지|부터|부다|보다|한|던|는|은|느라|지|요|다|네|냐|까|듯|나|마다|만큼|정도|대로|거|것|기전|기 전|기전에|기 전에|아서|까요|링크|사이트|가야)$|^(않|안쓰|안\\s|왜(케|이|일|그|$)|왤|좀|막|걍|그냥|벌써|진짜|너무)").containsMatchIn(last)
}

/** 이름 모델도 [word]를 이름으로 읽었는지. */
internal fun namedIn(said: String, word: String): Boolean = AskModel.shared.names(said).any { it overlaps word }

private infix fun String.overlaps(other: String): Boolean {
    val mine = IntentModel.compactQuery(this)
    val key = IntentModel.compactQuery(other)
    return mine.length >= 2 && (mine in key || key in mine)
}

/** 이름 모델이 읽은 이름. 모델은 낱말의 일부만 집기도 해서 그 낱말 전체에서 조사만 뗀다. [near]가 있으면 그것과 겹치는 이름을 고른다. */
internal fun calledIn(said: String, near: String? = null): String? {
    val span = AskModel.shared.names(said).firstOrNull { it.length >= 2 && (near == null || it overlaps near) } ?: return null
    val words = said.trim().split(Regex("[\\s,.?!~]+")).filter { it.isNotEmpty() }
    val from = words.indexOfFirst { IntentModel.compactQuery(it).let { word -> word.isNotEmpty() && (word in IntentModel.compactQuery(span) || span overlaps it) } }
    if (from < 0) return span
    val size = span.trim().split(Regex("\\s+")).size
    val last = words[minOf(from + size, words.size) - 1]
    // 조사 "이"는 받침 뒤에만 온다. "코웨이"의 "이"는 이름이다.
    val end = bare(last).let { if (it.isNotEmpty() && !it.last().hasFinal() && last.startsWith(it + "이")) it + "이" else it }
    return (words.subList(from, minOf(from + size, words.size)).dropLast(1) + end).joinToString(" ").takeIf { it.length in 2..20 && !asksAny.containsMatchIn(it) } ?: span
}
private val asksAny = Regex("얼마|얼만|언제|며칠|몇")

/** 지난 때의 개수. 지금 개수로 바꿔 말하지 않는다. */
internal fun Assistant.countThen() = ConversationReply(Reply("그때 몇 개였는지는 남아 있지 않아요", "지금 적어 둔 것만 셀 수 있어요.", choices = listOf(COUNT)), null)

// ---- 결제 알림에서 새로 계산하는 것 ----

/** 그 달에 결제한 횟수. */
internal fun Assistant.spentCount(last: Boolean): ConversationReply? = spentPlaces(last) { period, _ -> "${period.from.monthValue}월 결제는 ${period.count}건이에요" }

/** 가장 크거나 작은 결제 한 건. 곳마다 더하지 않는다. 외화는 환산하지 않아 견주지 않는다. */
internal fun Assistant.biggest(last: Boolean, smallest: Boolean = false): ConversationReply? {
    notReady()?.let { return ConversationReply(it, null) }
    val report = SpendingReport(receipts, samples.orEmpty(), now)
    val period = if (last) report.previous else report.current
    val month = "${period.from.monthValue}월"
    val paid = period.payments()
    if (paid.isEmpty()) return ConversationReply(Reply("$month 결제 알림이 아직 없어요", "알림이 오지 않은 결제는 알 수 없어요. 카드 명세서에서 확인해 주세요.", AssistantLink.Compare), null)
    val currency = paid.minOf { it.currency }
    val same = paid.filter { it.currency == currency }.let { all -> if (smallest) all.sortedBy { it.amount } else all.sortedByDescending { it.amount } }
    fun Payment.line() = "${LocalDate.ofEpochDay(day).let { "${it.monthValue}월 ${it.dayOfMonth}일" }} · ${shopBrand(displayMerchant)} · ${currency.format(amount)}"
    val top = same.first()
    return ConversationReply(Reply("${month}에 가장 ${if (smallest) "작은" else "큰"} 결제는 ${shopBrand(top.displayMerchant)} ${top.currency.format(top.amount)}이에요",
        same.take(3).joinToString("\n") { it.line() } + "\n" + (if (paid.size > same.size) "외화 결제 ${paid.size - same.size}건은 환산하지 않아 견주지 않았어요.\n" else "") + RECEIPTS, AssistantLink.Compare),
        Topic.Looked(Focus(if (top.merchantId == "shop") About.Shop(shopBrand(top.displayMerchant)) else About.Spent, Ask.SPENT, last)))
}

/** 그 달에 가장 많이 쓴 곳의 이름. */
internal fun Assistant.topPlace(last: Boolean): String? = SpendingReport(receipts, samples.orEmpty(), now).let { if (last) it.previous else it.current }.places().firstOrNull()?.name

/** 커피나 배달처럼 한 종류에 쓴 돈. 종류는 결제처 이름으로 나눈다. [only]가 있으면 그 가게만 본다. */
internal fun Assistant.spentKind(kind: PayeeCategory, name: String, ask: Ask, last: Boolean, only: String? = null): ConversationReply? {
    val key = only?.let { IntentModel.compactQuery(it) }
    val reply = spentAt(Focus(About.Shop(name), ask, last), name) { if (key != null) key in IntentModel.compactQuery(it.displayMerchant) else payeeCategory(it.displayMerchant) == kind } ?: return null
    if (access == DetectionAccess.NONE) return ConversationReply(reply, null)
    return ConversationReply(reply.copy(title = if (last) reply.title.replace(Regex("^[0-9]+월"), "지난달") else reply.title,
        detail = reply.detail + if (key != null) "" else "\n결제처 이름으로 나눠서 빠진 곳이 있을 수 있어요."), null)
}
