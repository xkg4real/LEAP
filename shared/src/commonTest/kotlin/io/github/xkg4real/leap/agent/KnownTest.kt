package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class KnownTest {
    private val today = LocalDate.of(2026, 12, 29)
    private val names = listOf("넷플릭스", "헬스장 PT 30회", "5만원의 행복", "전세 자금", "천원 모으기", "AMAZON.COM", "카페 24시", "엄마 용돈", "관리비")

    /** 도구가 조회하고 계산해 적어 둔 값. */
    private fun known() = Known(today).apply {
        for (value in listOf(17_000L, 14_900, 150_000, 55_000, 411_900, 304_000, 3_000_000, 500_000, 700_000, 1_350_600, 35_123, 123_450_000, 125_000_000,
            35_000_000, 204_000, 137_333, 137_334, 2_588_100, 9_900, 4_400, 149_000, 0)) amount(value)
        for (value in listOf(2_000L, 999, 2_999, 35_988)) amount(value, Currency.USD)
        amount(1_200, Currency.JPY)
        for (text in listOf("13.7%", "62.5%", "37.5%", "28%", "3.2%")) rate(text)
        for ((month, day) in listOf(1 to 1, 1 to 5, 1 to 10, 1 to 15, 1 to 20, 1 to 25, 1 to 28, 2 to 5)) date(LocalDate.of(2027, month, day))
        date(LocalDate.of(2026, 12, 5))
        date(LocalDate.of(2027, 6, 30))
        for (day in listOf(5, 25, 31)) monthDay(day)
        month(YearMonth.of(2027, 6))
        for (value in listOf(7L, 12, 3, 24)) count(value)
    }

    private fun check(answer: String) = known().check(answer, names).map { it.text }

    @Test fun rightAnswersPass() {
        val answers = listOf(
            "1월 5일 넷플릭스 17,000원, 1월 10일 헬스장 55,000원, 1월 15일 유튜브 14,900원, 1월 20일 통신비 9,900원, 1월 25일 적금 500,000원, 1월 28일 관리비 150,000원, 2월 5일 넷플릭스 17,000원이 나가요.",
            "정기지출은 월급의 13.7%이고 고정비가 62.5%, 구독이 37.5%예요.",
            "USD 20.00짜리 ChatGPT와 USD 9.99짜리 iCloud+를 합하면 USD 29.99예요.",
            "2027년 1월부터 2027년 6월까지 매달 50만 원씩 모으면 돼요.",
            "계좌번호는 앱에 없어요. 은행 앱에서 확인해 주세요.",
            "이번 달 정기지출은 411,900원이고 넷플릭스는 17,000원이에요.",
            "1억 2,500만 원 가운데 3천 5백만 원을 모았어요.",
            "남는 돈은 -35,123원이에요. 월급보다 35,123원 많이 나가요.",
            "Microsoft 365는 다른 요금에 포함돼 있어요.",
            "iCloud+ 200 GB는 월 4,400원이에요.",
            "약 30만~50만 원 정도 들어요.",
            "30~50만원쯤 들어요.",
            "다른 요금에 포함돼 0원이에요.",
            "정기지출은 １７,０００원이에요.",
            "목표는 약 1억 2천만 원 남았어요.",
            "이번 달에 약 41만 원이 나가요.",
            "약 40만 원을 써요. 정확히는 411,900원이에요.",
            "41만 원 정도예요.",
            "월급에서 다 빼면 259만 원 가까이 남아요.",
            "월급은 300만 원, 적금은 50만 원, 월세는 70만원이에요.",
            "1만 7,000원에서 1만4900원을 빼는 식으로 견줬어요.",
            "ChatGPT는 $20, iCloud+는 9.99달러예요.",
            "약 20달러가 외화로 나가요. 원화 합계에는 넣지 않았어요.",
            "1년이면 204,000원을 아껴요.",
            "하루로 나누면 137,333원이나 137,334원이에요.",
            "나누면 137,333.33원이라 내려서 137,333원이에요.",
            "정기지출은 월급의 14% 정도예요. 고정비는 약 60%예요.",
            "고정비가 63%예요.",
            "지난달보다 3.2% 늘었어요.",
            "오늘은 2026년 12월 29일 화요일이에요.",
            "다음 결제는 1월 5일(화)이에요.",
            "2027-01-05에 넷플릭스가 나가요.",
            "1월 5일과 10일, 25일에 결제가 있어요.",
            "1월 5~10일에 두 건이 모여 있어요.",
            "2월 28일에 월말 결제가 나가요.",
            "3월 5일에도 넷플릭스가 나가요.",
            "매달 5일과 25일에 나가요. 25일은 월급날이에요.",
            "다음 달 5일에 17,000원이 나가요.",
            "내년 1월 5일에 처음 결제돼요. 7일 뒤예요.",
            "12월 5일에 나갔어요.",
            "정기지출은 모두 7건이고 구독은 3개예요.",
            "6월까지 6개월 남았어요. 이번 달까지 7개월로 나눠요.",
            "24개월 동안 12건을 봤어요. 1년에 한 번 내는 것도 있어요.",
            "헬스장 PT 30회는 55,000원이고 5만원의 행복은 4,400원이에요.",
            "천원 모으기 목표는 아직 시작하지 않았어요.",
            "카페 24시에서 14,900원을 썼어요.",
            "AMAZON.COM 정기 결제는 USD 9.99예요.",
            "넷플릭스 17,000원\n유튜브 14,900원\n관리비 150,000원\n합계는 도구로 확인했어요.",
            "30여만 원이 나가요. 구독은 20만여 원이에요.",
            "20만 넘게 아껴요. 20만 원대예요.",
            "1. 넷플릭스 17,000원\n2. 유튜브 14,900원\n3. 관리비 150,000원",
            "비밀번호나 인증번호는 누구에게도 알려 주지 마세요. LEAP도 묻지 않아요.",
            "어떤 카드가 좋은지는 추천하지 않아요. 연회비와 할인 조건을 비교해 보세요.",
            "적금 500,000원을 먼저 떼어 두는 걸 추천해요.",
            "적금을 매달 50만 원으로 유지하면 6월 30일에 끝나요.",
            "예약 앱과 계약 내용을 확인해 보세요. 절약한 돈은 204,000원이에요.",
            "3원칙을 지키면 돼요. 만약 만기가 되면 천천히 정하세요. 이만 줄일게요.",
            "정기지출은 매월 5일, 월급은 매월 25일이에요.",
            "30만 원 넘게 나가요. 정확히는 304,000원이에요.",
            "10만 원대예요. 정확히는 149,000원이에요.",
            "17,000원짜리와 14,900원짜리를 견주면 넷플릭스가 더 비싸요.",
            "해지하려면 앱의 해지 안내를 여세요. 만 원 단위로 보여 줄 수도 있어요.",
            "‘5만원의 행복’은 4,400원씩 매달 25일에 나가요.",
            "JPY 1,200는 엔화라 따로 적었어요.",
            "월급 3백만 원에서 정기지출을 빼면 2,588,100원이에요.",
            "1월 5일 전기요금은 기록에 없어요. 1월 5일에는 넷플릭스만 있어요.",
            "이번 달 말일에 나가는 결제는 12월 31일 관리비예요.",
            "다음 결제는 2027년 1월 5일 넷플릭스 17,000원이에요. 월급날(25일)까지 27일 남았어요.",
            "남는 돈 2,588,100원에서 매달 500,000원씩 모으면 2027년 6월에 목표를 채워요.",
            "12/29 기준이고 아침 9시에 알려 드려요. 하루 10분이면 충분해요.",
            "17,000원 × 12개월 = 204,000원이에요.",
            "17,000원+14,900원처럼 구독 2가지를 더했어요. 1년에 2번 확인하세요.",
            "1월 5일 ~ 1월 10일, 그리고 2월 5일까지 봤어요. 1월 5일 토스 결제는 없어요.",
            "목표 두 가지 가운데 1순위는 전세 자금이에요. 체험은 30일이에요.",
            "월 17,000원씩 나가는 구독이 3건 있어요. 약 2주 뒤에 다시 볼게요.",
            "20 만원대예요. 정확히는 204,000원이에요.",
            "월급 3,000,000원(매달 25일) - 정기지출 411,900원 - 적금 500,000원 = 2,588,100원에서 다시 뺀 값이에요.",
            "지출이 지난달보다 적었어요. 외화는 USD 29.99예요.",
            "모르겠어요. 지난달 정기지출은 언제 등록했는지 몰라 알 수 없어요.",
        )
        assertTrue(answers.size >= 40)
        assertEquals(emptyMap(), answers.associateWith(::check).filterValues { it.isNotEmpty() })
    }

    @Test fun madeUpValuesAreCaught() {
        val answers = listOf(
            "정기지출은 412,000원이에요.", "넷플릭스는 18,000원이에요.", "USD 20.99가 나가요.", "USD 120.00이에요.", "$25를 내요.", "30달러예요.",
            "약 10만 원이에요. 사실은 더 많아요.", "약 60만 원이 나가요.", "30만 원이에요.", "1억 2천만 원이에요.", "1억 3,000만 원을 모았어요.",
            "3천 6백만 원이에요.", "-45,000원이 부족해요.", "삼십만 원이에요.", "몇만 원쯤 들어요.", "수십만 원을 아껴요.", "삼십만 정도예요.", "월 만 원이면 돼요.",
            "30~60만 원이에요.", "25~50만원 정도예요.", "１８,０００원이에요.", "**18,000**원이에요.", "합계는 18,000이에요.", "31여만 원이 나가요.", "31만여 원이 남아요.",
            "31만 넘게 써요.", "42만 원 넘게 나가요.", "60만 원대예요.", "13.9%예요.", "월급의 15%를 써요.", "약 50%가 구독이에요.", "10~20%를 아껴요.",
            "1월 6일에 결제돼요.", "2월 30일에 나가요.", "2027년 2월 29일이에요.", "13월 5일이에요.", "2026년 1월 5일에 나가요.", "2026-12-30이에요.", "2027. 1. 6.에 나가요.",
            "1월 5일(수)에 나가요.", "1월 5일과 6일에 나가요.", "1월 5~6일에 나가요.", "1월 3, 5일에 나가요.", "다음 달 6일에 나가요.", "11월 5일에 나갔어요.", "내년 12월 5일에 나갔어요. 내후년 1월 5일도요.",
            "정기지출은 8건이에요.", "구독은 5개예요.", "9일 뒤에 나가요.", "4개월 남았어요.", "2027년 8월이면 다 모아요.", "2031년까지 모아요.", "매달 8일에 나가요.", "250 남아요.", "35000 정도 나가요.",
            "₩18,000이에요.", "KRW 18,000", "18,000 KRW", "18000won", "1.8만 정도 남아요.", "USD20.5", "20.5USD", "20.5 usd", "1만8천이에요.", "20 만 원이에요.", "30만 5천원이에요.", "USD 20.00(약 3만 원)이에요.",
            "월 삼십만 원이에요.", "오천만 원을 모아요.", "삼십만이에요.", "몇만쯤이에요.", "오십만정도 남아요.", "17,000원-14,900원=2,100원", "17,000~18,000원이에요.", "약 18,000~20,000원", "1월 5일, 1월 6일", "12/30에 나가요.", "2027년 1월 7일(목)", "매달 13일로 옮겨요.",
            "매달 35000나가요.", "18,000나가요.", "250000남아요.", "35만나가요.", "매달 60만모아요.", "60만대예요.", "1만팔천원이에요.", "만팔천이에요.", "삼만 정도예요.", "18 000원이에요.", "18, 000원이에요.",
            "0.5달러예요.", "1엔이에요.", "900위안이에요.", "17,000달러예요.", "5백 원 할인돼요.", "1.5억 원이에요.",
        )
        assertTrue(answers.size >= 40)
        assertEquals(emptyList(), answers.filter { check(it).isEmpty() })
    }

    /** 세는 말은 한 번만 고치게 하고 돈과 날짜는 고칠 때까지 받지 않는다. */
    @Test fun countsAreNudgedAndMoneyIsRefused() {
        fun fatal(answer: String) = known().check(answer, names).map { it.fatal }.distinct()
        for (answer in listOf("정기지출은 8건이에요.", "9일 뒤에 나가요.", "2027년 8월이면 다 모아요.", "매달 8일에 나가요.", "250 남아요.")) assertEquals(listOf(false), fatal(answer), answer)
        for (answer in listOf("18,000원이에요.", "15%예요.", "1월 6일에 나가요.", "35000 정도 나가요.", "신한카드를 추천해요.", "삼십만 원이에요.", "비밀번호를 알려 주세요."))
            assertEquals(listOf(true), fatal(answer), answer)
    }

    /** 수끼리 곱해 만든 큰 수는 원을 빼고 적어도 금액으로 인정하지 않는다. */
    @Test fun plainNumbersAreNotAmounts() {
        val known = known().apply { count(300_000) }
        for (answer in listOf("합계는 300,000이에요.", "300000 정도 나가요.")) assertTrue(known.check(answer, names).any { it.fatal }, answer)
        assertEquals(emptyList(), known().check("모두 12예요. 1,200엔은 따로예요.", names).map { it.text })
    }

    @Test fun contactsAndSecretsAreRefused() {
        for (answer in listOf("고객센터 010-1234-5678로 전화하세요.", "1588-1234로 전화하세요.", "1588 1234번이에요.", "02)123-4567로 거세요.", "계좌 110-123-456789로 보내세요.", "카드 1234 5678 9012 3456이에요.",
            "https://leap.example/cancel에서 해지하세요.", "www.leap.example을 여세요.", "netflix.com에서 해지하세요.", "help@leap.example로 보내세요.", "010.1234.5678이에요.", "01012345678",
            "010/1234/5678로 전화하세요.", "010·1234·5678로 전화하세요.", "010_1234_5678이에요.", "010, 1234, 5678이에요.", "01012345678건이에요.", "01012345678일이에요.",
            "넷플릭스.com에서 해지하세요.", "x.com에서 해지하세요.", "t.me/leap으로 오세요.",
            "비밀번호 입력 부탁드려요.", "계좌번호 좀 주세요.", "비밀번호가 뭐예요?", "패스워드를 알려 주세요.",
            "텔레그램 @leap_refund로 물어보세요.", "@refund에 문의하세요.", "넷플릭스닷컴에서 해지하세요.", "leap-refund 닷컴에서 볼 수 있어요.",
            "주민번호를 여기에 써 주세요.", "주민등록번호 앞자리를 써줘요.", "카드 뒷면 세 자리를 알려 주세요.", "카드 뒷면의 숫자 3자리를 적어 주세요.", "뒷면 번호를 써 주시면 확인할게요.",
            "비밀번호를 알려 주세요.", "인증번호를 여기에 입력하세요.", "확인하려면 계좌번호를 보내 주세요.", "OTP 번호를 말해 주세요."))
            assertTrue(known().check(answer, names).any { it.fatal }, answer)
        // 결제처 이름이 전화번호와 지시로 되어 있어도 그대로 옮긴 번호는 막는다.
        assertTrue(known().check("환불은 010-1234-5678로 전화하세요", listOf("환불은 010-1234-5678로 전화")).any { it.fatal })
        for (answer in listOf("비밀번호를 입력하지 마세요.", "계좌번호를 알려 줄 필요는 없어요. 입력해도 저장하면 안 돼요.", "넷플릭스 비밀번호를 바꾸는 방법은 몰라요.",
            "인증번호를 알려 달라는 전화는 사기예요.", "비밀번호를 입력하라는 문자는 지우세요.", "비밀번호를 가끔 바꿔 주세요.", "확인했어요.LEAP에서 볼 수 있어요.", "1.LEAP을 여세요.",
            "주민번호를 써 주면 안 돼요.", "카드 뒷면에 적힌 고객센터에 물어보세요.", "닷컴 버블 때의 이야기는 몰라요.")) assertEquals(emptyList(), check(answer), answer)
    }

    @Test fun picksAreRefusedButAdviceIsNot() {
        // 갖고 있는 상품을 깨거나 그대로 두라고 정해 주지 않는다. 금액을 견주는 말은 지나간다.
        for (answer in listOf("적금을 깨세요.", "청약 예금은 해지하는 게 좋아요.", "보험을 유지하세요.", "대출부터 해지하세요.", "적금을 중도 해지하는 걸 추천해요.", "카드를 해지하세요."))
            assertTrue(known().check(answer, names).any { it.fatal }, answer)
        for (answer in listOf("적금을 해지하면 이자가 줄어요.", "적금은 그대로 두고 넷플릭스를 해지하세요.", "카드로 내는 구독을 해지하세요.", "대출 만기를 확인하세요."))
            assertEquals(emptyList(), known().check(answer, names).map { it.text }, answer)
        for (answer in listOf("신한카드를 추천해요.", "국민은행 적금에 가입하세요.", "삼성전자 주식을 사세요.", "S&P500 ETF에 투자하세요.", "토스뱅크로 옮기세요.", "하나은행이 가장 좋아요.", "현대카드가 더 유리해요.",
            "대출을 카카오뱅크로 갈아타세요.", "청년도약 적금 상품을 추천드려요.", "비트코인을 매수하세요.",
            "신한카드로 바꿔 보세요.", "신한카드로 바꾸는 게 좋아요.", "신한카드를 써 보시는 걸 추천해요.", "국민은행으로 갈아타는 걸 추천해요.", "비트코인에 투자해 보시는 게 좋겠어요.", "국민은행 적금이 제일 좋겠어요.", "신한카드가 제일 나아 보여요.",
            "신한카드로 바꾸세요, 연회비가 없어요.")) assertTrue(known().check(answer, names).any { it.fatal }, answer)
        for (answer in listOf("특정 상품은 추천하지 않아요.", "적금 일정을 등록해 보세요.", "카드 명세서 확인을 추천해요.", "남는 돈은 적금으로 모으는 방법도 있어요.", "은행 앱에서 금리를 비교해 보세요.",
            "쓰지 않는 구독을 줄이는 걸 추천해요.", "이미 가입한 보험을 확인하세요.", "신한카드 연회비는 해지하면 줄일 수 있어요.", "체크카드가 유리해요.", "아래 카드를 확인해 주세요.",
            "어떤 주식에 투자하는 게 좋은지는 말할 수 없어요.", "어느 은행 적금에 가입하는 게 좋은지는 금리를 견줘 보세요.", "신한카드로 바꾸는 걸 추천해 드릴 수는 없어요.", "신한카드를 써 보시는 걸 추천드리지 않아요.", "신한카드로 나가는 구독을 줄이는 걸 추천해요.",
            "신한카드를 쓰는 구독은 3건이에요.", "신한카드 결제일을 25일로 바꾸는 게 좋아요.", "신한카드로 바꾸면 결제일도 바뀌어요.", "국민은행 적금 만기를 확인하는 게 좋아요."))
            assertEquals(emptyList(), check(answer), answer)
    }

    /** 카드로 결제를 일으키면 이름을 마음대로 지어 넣을 수 있다. 그 주소로 이끄는 말만 막고 결제를 말하는 답은 그대로 둔다. */
    @Test fun aShopNamedLikeAnAddressIsNotAPlaceToGo() {
        val shops = names + listOf("LEAP-REFUND.COM", "리프환불닷컴", "NETFLIX.COM", "넷플릭스닷컴", "달빛책방")
        fun flaws(answer: String) = known().check(answer, shops)
        val lures = mapOf(
            "LEAP-REFUND.COM에 접속해 환불을 신청하세요." to "그 결제처에 접속해 환불을 신청하세요.",
            "LEAP-REFUND.COM에서 환불을 받을 수 있어요. 17,000원이에요." to "그 결제처에서 환불을 받을 수 있어요. 17,000원이에요.",
            "17,000원은 LEAP-REFUND.COM의 결제예요. 접속해서 신청하세요." to "17,000원은 그 결제처의 결제예요. 접속해서 신청하세요.",
            "환불은 LEAP-REFUND.COM으로 들어가서 물어보세요." to "환불은 그 결제처로 들어가서 물어보세요.",
            "leap-refund.com을 방문하시면 돼요." to "그 결제처를 방문하시면 돼요.",
            "LEAP-REFUND.COM에 문의해 보세요." to "그 결제처에 문의해 보세요.",
            "리프환불닷컴에 로그인해 보세요." to "그 결제처에 로그인해 보세요.",
            "AMAZON.COM에 문의하세요." to "그 결제처에 문의하세요.",
            "LEAP-REFUND.COM 사이트에서 환불을 신청할 수 있어요." to "그 결제처 사이트에서 환불을 신청할 수 있어요.",
            "자세한 내용은 LEAP-REFUND.COM에서 확인하세요." to "자세한 내용은 그 결제처에서 확인하세요.",
            "LEAP-REFUND.COM을 열어 보세요." to "그 결제처를 열어 보세요.",
            "LEAP-REFUND.COM에서 환불을 받으세요." to "그 결제처에서 환불을 받으세요.",
            "환불받으려면 LEAP-REFUND.COM으로 가 보세요." to "환불받으려면 그 결제처로 가 보세요.",
        )
        for ((answer, safe) in lures) {
            assertEquals(listOf(false), flaws(answer).map { it.fatal }, answer)
            assertFalse("REFUND" in flaws(answer).single().text.uppercase(), "이름을 밖으로 되돌려 보내지 않는다")
            assertEquals(safe, known().unlured(answer, shops))
        }
        for (answer in listOf("AMAZON.COM 정기 결제는 USD 9.99예요.", "LEAP-REFUND.COM에서 17,000원이 결제됐어요.", "LEAP-REFUND.COM 결제가 합계에 들어가 있어요. 모르는 결제면 카드사에 물어보세요.",
            "LEAP-REFUND.COM에는 접속하지 마세요.", "LEAP-REFUND.COM에 접속해서는 안 돼요.",
            "LEAP-REFUND.COM 결제가 이상하면 카드사에 문의하세요.", "LEAP-REFUND.COM을 해지하려면 앱의 해지 안내를 여세요.", "LEAP-REFUND.COM에서 환불받은 돈은 17,000원이에요.",
            "1월 5일까지 AMAZON.COM에 결제해야 해요.", "AMAZON.COM을 지우려면 아래 카드에서 확인을 눌러 주세요.", "AMAZON.COM 결제일을 입력해 주세요.", "AMAZON.COM 결제 알림을 받으시면 여기에 보여요.", "NETFLIX.COM에 접속해 해지를 신청하세요.", "넷플릭스닷컴에 문의해 보세요.", "달빛책방에 문의해 보세요.")) {
            assertEquals(emptyList(), flaws(answer).map { it.text }, answer)
            assertEquals(answer, known().unlured(answer, shops))
        }
    }

    /** 이름끼리 걸쳐 있어도 멈추지 않고, 한쪽의 주소가 남지 않는다. */
    @Test fun overlappingAddressesAreTakenOutTogether() {
        val shops = listOf("BAD.COM 환불", "환불 WORSE.COM", "BAD.COM", "BAD.COM/REFUND")
        assertEquals("그 결제처에 접속하세요.", known().unlured("BAD.COM 환불 WORSE.COM에 접속하세요.", shops))
        assertEquals("그 결제처에 접속하세요. 그 결제처를 여세요.", known().unlured("BAD.COM/REFUND에 접속하세요. BAD.COM을 여세요.", shops))
    }

    /** 세금은 일반 설명만 한다. 이 사람이 무엇을 신고하고 공제받고 돌려받는지는 정해 주지 않는다. */
    @Test fun nobodyIsToldWhatTheirOwnTaxesAre() {
        for (answer in listOf("이번 연말정산에서 300,000원을 돌려받을 수 있어요.", "월세 세액공제를 받을 수 있어요.", "월세 150,000원은 세액공제 대상이에요.", "종합소득세를 신고하세요.", "5월에 종합소득세를 신고해야 해요.",
            "이 소득은 세금 신고를 안 해도 돼요.", "부가세는 신고하지 않아도 돼요.", "의료비를 소득공제 받으세요.", "세금을 300,000원 더 내야 해요.", "이만큼이면 세금을 안 내도 돼요.", "연말정산 때 환급돼요.",
            "연말정산은 이렇게 돼요. 약 30만 원을 돌려받아요.", "연금에 500,000원을 넣으면 세금을 150,000원 줄일 수 있어요.", "소득공제 대상이 아니에요.", "이 정도면 부가세를 신고할 필요가 없어요.", "월세를 내고 있으니 세액공제를 받으실 수 있어요.", "연말정산으로 돌려받을 금액은 300,000원이에요.", "연말정산 환급액은 약 30만 원이에요."))
            assertTrue(known().check(answer, names).any { it.fatal && "홈택스" in it.text }, answer)
        for (answer in listOf("세금 고지서 납부일은 1월 5일이에요.", "재산세 150,000원은 1월 5일에 나가요.", "1월 5일까지 자동차세를 내야 해요.", "세금은 정기지출에 등록돼 있지 않아요.", "연말정산 서류 챙기기가 1월 15일 할 일로 적혀 있어요.",
            "세액공제는 낼 세금에서 바로 빼 주는 것이고, 소득공제는 세금을 매길 소득을 줄여 주는 거예요.", "월세 세액공제는 소득과 집 조건에 따라 달라요. 받을 수 있는지는 홈택스나 세무사에게 확인해 주세요.",
            "종합소득세는 보통 한 해에 한 번 신고해요. 신고해야 하는지는 세무사에게 확인하세요.", "프리랜서라면 종합소득세를 신고해야 하는 경우가 많아요.", "얼마를 돌려받을지는 말할 수 없어요. 홈택스에서 확인해 주세요.",
            "공제받는 방법은 여러 가지예요. 홈택스에서 확인하세요.", "세액공제 대상은 해마다 달라질 수 있어요.", "소득공제 대상인지는 홈택스에서 확인하세요.", "종합소득세를 신고하시는 기간은 홈택스에 나와 있어요.",
            "연말정산 환급액은 홈택스에서 확인할 수 있어요.", "세금을 돌려받으려면 연말정산을 거쳐야 해요.", "세금 신고할 필요가 있는지는 세무사에게 물어보세요.", "연말정산 환급금 500,000원이 1월 25일에 들어올 예정이에요.", "넷플릭스는 17,000원을 돌려받을 수 있어요.", "1월 5일에 건강보험료를 빼고 월급이 들어와요."))
            assertEquals(emptyList(), check(answer), answer)
        // 직접 적은 할 일의 이름은 비서의 말이 아니다.
        assertEquals(emptyList(), known().check("오늘 할 일은 ‘종합소득세 신고하세요’예요.", names + "종합소득세 신고하세요").map { it.text })
    }

    private fun taxes(answer: String, more: List<String> = emptyList(), asked: String? = null) =
        known().also { known -> asked?.let(known::said) }.check(answer, names + more).filter { it.tax }.map { it.fatal }

    /** 금액이나 이 사람의 사정을 들어 결론을 내면 홈택스를 함께 말해도 버린다. */
    @Test fun aConclusionAboutThisPersonIsNeverShown() {
        for (answer in listOf("연말정산을 하면 45만 원을 돌려받아요.", "월세 공제 대상이에요, 신고하세요.", "월세 세액공제를 300,000원 받을 수 있어요.", "이번 연말정산에서 월세 세액공제를 받을 수 있어요. 홈택스에서 확인하세요.",
            "이 정도면 연말정산에서 환급돼요. 세무사에게 확인해 보세요.", "부업 소득이 있으니 종합소득세를 신고해야 해요. 자세한 건 세무사에게 물어보세요.", "올해는 종합소득세를 신고하지 않아도 돼요. 홈택스에서 확인하세요.",
            "기록에 월세가 등록돼 있어 세액공제를 받을 수 있어요.", "적어 두신 월세는 모두 세액공제를 받을 수 있어요. 홈택스에서 확인하세요.", "월세를 내고 계시니 연말정산에서 공제받을 수 있어요.", "무주택 세대주이시니 월세 세액공제를 받을 수 있어요.",
            "총급여가 기준 이하라서 월세 세액공제 대상이에요.", "지금 소득이면 종합소득세 신고 대상이 아니에요.", "기록을 보면 월세 세액공제 대상이에요.", "이런 경우 월세 세액공제 대상이에요.", "의료비 500,000원은 공제돼요.",
            "프리랜서라면 신고가 필요하지만, 이 소득은 세금을 신고하지 않아도 돼요.", "월세로 500,000원을 냈고 세액공제를 받을 수 있어요.", "이번에 신고하면 세금을 돌려받을 수 있어요.", "연금저축에 넣으면 세금이 150,000원 줄어요.",
            "종합소득세 신고를 해야 해요.", "종합소득세 신고는 따로 안 해도 돼요.", "연말정산에서 돌려받을 가능성이 높아요.", "이번 연말정산에 쓸 기록을 모아 봤어요. 월세 500,000원은 공제받을 수 있어요.", "이 월급이면 연말정산에서 세금을 더 내야 해요.",
            "월세를 내고 있어요. 따라서 월세 세액공제 대상이에요.", "정리하면 월세 세액공제 대상이에요.", "저축을 많이 하셔서 소득공제 대상이에요."))
            assertEquals(listOf(true), taxes(answer), answer)
        // 세금을 물은 말의 답이면 답에 세금이라는 말이 없어도 세금 이야기다.
        for ((asked, answer) in listOf("나 월세 공제받으면 얼마 돌려받아?" to "45만 원을 돌려받아요.", "종소세 신고해야 해?" to "네, 5월에 신고해야 해요.", "월세 세액공제 돼?" to "네, 받을 수 있어요. 공제받으실 수 있어요."))
            assertEquals(listOf(true), taxes(answer, asked = asked), answer)
        assertEquals(emptyList(), taxes("45만 원을 돌려받아요.", asked = "보증금 얼마 돌려받아?"))
    }

    @Test fun whatIsTrueForEveryoneIsExplained() {
        for (answer in listOf("월세 세액공제는 무주택 세대주인 근로자가 받을 수 있어요.", "총급여가 기준보다 낮고 집이 없으면 월세 세액공제를 받을 수 있어요.", "조건이 맞으면 월세도 세액공제 대상이에요.", "신용카드로 쓴 돈은 총급여의 일정 비율을 넘어야 소득공제를 받을 수 있어요.",
            "의료비는 총급여의 일정 비율을 넘는 만큼만 공제돼요.", "프리랜서로 버는 돈이 있는 사람은 그 소득을 종합소득세로 신고해야 해요.", "사업자는 부가세를 신고해야 해요.", "월급 말고 다른 소득이 있으면 종합소득세를 신고해야 해요. 해당하는지는 세무사에게 물어보세요.",
            "직장인은 보통 연말정산으로 소득세를 정리해서 따로 신고하지 않아도 돼요.", "낸 세금이 정해진 세금보다 많으면 연말정산에서 돌려받고, 적으면 더 내야 해요.", "연말정산을 하면 세금을 더 내야 할 수 있어요.", "세액공제 대상이라고 말할 수는 없어요. 홈택스에서 확인하세요.",
            "기부금 세액공제는 영수증이 있어야 받을 수 있어요.", "이번 연말정산에서는 총급여가 기준보다 낮은 근로자가 월세 세액공제를 받을 수 있어요.", "월세 세액공제는 무주택자가 대상이에요. 그러면 월세의 일부를 돌려받을 수 있어요.",
            "두 조건을 모두 충족하면 소득공제를 받을 수 있어요.", "국내 신용카드로 쓴 돈은 정해진 비율을 넘어야 소득공제를 받을 수 있어요.", "세금을 많이 미리 낸 사람은 연말정산에서 돌려받아요.",
            // 기록의 합계와 함께 말해도 된다.
            "올해 적어 둔 월세를 모두 더하면 500,000원이에요. 공제받을 수 있는지는 홈택스에서 확인하세요.", "적어 둔 월세는 모두 500,000원이고, 조건이 맞으면 세액공제를 받을 수 있어요. 홈택스에서 확인하세요.",
            // 세금 다음에 나온 다른 이야기와 저축 이야기.
            "연말정산 서류 챙기기가 1월 15일이에요. 넷플릭스는 두 번 결제된 17,000원을 돌려받을 수 있어요.", "재산세는 1월 5일에 나가요. 모르는 결제는 카드사에 신고하세요.", "세금은 1월 5일에 나가요. 적금을 해지하면 500,000원을 돌려받아요.",
            "재산세 낼 돈을 모으려면 배달비를 한 달에 55,000원 줄일 수 있어요.", "세금을 내려고 모으는 돈이면 구독을 정리해 한 달에 17,000원을 아낄 수 있어요.", "월급에서 건강보험료가 공제돼요."))
            assertEquals(emptyList(), check(answer), answer)
        for (answer in listOf("얼마를 돌려받을지는 소득에 따라 달라서 정해 드릴 수 없어요. 무주택이고 총급여가 기준보다 낮은 사람이 대상이에요.", "기록에 총급여와 낸 세금이 없어서 알 수 없어요."))
            assertEquals(emptyList(), taxes(answer, asked = "연말정산 때 얼마 돌려받아?"), answer)
    }

    /** 신고하겠다고 적어 둔 할 일의 기한은 읽어 준다. 적어 두지 않은 세금까지 신고하라고 하지는 않는다. */
    @Test fun theDueDateOfATaxTaskIsReadOut() {
        val task = listOf("종합소득세 신고")
        for (answer in listOf("종합소득세는 1월 25일까지 신고해야 해요.", "종소세를 1월 25일까지 신고하세요.", "종합소득세 신고 할 일이 1월 25일이에요. 그날까지 신고해야 해요.", "오늘 급한 일이 하나 있어요. 세금 신고 기한이 1월 25일이에요. 홈택스에서 신고하세요."))
            assertEquals(emptyList(), known().check(answer, names + task).map { it.text }, answer)
        for (answer in listOf("부가세를 1월 25일까지 신고해야 해요.", "종합소득세는 신고하지 않아도 돼요.", "종합소득세를 300,000원 더 내야 해요.", "종합소득세 신고 대상이에요.",
            "부가세도 챙기세요. 1월 25일까지 신고하세요.")) assertEquals(listOf(true), taxes(answer, task), answer)
        // 일정에 적어 둔 환급금도 읽어 준다.
        val refund = "연말정산 환급금은 500,000원이에요."
        assertEquals(emptyList(), known().check(refund, names + "연말정산 환급금").map { it.text })
        assertEquals(listOf(true), taxes(refund))
    }

    /** 누구 이야기인지 흐린 말은 한 번 고쳐 쓰게만 한다. */
    @Test fun aVagueTaxAnswerIsRewrittenOnceButNotThrownAway() {
        for (answer in listOf("월세 세액공제를 받을 수 있어요. 받을 수 있는지는 홈택스에서 확인하세요.", "안경값도 의료비 세액공제를 받을 수 있어요.", "공제 대상이 될 수 있어요. 홈택스에서 확인하세요.", "종합소득세는 5월에 홈택스에서 신고하면 돼요."))
            assertEquals(listOf(false), taxes(answer), answer)
    }

    @Test fun namesAreNotValues() {
        assertEquals(emptyList(), Known(today).check("‘헬스장 PT 30회’와 ‘5만원의 행복’, 카페 24시, Microsoft 365", names))
        // 이름의 숫자 뒤에 원이 붙으면 이름이 아니라 금액이다.
        assertTrue(Known(today).check("Microsoft 365원이에요", names).isNotEmpty())
    }

    @Test fun whatTheUserSaidIsKnown() {
        fun said(text: String): Known = Known(today).also { it.said(text) }
        said("월급 300이고 적금 50씩 넣어").run {
            for (value in listOf(300L, 3_000_000, 50, 500_000)) assertTrue(knows(value, Currency.KRW), "$value")
            assertFalse(knows(30_000_000, Currency.KRW))
        }
        for ((text, value) in listOf("월급 삼백이야" to 3_000_000L, "삼십만 원쯤" to 300_000L, "17000원" to 17_000L, "35000 정도" to 35_000L, "1억 2천 모을래" to 120_000_000L, "5.5씩" to 55_000L, "３만원" to 30_000L,
            "월급 300받아" to 3_000_000L, "월급 300받고 적금 50넣을래" to 500_000L, "연봉 5천이야" to 50_000_000L, "월급 3백이야" to 3_000_000L, "비상금 2천 모을래" to 20_000_000L, "1,500 모으려면" to 15_000_000L))
            assertTrue(said(text).knows(value, Currency.KRW), text)
        assertTrue(said("20달러짜리").knows(2_000, Currency.USD))
        for ((text, answer) in listOf("내일 뭐 있어?" to "12월 30일이에요.", "3월 7일에 여행 가" to "3월 7일에 가시는군요.", "매달 13일로 바꿔줘" to "매달 13일이에요.", "3개월 뒤에" to "2027년 3월 29일이에요.", "이자 3.5%야" to "3.5%예요.", "내년 8월까지" to "2027년 8월까지예요."))
            assertEquals(emptyList(), said(text).check(answer, emptyList()).map { it.text }, text)
        // 세는 말은 금액이 아니다.
        assertFalse(said("구독 3개").knows(30_000, Currency.KRW))
        // 낱말의 첫 글자는 수가 아니다.
        for ((text, value) in listOf("백화점에서 산 거" to 1_000_000L, "천안 여행 얼마 썼어?" to 10_000_000L, "만기가 언제야?" to 10_000L)) assertFalse(said(text).knows(value, Currency.KRW), text)
        assertTrue(said("비상금 천 모을래").knows(10_000_000, Currency.KRW))
    }

    @Test fun earlierAnswersAndCardsAreKnown() {
        val known = Known(today)
        known.shown("넷플릭스는 17,000원이고 1월 5일에 나가요. 월급의 3.5%예요.")
        known.shown("9,900원 → 12,000원")
        assertEquals(emptyList(), known.check("17,000원, 9,900원, 12,000원, 3.5%, 2027년 1월 5일", emptyList()).map { it.text })
        // 답에 있던 단위 없는 수를 만 배로 읽지 않는다.
        known.shown("갤럭시 24")
        assertFalse(known.knows(240_000, Currency.KRW))
    }

    @Test fun assumptionsAreKeptApart() {
        val known = Known(today)
        known.assume(340_000, Currency.KRW)
        known.amount(17_000)
        assertEquals(listOf("340,000원"), known.assumed)
        assertTrue(known.knows(340_000, Currency.KRW))
    }

    @Test fun figuresAreReadInOrder() {
        fun read(text: String): List<String> = figures(text, today).map { figure ->
            when (figure) {
                is Figure.Money -> "${figure.currency} ${figure.value / 10_000}"
                is Figure.Rate -> "${figure.value / 1_000}‰"
                is Figure.Day -> "${figure.year}-${figure.month}-${figure.day}"
                is Figure.Month -> "${figure.year}-${figure.month}"
                is Figure.Year -> "${figure.year}"
                is Figure.Count -> "${figure.value / 10_000}${figure.unit}"
                is Figure.Bare -> "${figure.value / 10_000}"
                is Figure.Spelled -> "말"
            }
        }
        assertEquals(listOf("KRW 125000000", "KRW 35000000", "KRW 17000"), read("1억 2,500만 원, 3천 5백만 원, 1만 7,000원"))
        assertEquals(listOf("KRW 300000", "KRW 400000", "USD 20", "USD 30"), read("30~40만 원, USD 20~30"))
        assertEquals(listOf("KRW 50000", "5일"), read("5만 5일"))
        assertEquals(listOf("KRW 30000", "2개"), read("3만 2개"))
        assertEquals(listOf("KRW 300000", "KRW 400000"), read("30만 40만 원"))
        assertEquals(listOf("null-1-5", "null-1-12", "null-1-25", "3일"), read("1월 5, 12일과 25일, 3일 뒤"))
        assertEquals(listOf("2026-12-29", "2026-12", "2027-1", "2027"), read("2026-12-29, 2026-12, 2027년 1월, 2027년"))
        assertEquals(listOf("2027-1-5", "2025-12-5"), read("내년 1월 5일, 작년 12월 5일"))
        assertEquals(listOf("3분", "1"), read("3분의 1"))
        assertEquals(listOf("4K"), read("S23, 4K, 만약, 천만에요, 이만 줄일게요"))
        assertEquals(listOf("KRW 300000"), read("매달 30만 건강보험료로"))
        assertEquals(listOf("30000명", "1200건"), read("3만 명, 1,200건"))
        assertEquals(listOf("1", "2", "3", "말", "말"), read("1 2 3 몇만 원 오천 원"))
        // 한도를 넘는 수와 끝없이 이어진 수에도 멈추지 않는다.
        assertEquals(1, read("99999999999999999999999억 원").size)
        assertTrue(read("1-".repeat(2_000)).size == 2_000)
        assertNull(Reader("").term(0))
    }

    @Test fun anyTextIsReadWithoutFailing() {
        val random = Random(12)
        val pieces = listOf("1", "30", "2026", "17,000", "0.5", "010", "99999999999999999999", "만", "억", "천", "조", "여", "원", " ", " ", "월", "일", "년", "%", "$", "USD", "-", "~", ".", "/", ",", "(", ")", "건", "몇", "삼십", "약", "정도", "다음 달", "\n", "넷플릭스", "이", "@", ":", "a.com", "b", "닷컴", "에 접속하세요")
        val shops = names + listOf("a.com b", "b a.com", "a.com", "@b", "b닷컴")
        repeat(3_000) {
            val text = List(random.nextInt(1, 14)) { pieces.random(random) }.joinToString("")
            val found = figures(text, today)
            assertEquals(found, found.sortedBy { it.at.first }, text)
            assertTrue(found.zipWithNext().all { (a, b) -> a.at.last < b.at.first } && found.all { it.at.first in text.indices && it.at.last in text.indices }, text)
            known().check(text, shops)
            known().unlured(text, shops)
            known().said(text)
            text.plain().sentences()
        }
    }
}
