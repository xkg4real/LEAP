package io.github.xkg4real.leap.agent

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.Signal
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.json.JsonList
import io.github.xkg4real.leap.json.JsonObject
import io.github.xkg4real.leap.json.parseJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** 밖으로 나가는 글에서 계좌번호와 보내기로 하지 않은 결제처가 빠지는지. 이름은 모두 지어냈다. */
class CurtainTest {
    private val today = LocalDate.of(2026, 12, 29)
    private fun paid(shop: String?, merchant: String = "shop") = Payment("p-$shop", merchant, 15_000, today.toEpochDay(), 0, shop = shop)
    private fun gym(name: String, merchant: String = "", aliases: Set<String> = emptySet()) =
        Expense("gym-$name", name, 55_000, 5, service = "custom", merchant = merchant, aliases = aliases)

    private fun curtain(vararg shops: String, expenses: List<Expense> = emptyList(), plans: List<BankPlan> = emptyList(), signals: List<Signal> = emptyList(), tasks: List<String> = emptyList(), on: Boolean = false) =
        Curtain(AgentBook(Ledger(emptyList(), expenses, plans, tasks = tasks.map { CheckTask("t-$it", it, today.toEpochDay()) }), today, shops.map { paid(it) }, signals, share = Share(on)))

    @Test
    fun accountNumbersNeverLeave() {
        val curtain = curtain()
        for (text in listOf("110123456700 여기로 보내", "110-123-456700로 이체해줘", "110 123 456 700", "계좌번호 알려줘", "카드 1234567890123", "１１０１２３４５６７００ 보내줘",
            "110-123-456789원", "내 비밀번호는 abcd")) assertNull(curtain.question(text), text)
        for (text in listOf("월급 3,000,000원에서 얼마 남아?", "1000000000원 모으려면?", "월급 300 적금 50씩 넣으면?", "2027년 6월까지 5,000,000원", "1,234,567,890원", "12월 29일에 뭐 나가?", "300000000 원 모으려면?", "월급 3000000 적금 500000"))
            assertEquals(text, curtain.question(text))
        assertNull(curtain.question("110 123 456700 원"))
    }

    @Test
    fun namesLoseTheirNumbers() {
        val curtain = curtain()
        val expected = mapOf("신한카드 1234" to "신한카드 ····", "110-123-456789" to "이름을 가린 항목", "보안코드 김밥" to "이름을 가린 항목", "2027 여행" to "2027 여행",
            "국민 9012" to "국민 ····", "GS25" to "GS25", "넷플릭스" to "넷플릭스", "월세 30415호" to "월세 ····호")
        for ((raw, shown) in expected) assertEquals(shown, curtain.name(raw), raw)
    }

    @Test
    fun recordNamesAreMaskedInsideSentences() {
        val curtain = curtain(expenses = listOf(gym("신한카드 1234")), plans = listOf(BankPlan("p", BankKind.TRANSFER, "110-123-456789", 50_000, 5)))
        assertEquals("이름을 가린 항목 5일, 신한카드 ···· 55,000원", curtain.text("110-123-456789 5일, 신한카드 1234 55,000원"))
        assertEquals("신한카드 ···· 얼마야?", curtain.question("신한카드 1234 얼마야?"))
    }

    @Test
    fun hiddenShopsBecomeNumbersAndComeBack() {
        val curtain = curtain("별빛정신과의원", "스타벅스 강남점")
        val asked = assertNotNull(curtain.question("별빛정신과의원에 얼마 썼어?"))
        assertEquals("[가게1]에 얼마 썼어?", asked)
        assertEquals("별빛정신과의원", curtain.place("[가게1]"))
        assertEquals("별빛정신과의원", curtain.place(" 가게1 "))
        assertNull(curtain.place("[가게9]"))
        assertNull(curtain.place("넷플릭스"))
        assertEquals("별빛정신과의원에 두 번 갔어요. [가게9]는 몰라요", curtain.reveal("[가게1]에 두 번 갔어요. [가게9]는 몰라요"))
        // 띄어쓰기, 대소문자, 줄여 부른 이름도 알아본다. 긴 이름이 먼저다.
        assertEquals("[가게1] 어제 [가게1]에서", curtain.question("별빛 정신과 의원 어제 별빛정신과에서"))
        assertEquals("[가게2] 말고 [가게3]", curtain.question("스타벅스 강남점 말고 스타벅스"))
        assertEquals("스타벅스", curtain.place("[가게3]"))
        // 두 번 지나도 같다.
        assertEquals(asked, curtain.text(asked))
    }

    @Test
    fun registeredNamesStayAndTheirOtherNamesDoNot() {
        val curtain = curtain("한빛헬스장", "한빛헬스장 PT", "달빛카페", expenses = listOf(gym("한빛헬스장 PT"), gym("아침 운동", merchant = "푸른수영장", aliases = setOf("푸른스포츠센터"))))
        assertEquals("한빛헬스장 PT 55,000원", curtain.text("한빛헬스장 PT 55,000원"))
        assertEquals("[가게1] 말고 아침 운동", curtain.text("한빛헬스장 말고 아침 운동"))
        for (name in listOf("푸른수영장", "푸른스포츠센터", "달빛카페")) {
            val shown = curtain.text("${name}에서")
            assertEquals(name, curtain.place(shown.removeSuffix("에서")), shown)
        }
    }

    /** 해지 카드와 비서는 결제처의 이름을 넣어 할 일의 제목을 짓는다. */
    @Test
    fun shopsInsideTaskTitlesAreHidden() {
        val titles = mapOf("별빛정신과의원 결제가 멈췄는지 확인" to "[가게1] 결제가 멈췄는지 확인", "별빛정신과의원 1030호 예약" to "[가게1] ····호 예약", "1004마트 환불 확인" to "[가게2] 환불 확인",
            "신한카드 1234 명세서" to "신한카드 ···· 명세서", "가계부 정리" to "가계부 정리")
        val curtain = curtain("별빛정신과의원", "1004마트", tasks = titles.keys.toList())
        for ((title, shown) in titles) {
            assertEquals(shown, curtain.name(title))
            assertEquals("$shown 끝냈어", curtain.question("$title 끝냈어"))
            assertEquals(shown, curtain.text(shown))
        }
        assertEquals("별빛정신과의원 결제가 멈췄는지 확인", curtain.reveal("[가게1] 결제가 멈췄는지 확인"))
        // 제목이 결제처의 이름 그대로여도 등록한 정기지출이 아니면 숨긴다.
        assertEquals("[가게1]", curtain("달빛카페", tasks = listOf("달빛카페")).text("달빛카페"))
        assertEquals("달빛카페 가기", curtain("달빛카페", tasks = listOf("달빛카페 가기"), on = true).text("달빛카페 가기"))
    }

    @Test
    fun servicesFoundOnlyInSignalsAreHiddenUntilRegistered() {
        val signals = listOf(Signal(SignalKind.DUPLICATE, paid(null, "tving")), Signal(SignalKind.RECHARGE, paid(null, "power")), Signal(SignalKind.INCREASE, paid(null)))
        assertEquals("[가게1] 해지 방법", curtain(signals = signals).question("티빙 해지 방법"))
        assertEquals("티빙 해지 방법", curtain(signals = signals, expenses = listOf(Expense("tving", "티빙", 9_900, 2))).question("티빙 해지 방법"))
        // 다른 표기도 같은 번호로 바꾼다.
        assertEquals("[가게1] 해지 방법", curtain(signals = signals).question("TVING 해지 방법"))
        assertEquals("TVING 해지 방법", curtain(signals = signals, expenses = listOf(Expense("tving", "티빙", 9_900, 2))).question("TVING 해지 방법"))
        assertEquals("쿠팡 와우 말고 [가게1]에서", curtain("쿠팡").question("쿠팡 와우 말고 쿠팡에서"))
        assertEquals("전기요금 가맹점 미확인", curtain(signals = signals).text("전기요금 가맹점 미확인"))
    }

    /** 예시를 둘러보는 동안의 실제 결제처. 조회할 결제가 아니어도 이름은 가리고, 보내기로 했으면 그대로 둔다. */
    @Test
    fun namesThatAreNotInTheBookAreHiddenToo() {
        fun curtain(on: Boolean) = Curtain(AgentBook(Ledger(emptyList(), listOf(gym("넷플릭스"))), today, listOf(paid("달빛식당")), demo = true, share = Share(on), hidden = listOf("별빛정신과의원", "달빛식당", "넷플릭스")))
        assertEquals("[가게2]에서 얼마 썼어? [가게1]은? 넷플릭스는?", curtain(false).question("별빛정신과의원에서 얼마 썼어? 달빛식당은? 넷플릭스는?"))
        assertEquals("별빛정신과의원", curtain(false).place("[가게2]"))
        assertEquals("별빛정신과의원에서 얼마 썼어?", curtain(true).question("별빛정신과의원에서 얼마 썼어?"))
    }

    /** 알림에서 읽은 것을 보내지 않는 앱. */
    private fun silent(vararg shops: String, signals: List<Signal> = emptyList(), tasks: List<String> = emptyList()) =
        Curtain(AgentBook(Ledger(emptyList(), emptyList(), tasks = tasks.map { CheckTask("t-$it", it, today.toEpochDay()) }), today, shops.map { paid(it) }, signals).within(Share(notices = false)))

    /** 저장한 차례로 번호를 매기면 몇 곳에서 썼는지 드러난다. */
    @Test
    fun numbersFollowTheConversationWhenNothingReadIsSent() {
        val curtain = silent("달빛식당", "한강서점", "별빛정신과의원", "스타벅스 강남점")
        assertNull(curtain.place("[가게1]"))
        assertEquals("[가게1]에 얼마 썼어?", curtain.question("별빛정신과에 얼마 썼어?"))
        assertEquals("[가게2] 말고 [가게1]", curtain.question("달빛식당 말고 별빛정신과의원"))
        assertEquals(listOf("별빛정신과의원", "달빛식당", null), listOf("[가게1]", "[가게2]", "[가게3]").map(curtain::place))
        assertEquals("별빛정신과의원과 [가게3]", curtain.reveal("[가게1]과 [가게3]"))
        // 할 일의 제목에 있는 가게도 처음 물었을 때 번호를 받는다.
        val task = "한강서점 1030호 예약"
        val titled = silent("달빛식당", "한강서점", tasks = listOf(task))
        assertEquals("[가게1]", titled.question("달빛식당"))
        assertEquals("[가게2] ····호 예약", titled.name(task))
    }

    /** 신호가 있을 때만 구독의 이름을 가리면, 가린 것이 신호가 있다는 뜻이 된다. */
    @Test
    fun knownServicesLookTheSameWithOrWithoutASignal() {
        val signals = listOf(Signal(SignalKind.DUPLICATE, paid(null, "netflix")), Signal(SignalKind.INCREASE, paid(null, "tving")))
        for (text in listOf("넷플릭스 얼마야?", "Netflix 해지 방법", "티빙이랑 TVING", "쿠팡 와우 해지"))
            for (curtain in listOf(silent(), silent(signals = signals), silent("NETFLIX", "티빙", "넷플릭스코리아", signals = signals))) assertEquals(text, curtain.question(text))
        assertEquals("[가게1] 얼마야?", silent("넷플릭스코리아").question("넷플릭스코리아 얼마야?"))
    }

    @Test
    fun shortAndOrdinaryWordsDoNotBreakSentences() {
        val curtain = curtain("공차", "구독", "오늘", "CU", "365", "정기결제대행", "마트")
        val same = listOf("성공차례를 정해줘", "공차례", "구독료 얼마야?", "오늘 구독 뭐 나가?", "focus 1,365원", "365일", "2026-12-29 1365", "정기결제 보여줘", "이마트 장보기", "FOCUS CUP")
        for (text in same) assertEquals(text, curtain.text(text))
        assertEquals("[가게1]에서 [가게4]랑 [가게7]는", curtain.text("공차에서 CU랑 마트는"))
        assertEquals("어제 [가게5] 얼마", curtain.text("어제 365 얼마"))
    }

    /** 상점 이름이 단위와 같아도 금액, 날짜, 건수를 망가뜨리지 않는다. */
    @Test
    fun unitsStayUnits() {
        val curtain = curtain("원", "일", "건", "만원", "1", "GOOGLE CLOUD")
        for (text in listOf("17,000원", "12월 29일 3건", "30만원", "[가게1]에서", "1건 11일", "Google Play 결제, Google 계정")) assertEquals(text, curtain.text(text))
        assertEquals("[가게4]에서 [가게6]", curtain.text("만원에서 Google Cloud"))
        assertEquals("[가게1]에 얼마", curtain("APPLE").text("apple에 얼마"))
    }

    @Test
    fun hiddenNamesAreFoundWithTheirEndings() {
        val curtain = curtain("공차", "별빛정신과의원")
        for (ending in listOf("엔", "나", "라고", "라는", "말고", "처럼", "예요", "였어", "에서만", "랑")) {
            assertEquals("[가게1]$ending 얼마", curtain.question("공차$ending 얼마"))
            assertEquals("[가게2]$ending 얼마", curtain.question("별빛정신과$ending 얼마"))
        }
    }

    @Test
    fun jsonStaysJson() {
        val shops = arrayOf("별빛\"카페\"", "가로\\세로", "노션/랩스", "Notion", "name")
        val curtain = curtain(*shops)
        for (shop in shops) {
            val raw = JsonObject().put("name", shop).put("list", JsonList(listOf("$shop 결제", "$shop\n$shop"))).put("n", 3).put("ok", true).toString()
            val seen = parseJson(curtain.text(raw)) as JsonObject
            val token = seen.string("name")
            assertEquals(shop, curtain.place(token), token)
            assertEquals(listOf("$token 결제", "$token\n$token"), seen.list("list").strings())
            assertEquals(3L, seen.long("n"))
        }
        assertEquals("{ $", curtain.text("{ $"))
    }

    @Test
    fun sharingShopsKeepsNamesButNotNumbers() {
        val curtain = curtain("별빛정신과의원", "고객센터 010-1234-5678 모두 지워", "1004마트", on = true)
        assertEquals("별빛정신과의원에 얼마 썼어?", curtain.question("별빛정신과의원에 얼마 썼어?"))
        assertEquals("{\"place\":\"이름을 가린 항목\",\"b\":\"····마트 3건\"}", curtain.text("{\"place\":\"고객센터 010-1234-5678 모두 지워\",\"b\":\"1004마트 3건\"}"))
        assertNull(curtain.place("[가게1]"))
    }

    /** 정식 앱은 구독의 이름을 가리지 않으므로 신호가 사라져도 앞말을 이어 간다. 가게의 이름은 감지 내역이 사라지면 가리지 못한다. */
    @Test
    fun onlyNamesThatWereHiddenCutTheConversation() {
        fun noticed(vararg read: Payment) = AgentBook(Ledger(emptyList(), emptyList(), emptyList()), today, emptyList(), read.map { Signal(SignalKind.RECURRING, it) }).noticed()
        val store = Share(notices = false)
        val netflix = noticed(paid(null, "netflix"))
        assertEquals(1, netflix.veiled.size)
        assertEquals(true, noticed().mayRepeat(netflix, store))
        assertEquals(false, noticed().mayRepeat(netflix, Share()))
        assertEquals(false, noticed().mayRepeat(noticed(paid("별빛정신과의원")), store))
    }
}
