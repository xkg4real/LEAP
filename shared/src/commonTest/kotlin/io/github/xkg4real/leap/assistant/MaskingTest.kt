package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.*

/** 바깥에 맡길 때 나가는 것은 가린 문장뿐이고, 돌아온 답에는 휴대폰이 문장에서 찾은 값만 채운다. */
class MaskingTest {
    private val now = LocalDate.of(2026, 12, 26)
    private val engine = Assistant(emptyList(), now.toEpochDay(), listOf(
        SampleCharge("n", "넷플릭스", 13_500, 5, false, 13_500, service = "netflix"),
        SampleCharge("p", "별빛 필라테스", 120_000, 2, false, 120_000)), demo = true,
        bankPlans = listOf(BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25), BankPlan("s", BankKind.SAVINGS, "여행 적금", 500_000, 10)),
        assets = listOf(AssetBalance("전세 대출", AssetKind.LOAN, 6_000_000, now.toEpochDay() - 40)))

    private fun mask(text: String) = engine.mask(text, Reach.EXAMPLES)
    private fun code(act: String, kind: String, name: String, amount: String = "금액1", change: String = "set", date: String = "none", every: String = "none") =
        assertNotNull(RecordCode.of(act, kind, name, amount, change, date, every, false))
    private fun entries(text: String, vararg codes: RecordCode) = engine.fill(assertNotNull(mask(text)), codes.toList())?.reply?.cards?.map { it.entry }

    @Test fun amountsDatesAndOwnNamesBecomeNumbers() {
        for ((text, masked) in listOf(
            "월급 300만원 매달 25일" to "월급 [금액1] 매달 [날짜1]",
            "운전자보험만구천원매달구일" to "운전자보험[금액1]매달 [날짜1]",
            "넷플릭스 13,500원에서 17,000원으로 올랐어" to "넷플릭스 [금액1]에서 [금액2]으로 올랐어",
            "별빛 필라테스 매달 2일에서 9일로 바뀌었어" to "[항목1] 매달 [날짜1]에서 [날짜2]로 바뀌었어",
            "육만 아니다 육만육천원이야 가스비" to "[숫자1] 아니다 [금액1]이야 가스비",
            "월세 오십 육만" to "월세 [금액1] [숫자1]",
            "코웨이 3개월마다 45,000원" to "코웨이 세 달마다 [금액1]",
            "헬스장 3개월 20만원에 끊었어" to "헬스장 세 달 [금액1]에 끊었어",
            "클라우드 1년 99,000원에 결제" to "클라우드 일 년 [금액1]에 결제",
            "5월 30만원 여행" to "[날짜1] [금액1] 여행",
        )) assertEquals(masked, mask(text)?.text, text)
        assertTrue(mask("월급 300만원 매달 25일")!!.hasFigures)
        assertFalse(mask("구독이랑 고정비 정리하고 싶어")!!.hasFigures)
        // 화면에 보여 주는 대괄호를 말 속에 넣어 가린 자리를 흉내 낼 수 없다.
        assertEquals("월급 금액[숫자1] [금액1]", mask("월급 [금액9] 300만원")?.text)
    }

    @Test fun numbersSpelledInKoreanAreHiddenLikeDigits() {
        for ((text, masked) in listOf(
            "대출이 이억이야" to "대출이 [숫자1]이야",
            "연봉이 오천으로 올랐어" to "연봉이 [숫자1]으로 올랐어",
            "용돈 이십으로 올렸다" to "용돈 [숫자1]으로 올렸다",
            "용돈오만줬어" to "용돈[숫자1]줬어",
            "대출이억남음" to "대출[숫자1]남음",
            "오만쯤 새는 거 같아" to "[숫자1]쯤 새는 거 같아",
            "보증금 오백에 월세 오십" to "보증금 [숫자1]에 월세 [금액1]",
            "보증금 천에 월세 오십" to "보증금 [숫자1]에 월세 [금액1]",
            "십구달러 나갔어" to "[숫자1]달러 나갔어",
            "월급날이 칠일이야" to "월급날이 [날짜1]이야",
            "오일에 월급 들어와" to "[날짜1]에 월급 들어와",
            "보험은 유월 육일에 나가" to "보험은 [날짜1]에 나가",
            "보험은 시월 이십사일에 나가" to "보험은 [날짜1]에 나가",
            "이십오 일에 통신비 나가" to "[날짜1]에 통신비 나가",
        )) assertEquals(masked, mask(text)?.text, text)
        // 바꾼 날짜는 말한 그날이다.
        val plan = entries("보험 구만원 시월 이십사일에 나가", code("add", "bill", "보험", date = "날짜1"))!!.single() as Entry.Charge
        assertEquals(90_000L to 24, plan.amount to plan.day)
        // 숫자가 아닌 말은 그대로 둔다. 가리면 물을 수 있는 말까지 막힌다.
        for (text in listOf("이만하면 구독이 적당한가", "이만큼이나 나갔나", "오만가지 구독이 다 있네", "친구만 보는 넷플릭스", "모바일천국 요새 어때", "일일이 적기 귀찮아",
            "엔진 오일 갈 때 됐나", "천천히 봐도 되는 구독 있나", "이 일 저 일로 바빠", "시월드 용돈"))
            assertFalse(mask(text)?.hides ?: true, text)
    }

    @Test fun anyOrderOfAmountsAndDatesIsHidden() {
        // 금액을 지운 자리와 날짜가 한 덩어리로 읽혀 앱이 멈춘 적이 있다.
        val amounts = listOf("60,600", "30만원", "만칠천원", "20달러", "$5.99", "1억2천")
        val dates = listOf("11월", "12월 5일", "3개월", "1년", "한 달", "6개월마다", "매달 5일", "내년 5월", "다음 달 3일", "말일", "2주 뒤", "연말")
        val marks = Regex("\\[(금액|날짜|숫자)[1-9]]")
        for (amount in amounts) for (date in dates + "월") for (other in dates) for (text in listOf(
            "$date $amount $other", "헬스장 $date ${amount}에 $other", "$date$amount", "$amount$date ${other}에", "$date, $amount $amount $other 나가"
        )) {
            val masked = runCatching { mask(text)?.text }.getOrElse { fail("$text: $it") }
            // "60,60011월"처럼 단위 없이 붙으면 어디까지 금액인지 알 수 없으므로 보내지 않는다.
            if (masked == null) assertTrue(amount.last().isDigit() && "$amount$date" in text, text)
            else assertFalse(marks.replace(masked, "").any { it.isDigit() }, "$text → $masked")
        }
    }

    @Test fun aSentenceWithAnythingLeftToHideStays() {
        for (text in listOf("110-234-567890으로 월세 50만원", "카드 1234567812345678 넷플릭스 5일", "공일공 일이삼사 오육칠팔 월세 50만원", "비밀번호는 a1b2c3"))
            assertNull(mask(text), text)
        // 통로가 맡지 않는 대화의 말은 가려서도 넘기지 않는다.
        assertNull(engine.mask("월급 300만원 매달 25일"))
        assertNotNull(engine.mask("월급 300만원 매달 25일", Reach.BOTH))
    }

    @Test fun thePhoneFillsInWhatWasSaid() {
        assertEquals(listOf<Entry>(Entry.Charge(null, "spotify", "Spotify Premium", "", false, 10_900, Currency.KRW, 17, 1, null, false)),
            entries("나 스포티파이 듣는데 매달 17일에 10900원 나가", code("add", "subscription", "스포티파이", date = "날짜1", every = "month")))
        val raised = entries("넷플릭스가 4천원 올랐더라", code("change", "subscription", "넷플릭스", change = "up"))!!.single() as Entry.Charge
        assertEquals("n" to 17_500L, raised.id to raised.amount)
        // 금액을 말하지 않았으면 지어내지 않고 되묻는다.
        val asked = assertNotNull(engine.fill(mask("왓챠 매달 3일에 나가")!!, listOf(code("add", "subscription", "왓챠", amount = "none", date = "날짜1", every = "month"))))
        assertEquals(emptyList(), asked.reply.cards)
        assertEquals(Slot.AMOUNT, (asked.topic as Topic.Talk).slot)
    }

    @Test fun anAnswerThatDoesNotMatchTheSentenceIsThrownAway() {
        val text = "왓챠 9900원 매달 3일"
        for (bad in listOf(code("add", "subscription", "티빙"), code("add", "subscription", "왓챠", amount = "금액2"), code("add", "subscription", "왓챠", date = "날짜2"),
            code("add", "subscription", "[항목1]"))) assertNull(entries(text, bad), bad.toString())
        // 하나라도 틀리면 나머지도 쓰지 않는다.
        assertNull(entries(text, code("add", "subscription", "왓챠", date = "날짜1"), code("add", "subscription", "티빙")))
        assertNull(entries(text))
        for (bad in listOf(listOf("pay", "bill", "금액1", "none"), listOf("add", "stock", "금액1", "none"), listOf("add", "bill", "9900", "none"), listOf("add", "bill", "금액7", "none"), listOf("add", "bill", "금액1", "3일")))
            assertNull(RecordCode.of(bad[0], bad[1], "왓챠", bad[2], "set", bad[3], "none", false), bad.toString())
    }

    @Test fun anotherItemNeverOverwritesARecord() {
        // 대출 잔액 600만원을 이자 21만원으로 바꾸면 안 된다.
        val interest = entries("전세 대출 이자가 매달 17일에 21만원씩 나가", code("add", "bill", "[항목1]", date = "날짜1", every = "month"))!!.single() as Entry.Charge
        assertEquals(Triple(null, "전세 대출 이자", 210_000L), Triple(interest.id, interest.name, interest.amount))
        val savings = entries("적금 하나 더 들었어 25만원씩 매달 21일", code("add", "savings", "적금", date = "날짜1", every = "month"))!!.single() as Entry.Plan
        assertEquals(null to 250_000L, savings.id to savings.amount)
        for (text in listOf("적금 하나 더 들었어 25만원씩 매달 21일", "월급 말고 주거 보조금이 매달 15일에 20만원 따로 들어와"))
            assertNull((engine.respond(text, null).reply.cards.single().entry as Entry.Plan).id, text)
        // 갚은 돈은 그 대출에서 뺀다. 바깥에서 종류를 잘못 골라도 같다.
        val repaid = entries("전세 대출 백만원 갚았다 그만큼 줄여라", code("change", "subscription", "[항목1]", change = "down"))!!.single() as Entry.Asset
        assertEquals("전세 대출" to 5_000_000L, repaid.before to repaid.amount)
    }

    @Test fun aSingleExpenseIsNotRecordedAsARegularPayment() {
        for (text in listOf("오늘 도시락이랑 커피 사먹는데 만이천원 씀", "어제 기름값만 이십삼만원 들었다", "조카 돌반지 사느라 어제 58만원 나갔어요", "요즘 같은 때 천만원이 있으면 예금이 낫습니까 주식이 낫습니까"))
            assertEquals(emptyList(), engine.respond(text, null).reply.cards, text)
    }
}
