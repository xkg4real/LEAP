package io.github.xkg4real.leap.entry

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.DATE
import io.github.xkg4real.leap.automation.MONEY
import io.github.xkg4real.leap.automation.MissReason
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentDetector
import io.github.xkg4real.leap.automation.PaymentParser
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.automation.TIME
import io.github.xkg4real.leap.automation.completeText
import io.github.xkg4real.leap.automation.resolved
import io.github.xkg4real.leap.automation.sameShop
import io.github.xkg4real.leap.automation.timestamp
import io.github.xkg4real.leap.automation.withCurrencyCodes
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.concept.CYCLES
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.cycleName
import io.github.xkg4real.leap.concept.expenseMark
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.extract.AmountExtractor
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Outcome
import kotlin.math.abs

/** 붙여 넣은 결제와 같은 곳으로 보이는, 이미 등록한 항목. */
class PastedMatch internal constructor(val item: Expense, payment: Payment, month: YearMonth) {
    private val excluded = !item.activeIn(month)
    private val same = item.amount == payment.amount && item.currency == payment.currency
    /** 금액을 고칠 수 있는지. 아니면 그 항목을 열어 보기만 한다. */
    val changes = !excluded && !same
    val note = when {
        excluded -> "제외해 둔 항목이에요. 열어서 다시 포함할 수 있어요."
        same -> "같은 금액으로 이미 적어 뒀어요."
        item.included -> "다른 요금에 포함된 구독으로 적어 뒀는데 따로 결제됐어요."
        else -> "${item.cycle} · ${item.price}으로 적어 뒀어요."
    }
    val action = if (changes) "금액 고치기" else "열기"
}

/**
 * 붙여 넣은 결제 문구 한 건에서 읽은 내용. 원문은 담지 않는다.
 * [problem]이 있으면 채울 수 없는 글이고, 나머지 값은 비어 있다.
 */
class PastedPayment private constructor(
    /** 끝난 결제. 날짜는 [day]를 쓴다. */
    val payment: Payment?,
    /** 채울 수 없는 까닭과 다음에 할 일. */
    val problem: String?,
    /** 글에 적힌 결제일. 없거나 하나로 정할 수 없으면 null이고, 짐작해서 채우지 않는다. */
    val day: Long? = null,
    /** 글에 적힌 결제 주기(개월). 적혀 있지 않으면 null이다. */
    val every: Int? = null,
    val matches: List<PastedMatch> = emptyList(),
    /** 해지를 신청한 뒤에 결제됐는지 확인할 기록. */
    val review: FollowUp? = null,
    /** 읽은 내용 아래에 적는 말. */
    val notes: List<String> = emptyList(),
) {
    /** 결제 대행 이름만 적힌 글이면 비어 있다. 그때는 다음 화면에서 서비스를 고른다. */
    val name = payment?.let { if (it.merchantId == SHOP) it.shop.orEmpty() else it.displayMerchant }.orEmpty()
    val title = name.ifEmpty { payment?.channel?.let { "${it.label}로 낸 결제" }.orEmpty() }
    val mark = if (name.isEmpty()) "receipt" else expenseMark(name)
    val price = payment?.price.orEmpty()
    /** "매년 · 2026년 12월 5일 결제" */
    val detail = listOfNotNull(every?.let(::cycleName), day?.let { "${fullDate(it)} 결제" }).joinToString(" · ")
    val action = if (matches.isEmpty()) "이 내용으로 적기" else "따로 추가하기"
    /** 이미 등록한 항목이 있으면 [action] 위에 적어 두 번 적는 일을 막는다. */
    val actionNote = "다른 계정으로 따로 내는 결제일 때만 추가하세요.".takeIf { matches.isNotEmpty() }
    val reviewNote = review?.let {
        if (day == null) "해지를 신청한 기록이 있어요. 결제한 날짜를 확인해 주세요."
        else "${fullDate(it.requestedDay)}에 해지를 신청한 뒤에 결제됐어요. 명세서와 대조해 보세요."
    }

    companion object {
        private const val MAX = 4096
        private const val PLAN = "(?:이용권|회원권|구독권?|멤버십|플랜|정기권)"
        // "연간 이용금액 1,200,000원"은 카드 사용액의 합계이지 연간 구독이 아니다.
        private val yearly = Regex("연간(?! ?(?:총|누적|실적|합계|사용|한도|이용 ?(?:금액|액|실적|한도)|결제 ?(?:금액|액)))(?: ?$PLAN)?|(?<![0-9])1년 ?$PLAN|(?<![가-힣])연 ?(?:구독|회원권?|회비|결제)|(?<![A-Z])(?:ANNUAL|YEARLY)(?![A-Z])", RegexOption.IGNORE_CASE)
        private val months = Regex("(?<![0-9])(?:12|[1236])개월 ?$PLAN")
        // "연간 구독 월 9,900원"은 매달 나간다.
        private val monthly = Regex("월간|월별|월정액|매월|매달|월 ?구독|(?<![0-9가-힣])월 ?[0-9][0-9,]* ?원")
        // "연간 이용권으로 바꾸면 더 저렴해요"는 이번 결제를 말하지 않는다.
        private val offer = Regex("바꾸|바꿔|전환|변경|저렴|아끼|추천|보러|만나|어때|어떠")
        private val instalment = Regex("(?<![0-9])(?:0?[2-9]|[1-3][0-9]) ?개월")
        // "다음 결제일 2027.01.05"가 붙으면 상점 이름을 찾지 못한다. 결제일은 지우기 전의 글에서 읽는다.
        private val schedule = Regex("(?:다음 ?)?(?:결제|출금|이체|납부|청구|갱신|만료|종료) ?(?:예정 ?)?일자? ?[:：]? ?(?:$DATE)(?: ?$TIME)?")
        private val completed = Regex("(?:결제|출금|이체|납부)(?:이|가)? ?완료|승인|(?:결제|출금|이체|납부)(?:이|가)? ?(?:되었|됐|됨|했|하였)")
        private val unfinished = Regex("인증 ?번호|승인(?: ?예정| ?요청|을 ?위해)")
        private val declined = Regex("거절|거부|실패|불능|미승인|잔액 ?부족|한도 ?초과")
        // 영수증에서 실제로 낸 돈을 적는 자리와, 이번 결제가 아닌 합계를 적는 자리.
        private const val TOTAL = "(?:합계|총액|결제 ?(?:금액|액)|(?:총|최종|실) ?(?:결제|납부|청구|주문) ?(?:금액|액))(?:은|는)?[^0-9가-힣]{0,4}$"
        private val total = Regex(TOTAL)
        // 바로 앞에 붙은 말만 본다. "포인트 사용 4,400P 총 결제금액"의 사용은 합계를 꾸미지 않는다.
        private val running = Regex("(?:누적|누계|이번|당월|[0-9] ?월|이용(?!권|기간|료|상품)|사용)[^0-9\\n]{0,6}$TOTAL")
        private val unrelated = Regex("(?:잔액|한도|지난)[^0-9\\n]{0,6}$TOTAL")
        // YouTube Music과 채널 멤버십은 YouTube Premium과 따로 내는 상품이다. 해지 안내에는 Premium만 있어 해지 기록은 그대로 이어 본다.
        private val otherProduct = Regex("(?:YOUTUBE|유튜브) ?(?:MUSIC|뮤직|MEMBER(?:SHIP)?S?|채널 ?멤버십)(?![가-힣A-Z])")
        private val sender = Regex("WEB ?발신", RegexOption.IGNORE_CASE)

        private fun failed(problem: String) = PastedPayment(null, problem)

        /** [pasted]가 비어 있으면 null이다. 저장하지 않고 입력 화면을 채울 값만 돌려준다. */
        fun read(pasted: String, expenses: List<Expense>, records: List<FollowUp>, today: Long): PastedPayment? {
            val text = pasted.trim().ifEmpty { return null }
            if (text.length > MAX) return failed("글이 너무 길어요. 결제 문자 한 건만 붙여 넣어 주세요.")
            // "12개월 이용권"의 개월은 할부가 아니다. 주기를 읽은 말은 지우고 나머지를 결제 문구로 읽는다.
            val bare = months.replace(yearly.replace(text, " "), " ")
            val done = completed.containsMatchIn(text)
            // 끝났다는 말 없이 "결제 예정일"만 있으면 아직 결제되지 않은 안내다. 지우지 않고 파서가 거르게 둔다.
            val raw = raw(schedule.replace(bare) { if (done || "예정" !in it.value || it.value.startsWith("다음")) " " else it.value })
            val plain = raw.completeText().orEmpty()
            val payment = PaymentParser.parse(raw, "pasted", today, includeShops = true) ?: return failed(reason(raw, plain))
            if (payment.partial) return failed("일부(${payment.price})를 돌려받은 결제예요. 매달 내는 금액은 그대로예요.")
            if (payment.cancelled) return failed("취소된 결제예요. 정기지출로 적지 않아도 돼요.")
            if (instalment.containsMatchIn(plain)) return failed(INSTALMENT)
            if (otherTotal(plain, payment)) return failed(AMOUNT)
            val (day, several) = PaidDay.read(raw(text).completeText().orEmpty(), today)
            val other = payment.takeIf { it.merchantId == "youtube" }?.let { otherProduct.find(plain) }
            val own = if (other == null) payment else payment.copy(merchantId = SHOP, shop = other.value)
            return matched(own, payment.merchantId, day, cycle(text), several, expenses, records, today)
        }

        /** 글이 말하는 주기가 하나일 때만 정한다. */
        private fun cycle(text: String): Int? {
            val own = text.lines().filterNot(offer::containsMatchIn).joinToString("\n")
            val plan = months.find(own)?.value?.takeWhile(Char::isDigit)?.toInt()
            val year = 12.takeIf { yearly.containsMatchIn(own) }
            return setOfNotNull(plan, year).singleOrNull()?.takeIf { it in CYCLES && !monthly.containsMatchIn(own) }
        }

        /** "상품금액 13,900원 / 총 결제금액 9,500원"처럼 낸 돈이 따로 적혀 있는지. 앞의 금액을 채우면 틀린다. */
        private fun otherTotal(text: String, payment: Payment): Boolean {
            if (payment.currency != Currency.KRW) return false
            var end = 0
            return AmountExtractor.candidates(text).any { amount ->
                val label = text.substring(end, amount.start).takeLast(20)
                end = amount.end
                // 이번 결제를 더한 합계는 이번 금액보다 작을 수 없다. "포인트 사용 후 총 결제금액"은 실제로 낸 돈이다.
                amount.amountWon != payment.amount && total.containsMatchIn(label) && !unrelated.containsMatchIn(label) &&
                    !(running.containsMatchIn(label) && amount.amountWon > payment.amount)
            }
        }

        private fun matched(
            read: Payment, service: String, day: Long?, every: Int?, several: Boolean, expenses: List<Expense>, records: List<FollowUp>, today: Long,
        ): PastedPayment {
            val month = YearMonth.from(LocalDate.ofEpochDay(today))
            val contracts = expenses.map { it.contract(month) }
            // 사용자가 다른 결제처 이름을 연결해 둔 항목도 찾는다.
            val payment = listOf(read.copy(day = day ?: today)).resolved(contracts).single()
            val known = payment.merchantId != SHOP || payment.shop != null
            val matches = expenses.zip(contracts).filter { (_, contract) ->
                contract.merchantId == payment.merchantId && (payment.merchantId != SHOP || sameShop(payment.shop.orEmpty(), contract.shop))
            }.map { PastedMatch(it.first, payment, month) }.sortedBy { !it.changes }
            val registered = matches.map { it.item.contract(month) }.filter { !it.included }
            val review = records.filter {
                (it.serviceId == payment.merchantId || it.serviceId == service) && when (it.outcome) {
                    Outcome.WAITING -> day == null || day > it.requestedDay
                    // 붙여 넣은 글에는 믿을 시각이 없어서, 확인한 날의 결제가 확인하기 전인지 뒤인지 알 수 없다.
                    Outcome.NO_CHARGE -> day != null && day > requireNotNull(it.checkedDay)
                    Outcome.CHARGED, Outcome.RESOLVED -> false
                } && (day == null || !PaymentDetector.otherAccount(payment, it, listOf(payment), registered))
            }.minByOrNull { abs((day ?: today) - it.dueDay) }
            val notes = listOfNotNull(
                payment.channel?.takeIf { !known }?.let { "${it.label}로 결제했다고만 적혀 있어요. 어떤 서비스인지 다음 화면에서 골라 주세요." },
                "매달 나가는 돈인지 확인해 주세요. 한 번 낸 결제는 적지 않아도 돼요."
                    .takeIf { every == null && matches.isEmpty() && payment.merchantId == SHOP && known },
                when {
                    day != null -> null
                    several -> "날짜가 여러 개예요. 결제일은 다음 화면에서 적어 주세요."
                    else -> "결제일은 다음 화면에서 적어 주세요."
                },
            )
            return PastedPayment(payment, null, day, every, matches, review, notes)
        }

        private fun raw(text: String) = RawNotification(Platform.IOS, "붙여 넣기", 0, text = text)

        private const val AMOUNT = "낸 금액을 하나로 정하지 못했어요. 직접 적어 주세요."
        private const val INSTALMENT = "할부처럼 여러 달로 나눠 내는 결제예요. 매달 내는 금액을 직접 적어 주세요."

        private fun reason(raw: RawNotification, plain: String): String {
            // 문자 두 통을 이어 붙이면 어느 금액이 어느 결제인지 알 수 없다.
            if (sender.findAll(plain).count() > 1 || timestamp.findAll(plain).count() > 1) return "여러 건이 들어 있어요. 한 건씩 붙여 넣어 주세요."
            return when (PaymentParser.missed(raw, includeShops = true)) {
                MissReason.SEVERAL -> "여러 결제를 합친 금액이라 나눌 수 없어요. 직접 적어 주세요."
                MissReason.INSTALLMENT -> INSTALMENT
                MissReason.STATUS -> "승인인지 취소인지 분명하지 않아요. 확인하고 직접 적어 주세요."
                MissReason.BENEFIT -> "할인이나 적립 안내가 섞여 있어 낸 금액을 정하지 못했어요. 직접 적어 주세요."
                MissReason.FOREIGN, MissReason.AMOUNT -> AMOUNT
                MissReason.SHOP -> "어디에서 결제했는지 찾지 못했어요. 직접 적어 주세요."
                null -> when {
                    plain.none(Char::isDigit) -> "금액이 보이지 않아요. 카드 문자나 결제 알림을 그대로 붙여 넣어 주세요."
                    declined.containsMatchIn(plain) -> "결제되지 않았다는 문자로 보여요. 적지 않아도 돼요."
                    completed.containsMatchIn(plain) && !unfinished.containsMatchIn(plain) -> "다른 안내가 섞여 있어 읽지 못했어요. 결제 내용만 남기거나 직접 적어 주세요."
                    else -> "끝난 결제 문구로 보이지 않아요. ‘승인’이나 ‘결제 완료’가 적힌 문자인지 확인해 주세요."
                }
            }
        }
    }
}

/** 결제한 날. 글에 적힌 날짜가 하나로 모일 때만 정한다. */
private object PaidDay {
    /** 지운 금액의 자리. 글에 나올 수 있는 글자를 쓰면 "주문일 | 12/03" 같은 표와 헷갈린다. */
    private const val PRICE = '\u0001'
    private val money = Regex(MONEY)
    private val date = Regex(DATE)
    private val period = Regex("(?:$DATE)(?: ?$TIME)? ?(?:[~∼〜]|-(?= ?$DATE)) ?(?:$DATE)?")
    // 다음 결제일, 유효기간, 가입일처럼 이번 결제일이 아닌 날짜.
    // "주문 결제완료 12/05"나 "배송비 3,000원 12/05"의 날짜는 결제일이다. "회원가입 승인일"이나 "변경 전 결제일"은 아니다.
    private val other = Regex("(?:다음|예정|갱신|만료|종료|유효|기간|기한|마감|(?:가입|시작|개시|개통|점검|공지|개정|변경|발급|등록)(?![^\\n0-9]{0,8}(?:결제|승인|납부) ?(?:완료|되었|됐|됨))|(?:주문|배송)(?![^\\n0-9]{0,8}(?:결제|승인|납부|금액|$PRICE)))[^\\n0-9]{0,8}$|[~∼〜] ?$")
    private val otherAfter = Regex("^(?: ?$TIME)? ?(?:까지|부터|예정|만료|갱신|종료|에 ?(?:결제|청구|출금|갱신)(?:될|돼|되|됩|예))|^(?:회|개월|차)")
    // 카드 문자의 "결제일 12/25"는 카드 대금을 내는 날이다. 다른 날짜가 없을 때만 쓴다.
    private val billing = Regex("(?:결제|출금|이체|납부|청구) ?일자? ?[:：]? ?$")
    private val digits = Regex("[0-9]+")

    /** 결제일과, 날짜가 둘 이상이어서 정하지 못했는지. */
    fun read(text: String, today: Long): Pair<Long?, Boolean> {
        // "USD 12.10"을 12월 10일로 읽지 않게 금액부터 지운다.
        val plain = period.replace(money.replace(text.withCurrencyCodes(), " $PRICE "), " ")
        val found = date.findAll(plain).mapNotNull { match ->
            val before = plain.substring(0, match.range.first).takeLast(16)
            val after = plain.substring(match.range.last + 1).take(24)
            if (other.containsMatchIn(before) || otherAfter.containsMatchIn(after)) return@mapNotNull null
            val rank = if (billing.containsMatchIn(before)) 1 else 0
            day(match.value, today)?.let { rank to it }
        }.toList()
        val best = found.minOfOrNull { it.first }
        val days = found.filter { it.first == best }.map { it.second }.distinct()
        return days.singleOrNull() to (days.size > 1)
    }

    /** 아직 오지 않은 날과 없는 날짜는 읽지 않는다. 시간대가 다를 수 있어 내일까지는 받는다. */
    private fun day(text: String, today: Long): Long? {
        val numbers = digits.findAll(text).map { it.value.toInt() }.toList()
        val latest = today + 1
        val (month, day) = numbers.takeLast(2)
        if (numbers.size > 2) {
            val year = numbers[0].let { if (it < 100) 2000 + it else it }
            return epochDay(year, month, day)?.takeIf { it in today - 800..latest }
        }
        // 연도가 없으면 가장 가까운 지난 날짜다. 거의 1년 전이면 곧 다가올 날짜일 수 있어 정하지 않는다.
        val year = LocalDate.ofEpochDay(latest).year
        return listOfNotNull(epochDay(year, month, day), epochDay(year - 1, month, day)).firstOrNull { it <= latest }?.takeIf { it >= today - 330 }
    }

    private fun epochDay(year: Int, month: Int, day: Int): Long? =
        if (month !in 1..12 || day !in 1..YearMonth.of(year, month).lengthOfMonth()) null else LocalDate.of(year, month, day).toEpochDay()
}
