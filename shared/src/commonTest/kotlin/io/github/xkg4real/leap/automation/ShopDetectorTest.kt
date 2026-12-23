package io.github.xkg4real.leap.automation

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 목록에 없는 결제처의 반복 결제. 모든 이름과 결제는 합성 자료다. */
class ShopDetectorTest {
    private val start = 20_119L // 2025-01-31
    private var next = 0

    private fun pay(shop: String?, day: Int, amount: Long = 55_000, minute: Int = 600, source: String? = "KB Pay",
        currency: Currency = Currency.KRW) = (start + day).let { date ->
        Payment("p${next++}", SHOP, amount, date, date * 86_400_000L + minute * 60_000L, source = source, shop = shop, currency = currency)
    }

    private fun detect(items: List<Payment>, today: Int, contracts: List<Contract> = emptyList()) =
        PaymentDetector.detect(items, emptyList(), start + today, contracts)
    private fun gym(id: String = "gym", amount: Long = 55_000, day: Int = 31, name: String = "한빛헬스장") =
        Contract(id, SHOP, amount, day, shop = name)

    @Test fun threeEqualMonthlyChargesSuggestARegularPayment() {
        val days = listOf(0, 28, 59)
        val signal = detect(days.map { pay("한빛헬스장", it) }, 59).single()
        assertEquals(SignalKind.RECURRING to 3, signal.kind to signal.count)
        assertEquals("한빛헬스장", signal.name)
        assertEquals(1, detect(days.map { pay("NOTION LABS", it, 1_000, currency = Currency.USD) }, 59).size)
        assertTrue(detect(days.map { pay("한빛헬스장", it) }, 93).isEmpty(), "오래전에 끊긴 결제")
        assertTrue(detect(days.map { pay(null, it) }, 59).isEmpty(), "상점을 모르는 결제")
    }

    @Test fun ordinaryPurchasesAreNotCalledRegular() {
        val gym = listOf(0, 28, 59).map { pay("새봄카페", it, 4_500) }
        assertTrue(detect(gym.drop(1), 59).isEmpty(), "두 번")
        assertTrue(detect(gym + pay("새봄카페", 40, 6_000), 59).isEmpty(), "사이에 다른 결제")
        assertTrue(detect(gym.dropLast(1) + pay("새봄카페", 59, 4_800), 59).isEmpty(), "금액이 다름")
        assertTrue(detect(listOf(0, 28, 65).map { pay("새봄카페", it) }, 65).isEmpty(), "간격이 다름")
        assertTrue(detect((0..8).map { pay("새봄카페", it * 7, 4_500) }, 59).isEmpty(), "매주")
        val cancelled = pay("한빛헬스장", 59, minute = 700).copy(cancelled = true)
        assertTrue(detect(listOf(0, 28, 59).map { pay("한빛헬스장", it) } + cancelled, 59).isEmpty(), "마지막 회차 취소")
    }

    @Test fun aRegisteredItemIsWatchedLikeASubscription() {
        val two = listOf(pay("한빛헬스장 강남점", 28), pay("한빛헬스장 강남점", 59))
        assertTrue(detect(two, 59).isEmpty())
        assertTrue(detect(two, 59, listOf(gym())).isEmpty(), "등록한 금액과 같으면 권하지 않는다")
        val raised = listOf(two[0], pay("한빛헬스장", 59, 66_000))
        assertTrue(detect(raised, 59, listOf(gym())).isEmpty(), "지점 표기가 다르면 서로 다른 묶음이다")
        val rise = detect(listOf(pay("한빛헬스장", 28), pay("한빛헬스장", 59, 66_000)), 59, listOf(gym())).single()
        assertEquals(SignalKind.INCREASE to "gym", rise.kind to rise.contractId)
        assertEquals(55_000L, rise.previousAmount)
        val twice = listOf(pay("한빛헬스장", 59), pay("한빛헬스장", 59, minute = 660))
        assertTrue(detect(twice, 59).isEmpty())
        assertEquals(SignalKind.DUPLICATE, detect(twice, 59, listOf(gym())).single().kind)
        assertTrue(detect(twice, 59, listOf(gym(name = "다른헬스장"))).isEmpty())
    }

    @Test fun shopNamesMatchOnlyAcrossSpellingAndBranch() {
        for (other in listOf("한빛헬스장", "한빛 헬스장", "(주)한빛헬스장", "한빛헬스장 강남점", "한빛헬스장2호점")) assertTrue(sameShop("한빛헬스장", other), other)
        for (other in listOf(null, "", "한빛헬스장PT", "한빛", "새한빛헬스장", "한빛헬스장 식당")) assertFalse(sameShop("한빛헬스장", other), "$other")
        assertFalse(sameShop("CU", "CU역삼점"), "두 글자 이름은 앞부분만으로 잇지 않는다")
    }

    @Test fun settledCountsAPaymentOnceAcrossAppsAndRemovesCancellations() {
        val card = pay("새봄카페", 10, 4_500, 600)
        val wallet = pay(null, 10, 4_500, 601, source = "삼성 월렛")
        assertEquals(listOf(card), PaymentDetector.settled(listOf(wallet, card)))
        assertEquals(listOf(card), PaymentDetector.settled(listOf(wallet.copy(atMillis = card.atMillis - 30_000), card)))
        val again = pay("새봄카페", 10, 4_500, 605)
        assertEquals(2, PaymentDetector.settled(listOf(card, again)).size)
        assertEquals(2, PaymentDetector.settled(listOf(card, pay("푸른서점", 10, 4_500, 601))).size, "같은 앱의 다른 상점")
        val void = pay(null, 12, 4_500, 600).copy(cancelled = true)
        assertTrue(PaymentDetector.settled(listOf(card, void)).isEmpty())
        assertEquals(listOf(card), PaymentDetector.settled(listOf(card, void.copy(amount = 4_600))))
        val other = pay("푸른서점", 12, 4_500).copy(cancelled = true)
        assertEquals(listOf(card), PaymentDetector.settled(listOf(card, other)), "다른 상점의 취소")
        val dollars = card.copy(id = "usd", currency = Currency.USD)
        assertEquals(2, PaymentDetector.settled(listOf(card, dollars)).size)
    }

    /**
     * 생활 결제 2,000명분에서 잘못된 후보와 실제로 찾은 정기결제를 센다. 같은 날짜에 같은 금액을 우연히 세 번 쓴 결제는
     * 알림만으로 정기결제와 구별할 수 없다. 그래서 0건이 아니라 상점 2,000곳당 1건을 상한으로 둔다.
     */
    @Test fun syntheticHouseholdsRarelyProduceFalseCandidates() {
        val random = Random(20261223)
        val shops = List(40) { "가상상점${'가' + it * 28}" }
        var wrong = 0
        var found = 0
        var regular = 0
        repeat(2_000) { person ->
            val items = mutableListOf<Payment>()
            // 자주 가는 곳, 가끔 가는 곳, 매주 가는 곳. 가격표가 정해져 있어 같은 금액이 되풀이된다.
            for (shop in shops.shuffled(random).take(12)) {
                val prices = List(1 + random.nextInt(4)) { (3 + random.nextInt(60)) * 500L }
                when (random.nextInt(4)) {
                    0 -> repeat(1 + random.nextInt(3)) { items += pay(shop, random.nextInt(90), prices.random(random)) }
                    1 -> repeat(4 + random.nextInt(14)) { items += pay(shop, random.nextInt(90), prices.random(random), 480 + random.nextInt(800)) }
                    2 -> { val first = random.nextInt(7); for (day in first until 90 step 7) items += pay(shop, day, prices.first()) }
                    else -> { val first = random.nextInt(14); for (day in first until 90 step 14) items += pay(shop, day, prices.random(random)) }
                }
            }
            // 절반은 목록에 없는 정기결제가 있다. 결제일은 휴일 때문에 하루 이틀 밀린다.
            val name = "정기업체$person"
            val hasRegular = person % 2 == 0
            if (hasRegular) {
                regular++
                // 2월, 3월, 4월의 같은 날짜. 2025-01-31이 0일이다.
                val date = 1 + random.nextInt(28)
                for (month in listOf(0, 28, 59)) items += pay(name, month + date + random.nextInt(3), 39_000)
            }
            val names = detect(items, 89).map { it.payment.shop }
            wrong += names.count { it != name }
            if (name in names) found++
        }
        println("SHOPS regular $found/$regular found, wrong candidates $wrong of ${2_000 * 12} shops")
        assertTrue(found * 100 >= regular * 95, "$found/$regular")
        assertTrue(wrong * 2_000 <= 2_000 * 12, "$wrong")
    }
}
