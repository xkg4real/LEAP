package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 실제 알림이나 개인 정보가 없는 합성 문구만 사용한다. */
class PaymentParserTest {
    private val raw = RawNotification(
        platform = Platform.ANDROID,
        sourceApp = "example.card",
        postedAtEpochMillis = 86_000_000L,
        key = "synthetic-key",
    )

    private fun parse(text: String) = PaymentParser.parse(raw.copy(text = text), "digest", 1L)

    @Test fun everyCatalogItemSupportsRecurringDetectionAndAliasResolution() {
        val catalog = io.github.xkg4real.leap.followup.subscriptionServices
        val payments = catalog.flatMap { service ->
            for (name in service.aliases + service.name) {
                assertEquals(service.id, parse("$name 9,900원 승인")?.merchantId, name)
            }
            val item = requireNotNull(parse("Google Play *" + service.name + " 9,900원 승인"))
            assertEquals(PaymentChannel.PLAY, item.channel)
            listOf(item.copy(id = service.id, day = 1), item.copy(id = service.id + "-2",
                day = 31, atMillis = item.atMillis + 30 * 86_400_000L))
        }
        val signals = PaymentDetector.detect(payments, emptyList(), 31)
        assertEquals(catalog.map { it.id }.toSet(), signals.map { it.merchantId }.toSet())
        assertEquals(setOf(SignalKind.RECURRING), signals.map { it.kind }.toSet())
    }

    @Test fun merchantAndGatewayDoNotBecomeASubscription() {
        fun shop(text: String) = PaymentParser.parse(raw.copy(text = text), "test", 1, includeShops = true)
        reject("쿠팡 9,900원 승인", "APPLE.COM/BILL 3,300원 승인", "네이버페이 9,900원 승인")
        val receipt = requireNotNull(shop("쿠팡 9,900원 승인"))
        assertEquals("쿠팡", receipt.displayMerchant)
        assertEquals("쿠팡", shop("가맹점: 쿠팡 9,900원 승인")?.displayMerchant)
        assertNull(shop("가맹점: 쿠팡\n가맹점: 연두커피 9,900원 승인"))
        assertEquals("shop", receipt.merchantId)
        val again = receipt.copy(id = "again", day = 31, atMillis = 3_000_000_000L)
        assertEquals(emptyList(), PaymentDetector.detect(listOf(receipt, again), emptyList(), 31))
        assertEquals("가맹점 미확인", shop("APPLE.COM/BILL 3,300원 승인")?.displayMerchant)
        assertEquals(PaymentChannel.APPLE, shop("APPLE.COM/BILL 3,300원 승인")?.channel)
        assertEquals("티빙", shop("네이버페이 *TVING 9,900원 승인")?.displayMerchant)
        assertNull(shop("가맹점: 홍길동님 900원 승인"))
        assertNull(shop("가맹점: 010-1234-5678 900원 승인"))
        assertNull(shop("티빙 넷플릭스 900원 승인"))
        assertNull(shop("쿠팡 900원 승인 거절"))
        assertNull(shop("카카오페이 900원 출금완료"))
    }

    private fun shop(text: String) = PaymentParser.parse(raw.copy(text = text), "test", 1, includeShops = true)

    @Test fun shopNamesMayContainWordsAndDigitsUsedElsewhereForStatus() {
        for ((name, expected) in listOf(
            "GS25 역삼점" to "GS25 역삼점", "7일레븐" to "7일레븐", "할인마트" to "할인마트", "이상한나라" to "이상한나라",
            "신청사우나" to "신청사우나", "대기만성" to "대기만성", "(주)새봄유통" to "새봄유통",
        )) assertEquals(expected, shop("가맹점: $name 4,500원 승인")?.displayMerchant, name)
        // 이름 밖의 상태나 이름에 섞인 실패, 긴 번호는 그대로 거부한다.
        for (text in listOf(
            "가맹점: 대기만성 4,500원 승인 대기", "가맹점: 신청사우나 4,500원 승인 신청", "가맹점: 스타벅스 거절 4,500원 승인",
            "가맹점: 스타벅스 4,500원 승인 거절",
            "네이버페이 가맹점: 스타벅스승인대기 4,500원 승인", "가맹점: 주문20261222 4,500원 승인", "가맹점: 1234 4,500원 승인",
        )) assertNull(shop(text), text)
    }

    @Test fun cardLayoutNamesTheShopOnlyRightAfterItsTimestamp() {
        fun message(name: String, status: String = "승인") =
            "카드1234$status 홍*동님 4,500원 일시불 12/22 10:11 $name 누적1,234,567원"
        assertEquals("새봄카페 강남점", shop(message("새봄카페 강남점"))?.displayMerchant)
        assertEquals(true, shop(message("새봄카페", "승인취소"))?.cancelled)
        assertEquals("티빙", shop(message("티빙"))?.displayMerchant)
        assertNull(parse(message("새봄카페")), "일반 결제처 기록을 켜지 않으면 저장하지 않는다")
        assertNull(shop(message("승인거절")))
        assertNull(shop(message("홍길동")))
        assertNull(shop("12/22 10:11 새봄카페 12/22 10:12 연두서점 4,500원 승인"))
        // 문장처럼 끝나는 상점 이름은 자리를 보고 이름으로 읽는다.
        for (name in listOf("어서오세요", "맛있네요", "별보러가기")) {
            assertEquals(name, shop(message(name))?.displayMerchant)
            assertEquals(name, shop("카드1234승인\n홍*동님\n4,500원 일시불\n12/22 10:11\n$name\n누적1,234,567원")?.displayMerchant)
        }
        assertNull(shop("신한카드 4,500원 결제완료 12/22 10:11\n리뷰를 남겨 보세요"))
        assertNull(shop("신한카드 4,500원 결제완료\n늘 저희와 함께 좋은 하루 되세요"))
        assertNull(shop("신한카드 4,500원 결제완료 저희 매장을 이용해 주셔서 감사합니다"))
    }

    @Test fun theOnlyUnexplainedPartOfACardMessageIsTheShop() {
        for ((text, name) in listOf(
            "KB국민카드1234승인\n홍*아님\n4,500원 일시불\n12/22 10:11\n(주)새봄카페 강남점\n누적1,234,567원" to "새봄카페 강남점",
            "하나(1*2*)승인 홍*동님 4,500원 일시불 새봄카페 강남점 12/22 10:11 누적1,234,567원" to "새봄카페 강남점",
            "새봄카페 강남점\n4,500원 승인\n홍*동\n롯데카드 1*2*\n일시불 12/22 10:11\n누적액 1,234,567원" to "새봄카페 강남점",
            "4,500원 결제\n써브웨이 상암점\n체크카드(1234)" to "써브웨이 상암점",
            "새봄카페 강남점에서 4,500원 결제했어요\n잔액 10,000원" to "새봄카페 강남점",
            "토스페이먼츠_새봄화원 4,500원 승인" to "새봄화원", "네이버페이(새봄화원) 4,500원 승인" to "새봄화원",
            "KG이니시스-새봄화원 4,500원 승인" to "새봄화원",
            "결제가 승인되었습니다.\n결제처 새봄화원\n결제금액 4,500원\n포인트 적립 45P" to "새봄화원",
        )) {
            val payment = assertNotNull(shop(text), text)
            assertEquals(Triple(name, 4_500L, false), Triple(payment.shop, payment.amount, payment.cancelled), text)
        }
    }

    @Test fun cardProductsAppNamesAndSeparatorsDoNotHideTheShop() {
        fun titled(title: String, text: String) =
            PaymentParser.parse(raw.copy(title = title, text = text), "test", 1, includeShops = true)
        for ((title, text) in listOf(
            "15880000" to "[Web발신]\n신한카드 정상승인\n4,500원/일시불/새봄공방/12월22일 10:11",
            "Samsung Wallet" to "삼성카드 ****1234\n새봄공방\n4,500원 결제 승인",
            "KB Pay" to "KB국민 톡톡(1*2*)\n새봄공방 4,500원 · 일시불 · 12.22 10:11",
            "현대카드" to "새봄공방 | 4,500원 승인 | 현대카드 X | 12-22 10:11",
            "카드 승인 4,500원" to "NH올바른카드\n새봄공방\n12/22(화) 오전 10시 11분",
            "전북은행" to "■ 이용금액: 4,500원\n■ 이용가맹점: 새봄공방\n■ 이용일시: 2026-12-22 10:11\n체크카드",
            "토스뱅크" to "새봄공방에서 KB국민카드로 4,500원을 결제하셨습니다. (12/22 화 10:11)",
            "하나카드" to "하나카드(1*2*)홍*동님 12/22 10:11 새봄공방 일시불/4,500원/누적33,700원",
        )) {
            val payment = assertNotNull(titled(title, text), text)
            assertEquals("새봄공방" to 4_500L, payment.shop to payment.amount, text)
        }
        // 카드 상품만 남으면 상점이라고 하지 않는다.
        for (text in listOf("현대카드 ZERO 승인 4,500원 12/22 10:11", "신한 미스터라이프 4,500원 승인", "현대카드 제로 에디션 승인 4,500원")) {
            assertNull(shop(text), text)
        }
    }

    @Test fun aTradeNameMayContainStatusWordsButAStatusIsNeverATradeName() {
        for (name in listOf("승인이네분식", "취소없는여행사", "할부지감자탕", "한도초과포차", "인증샷사진관", "실패없는돈카츠", "예정에없던카페", "쿠폰마트 상계점")) {
            val payment = assertNotNull(shop("카드1234승인\n$name\n4,500원 일시불\n12/22 10:11"), name)
            assertEquals(Triple(name, 4_500L, false), Triple(payment.shop, payment.amount, payment.cancelled), name)
            assertNull(shop("카드1234승인거절\n$name\n4,500원 일시불\n12/22 10:11"), name)
            assertEquals(true, shop("카드1234승인취소\n$name\n4,500원 일시불\n12/22 10:11")?.cancelled, name)
        }
        for (text in listOf("결제실패 새봄분식 4,500원 승인", "한도초과 새봄분식 4,500원 승인", "취소 새봄분식 4,500원 승인")) assertNull(shop(text), text)
    }

    @Test fun aCardLineWithoutTheWordApprovedNeedsATimeAndNothingUnsettled() {
        assertEquals(4_500L, shop("새봄공방\n4,500원\n체크카드 사용\n12/22 10:11")?.amount)
        for (text in listOf(
            "새봄공방\n4,500원\n체크카드 사용", "이번 달 카드 이용금액 4,500원\n12/22 10:11", "12/22 10:11 새봄공방 4,500원 카드로 결제하시겠습니까",
            "카드 결제예정 새봄공방 4,500원 12/22 10:11", "12/22 10:11까지 카드로 새봄공방 4,500원 결제하면 할인", "새봄공방 4,500원 카드 결제 시도 12/22 10:11",
            "정기결제 안내\n새봄공방 4,500원\n카드\n12/22 10:11", "카드 M포인트 4,500원 사용 12/22 10:11", "12/22 10:11 카드로 새봄공방 4,500원 송금",
        )) assertNull(shop(text), text)
    }

    @Test fun aRefundLabelIsNotMistakenForAnApproval() {
        for (text in listOf("새봄공방 승인취소 금액 4,500원", "새봄공방\n승인취소\n취소금액 4,500원", "체크카드 취소입금 4,500원\n새봄공방\n12/22 10:11", "신한카드 취소\n4,500원 일시불\n새봄공방")) {
            val payment = assertNotNull(shop(text), text)
            assertEquals(Triple("새봄공방", 4_500L, true), Triple(payment.shop, payment.amount, payment.cancelled), text)
        }
    }

    @Test fun anInstalmentPurchaseIsRecordedOnceWithItsFullAmountButNeverAsABill() {
        for (text in listOf("카드1234승인\n새봄공방\n126,000원 3개월\n12/22 10:11", "새봄공방 126,000원 무이자 6개월 승인", "가맹점명 : 새봄공방\n결제금액 : 126,000원\n할부 : 3개월\n카드 승인")) {
            assertEquals("새봄공방" to 126_000L, shop(text)?.let { it.shop to it.amount }, text)
        }
        assertNull(shop("보험료 300,000원 승인 3개월"))
        for (text in listOf("새봄공방 3개월 무료 126,000원 승인", "새봄공방 126,000원 3개월 할부 전환 신청 승인")) assertNull(shop(text), text)
    }

    @Test fun bankMessagesWithoutAUnitAreWonOnlyNextToABalance() {
        val message = "[KB]12/22 10:11\n123401**567\n새봄공방\n체크카드출금\n6,500\n잔액318,204"
        assertEquals("새봄공방" to 6_500L, shop(message)?.let { it.shop to it.amount })
        assertNull(shop(message.replace("\n잔액318,204", "")))
        assertNull(shop(message.replace("6,500", "USD 6,500")))
    }

    @Test fun aClockTimeIsNeverAnAmountAndTheWonEquivalentIsIgnored() {
        for (text in listOf(
            "신한카드 해외승인 홍*동(1234) 12/08 03:12 USD 45.20 MAPLE STREET DINER", "해외승인 USD 45.20 (약 58,900원)\nMAPLE STREET DINER\n12/08 22:41\n누적 1,020,300원",
            "MAPLE STREET DINER\n승인금액 USD 45.20\n원화환산 58,900원\n카드 12/08", "US$45.20 결제 | MAPLE STREET DINER | 체크카드\n달러 잔액 US$81.60",
        )) {
            val payment = assertNotNull(shop(text), text)
            assertEquals(Triple("MAPLE STREET DINER", Currency.USD, 4_520L), Triple(payment.shop, payment.currency, payment.amount), text)
        }
    }

    /** 결제처럼 보이지만 끝난 결제가 아니거나, 남은 글이 상점이 아닌 문구. */
    @Test fun messagesThatOnlyLookLikePaymentsAreNotRecorded() {
        for (text in listOf(
            "[신한카드] 12/25 결제예정금액 340,000원 (12/20 09:00 기준)", "12월 이용대금 340,000원이 12/25 출금됩니다. 12/20 10:00", "이번 달 이용금액 340,000원 / 12/20 09:00 기준",
            "12/20 10:30 새봄카페 1만원 이상 결제 시 3,000원 캐시백", "하나카드 12/24 18:00 하나카드 결제 새봄카페 32,000원 잔액부족", "우리카드 12/24 18:00 새봄카페 32,000원 결제 시도가 있었어요",
            "롯데카드 해외 12/24 18:00 카드 사용이 감지됐어요 본인이 아니면 신고 32,000원", "홍길동님이 32,000원을 보냈어요 12/24 18:00", "주문이 접수됐어요 12/24 18:00 새봄김밥 32,000원",
            "로켓배송 상품이 12/24 18:00 도착해요 32,000원 카드 결제", "장바구니 상품 32,000원 결제하고 무료배송 받으세요 12/24 18:00", "삼성카드 12/24 18:00 이용한도 3,000,000원으로 상향",
            "신한카드 할부 전환 32,000원 12/24 18:00 이용", "KB국민카드 12/24 18:00 자동납부 등록 도시가스 32,000원", "현대카드 M포인트 32,000원 사용 12/24 18:00", "체크카드 결제 취소 요청\n새봄횟집\n32,000원\n12/24 18:00",
            "12/24 18:00 카드 사용내역\n본인 32,000원\n가족 12,000원", "삼성카드 승인 32,000원 12/24 18:00 가족", "삼성카드 승인 32,000원 12/24 18:00 온라인쇼핑", "삼성카드 승인 32,000원 12/24 18:00 할부이자",
            "삼성카드 승인 32,000원 12/24 18:00 본인확인필요", "동네이웃에게 32,000원 결제", "하나카드 원더카드 승인 32,000원 12/24 18:00", "카드의정석 승인 32,000원 12/24 18:00", "32,000원 승인 전월실적 300,000원 달성",
            "32,000원 승인 실적 포함 12/24 18:00", "친구가 32,000원 정산 요청했어요 12/24 18:00 카드", "통신비 55,000원 청구 12/24 18:00 신한카드 결제", "12월 통신요금 55,000원 카드 결제일 12/24", "전기요금 55,000원 12/24 18:00 카드 이용 안내",
            "신한카드 12/24 18:00 새봄횟집 32,000원 결제 오류", "신한카드 12/24 18:00 새봄횟집 32,000원 결제하시겠습니까", "신한카드 12/24 18:00 새봄횟집 32,000원 결제할까요?", "서울 강남구 테헤란로 32,000원 승인 12/24 18:00",
        )) assertNull(shop(text), text)
    }

    @Test fun aBankWithdrawalIsAPaymentOnlyWhenItWentToAShopBranch() {
        fun bank(to: String) = "농협 출금6,200원\n12/22 08:52 352-****-1234-**\n$to 잔액421,730원"
        assertEquals("새봄제과 인계점" to 6_200L, shop(bank("새봄제과 인계점"))?.let { it.shop to it.amount })
        for (to in listOf("홍길동", "새봄슈퍼", "행복부동산", "새봄적금")) assertNull(shop(bank(to)), to)
        assertNull(shop("농협 출금예정 6,200원\n12/22 08:52\n새봄제과 인계점 잔액421,730원"))
    }

    @Test fun accountNamesAndCardNetworksDoNotHideTheBranch() {
        for (text in listOf(
            "체크카드 결제 6,300원\n다이소 사당역점\n입출금통장(4471) 잔액 231,450원", "[신한체크승인] 홍*동(1*2*) 12/22 12:08 (금액)6,300원 다이소 사당역점",
            "신한카드승인 홍*동(5*1*) 12/22 13:02 (일시불)6,300원 다이소 사당역점 누적1,024,700원", "다이소 사당역점\n₩6,300 · 현대카드 Visa ••3308",
            "다이소 사당역점에서 6,300원을 결제했어요\n캐시백 100원을 받았어요",
        )) assertEquals("다이소 사당역점" to 6_300L, shop(text)?.let { it.shop to it.amount }, text)
    }

    @Test fun aDeliveryAppRecordsTheRestaurantAndAnOrderTotalIsOnePayment() {
        assertEquals("새봄치킨 길음점" to 25_000L, shop("배달의민족\n결제 완료!\n가게: 새봄치킨 길음점\n결제금액: 25,000원")?.let { it.shop to it.amount })
        assertEquals("새봄치킨 화곡점" to 24_900L, shop("[쿠팡이츠] 결제가 완료되었습니다.\n새봄치킨 화곡점\n총 결제금액 24,900원")?.let { it.shop to it.amount })
        assertNull(shop("[쿠팡이츠] 이번 달 결제가 완료되었습니다.\n새봄치킨 화곡점\n총 결제금액 224,900원"))
        // 가게 이름이 아니라 "가게 사정"이다.
        assertEquals("새봄족발", shop("가게 사정으로 주문이 취소되어 21,500원이 전액 환불되었습니다.\n가게명: 새봄족발")?.shop)
    }

    @Test fun longTextsAreReadInReasonableTime() {
        for (part in listOf("가 ", "결제 ", "신한 ", "12/", "1,", "(", "국민카드 A", "님 ", "가나다라 마바사 ")) {
            // 다른 일로 바쁜 컴퓨터에서는 한 번쯤 늦을 수 있어 세 번까지 잰다. 규칙이 느리면 세 번 모두 넘는다.
            val tries = mutableListOf<Long>()
            while (tries.size < 3 && tries.none { it < 2_000 }) {
                val started = kotlin.time.TimeSource.Monotonic.markNow()
                shop("새봄공방 4,500원 승인\n" + part.repeat(4_000 / part.length))
                tries += started.elapsedNow().inWholeMilliseconds
            }
            assertTrue(tries.last() < 2_000, "$part ${tries}ms")
        }
    }

    @Test fun peopleNumbersAndUnexplainedTextNeverBecomeAShopName() {
        for (text in listOf(
            "카드1234승인\n홍길동\n4,500원 일시불\n12/22 10:11", "카드1234승인\n홍길동님\n4,500원 일시불\n12/22 10:11\n이*희",
            "카드1234승인\n홍*동님\n4,500원 일시불\n12/22 10:11\n010-1234-5678", "카드1234승인\n4,500원\n남궁길동",
            "카드1234승인\n4,500원 일시불\n12/22 10:11\n주문번호20261222001", "카드1234승인\n4,500원\n예금주: 홍길동",
            "카드1234승인\n4,500원\n상품명: 겨울 이불", "구매해 주셔서 감사합니다.\n4,500원 승인", "판매자 홍길동 님\n4,500원 승인",
            "하나(1*2*)승인 홍*동님 4,500원 일시불 12/22 10:11 누적96,700원", "새봄카페\n연두서점\n4,500원 승인",
        )) {
            assertNull(shop(text), text)
            // 결제 경로가 있으면 금액은 남기되 이름은 비운다.
            assertNull(shop("네이버페이\n$text")?.shop, text)
        }
        assertEquals(PaymentChannel.INICIS, shop("4,500원 승인\n(주)케이지이니시스")?.channel)
        assertNull(shop("4,500원 승인\n(주)케이지이니시스")?.shop)
        assertNull(shop("4,500원 승인\nAPPLE.COM/BILL")?.shop)
    }

    @Test fun aShopThatOnlyStartsLikeASubscriptionIsNotThatSubscription() {
        assertEquals("멜론 빙수 강남점", shop("카드1234승인 4,500원 일시불 12/22 10:11 멜론 빙수 강남점")?.shop)
        assertNull(parse("카드1234승인 4,500원 일시불 12/22 10:11 멜론 빙수 강남점")?.shop)
        assertEquals("melon", shop("카드1234승인 4,500원 일시불 12/22 10:11 멜론 정기결제")?.merchantId)
    }

    @Test fun anAmountPartlyPaidWithPointsIsNotReadAsTheRest() {
        // 낸 돈이 전체 금액인지 나머지인지 글만으로는 알 수 없다. 포인트를 낸 돈으로 읽어서도 안 된다.
        for (text in listOf("넷플릭스 결제완료 결제금액 13,500원 중 포인트 3,500원 사용", "티빙 결제금액 9,500원 중 4,500원 결제완료",
            "넷플릭스 승인금액 17,000원 중 7,000원 카드 승인")) assertNull(parse(text), text)
    }

    @Test fun refundsReadTheReturnedAmountAndNeverTheOriginalOne() {
        for ((text, amount, partial) in listOf(
            Triple("카드1234취소 홍*동\n-4,500원 일시불\n12/22 10:11 새봄카페", 4_500L, false),
            Triple("새봄카페 4,500원 결제가 취소됐어요", 4_500L, false),
            Triple("결제취소 완료\n가맹점: 새봄카페\n취소금액: 4,500원", 4_500L, false),
            Triple("카드1234 부분취소\n4,500원\n새봄카페\n원승인금액 14,500원", 4_500L, true),
            Triple("부분취소 완료\n가맹점: 새봄카페\n취소금액: 4,500원\n주문금액: 14,500원", 4_500L, true),
            Triple("새봄카페 원거래 14,500원 부분취소 4,500원", 4_500L, true),
        )) {
            val refund = assertNotNull(shop(text), text)
            assertEquals(Triple("새봄카페", amount, true), Triple(refund.shop, refund.amount, refund.cancelled), text)
            assertEquals(partial, refund.partial, text)
        }
        assertNull(shop("새봄카페 -4,500원 승인"))
    }

    @Test fun branchSuffixesDoNotMergeDifferentBrands() {
        // 지점까지 남기되 합계에서는 한 상호로 묶는다.
        assertEquals("스타벅스강남점", shop("스타벅스강남점 4,500원 승인")?.displayMerchant)
        assertEquals("GS25역삼2호점", shop("GS25역삼2호점 4,500원 승인")?.displayMerchant)
        for ((name, brand) in listOf("스타벅스 강남R점" to "스타벅스", "GS25역삼2호점" to "GS25", "이마트24 수유점" to "이마트24",
            "쿠팡이츠" to "쿠팡이츠", "새봄카페 강남점" to "새봄카페 강남점")) assertEquals(brand, shopBrand(name), name)
        assertEquals("쿠팡이츠", shop("쿠팡이츠 14,500원 승인")?.displayMerchant)
        assertEquals("이마트24", shop("이마트24 4,500원 승인")?.displayMerchant)
        assertNull(shop("스타벅스 이마트 4,500원 승인"))
    }

    @Test fun currencyAndSecurityAbbreviationsMatchWholeWords() {
        assertEquals("insurance", parse("HYUNDAI CAPITAL 보험료 15,000원 승인")?.merchantId)
        assertEquals("spotify", parse("HOTPLACE Spotify 10,900원 승인")?.merchantId)
        assertEquals("netflix", parse("EUROPE Netflix 13,500원 승인")?.merchantId)
        // 목록에 없는 YouTube Music도 자동 감지에서는 놓치지 않게 YouTube로 센다. 이름은 붙여 넣기에서만 나눈다.
        assertEquals("youtube", parse("GOOGLE*YOUTUBE MUSIC 11,990원 승인")?.merchantId)
        reject("넷플릭스 13,500원 승인 USD10", "넷플릭스 13,500원 승인 EUR 9", "OTP123456 넷플릭스 13,500원 승인",
            "ChatGPT API 13,500원 승인", "넷플릭스 13,500원 승인 (JPY)")
    }

    @Test fun foreignChargesKeepTheirOwnCurrencyAndExactAmount() {
        for ((text, currency, amount) in listOf(
            Triple("ChatGPT USD 20.00 해외승인", Currency.USD, 2_000L),
            Triple("[해외승인] OPENAI *CHATGPT SUBSCR \$22.00", Currency.USD, 2_200L),
            Triple("CLAUDE.AI SUBSCRIPTION US\$1,200.50 승인", Currency.USD, 120_050L),
            Triple("해외승인 20.00 USD 12/22 10:11 ChatGPT 누적 1,234,567원", Currency.USD, 2_000L),
            Triple("Spotify 11.99유로 승인", Currency.EUR, 1_199L),
            Triple("넷플릭스 JPY 1,490 승인", Currency.JPY, 1_490L),
            Triple("넷플릭스 1490엔 승인", Currency.JPY, 1_490L),
            Triple("Spotify £11 승인", Currency.GBP, 1_100L),
            Triple("ChatGPT 외화승인 USD 20", Currency.USD, 2_000L),
        )) {
            val payment = assertNotNull(parse(text), text)
            assertEquals(currency to amount, payment.currency to payment.amount, text)
            assertEquals(false, payment.cancelled, text)
        }
        assertEquals(true, parse("ChatGPT USD 20.00 해외승인취소")?.cancelled)
        assertEquals(Currency.KRW, parse("넷플릭스 13,500원 승인")?.currency)
        val notion = shop("12/22 10:11 NOTION LABS USD 10.00 해외승인")
        assertEquals("NOTION LABS" to 1_000L, notion?.shop to notion?.amount)
        reject("ChatGPT -USD 20.00 승인", "ChatGPT USD 0.00 승인", "ChatGPT USD 20.005 승인", "ChatGPT USD 승인",
            "ChatGPT USD 20.00 승인 거절", "ChatGPT 환전 USD 20.00 승인", "ChatGPT 잔액 USD 20.00 승인", "ChatGPT A\$20 승인",
            "ChatGPT USD 20.00 승인 외 2건", "ChatGPT USD 99,999,999.00 승인", "ChatGPT API USD 20.00 승인", "OPENAI USD 20.00 승인")
    }

    private fun missed(text: String, shops: Boolean = false) = PaymentParser.missed(raw.copy(text = text), shops)

    @Test fun completedPaymentsThatCannotBeReadHaveAReason() {
        for ((text, reason) in listOf(
            "ChatGPT USD 20.5 해외승인" to MissReason.FOREIGN,
            "ChatGPT HK\$168.00 해외승인" to MissReason.FOREIGN,
            "ChatGPT ¥3,000 해외승인" to MissReason.FOREIGN,
            "ChatGPT USD 20.00 해외승인 28,900원" to MissReason.FOREIGN,
            "ChatGPT USD 20.00 EUR 18.00 해외승인" to MissReason.FOREIGN,
            "넷플릭스 13,500원 승인 외 1건" to MissReason.SEVERAL,
            "보험료 300,000원 승인 3개월" to MissReason.INSTALLMENT,
            "넷플릭스 원거래 내역 확인 부분취소 3,500원" to MissReason.INSTALLMENT,
            "넷플릭스 13,500원 승인 1,000원 할인" to MissReason.BENEFIT,
            "신한카드 취소 티빙 9,900원" to MissReason.STATUS,
            "넷플릭스 13,500원 승인번호 123456" to MissReason.STATUS,
            "넷플릭스 승인 1만 3,500원" to MissReason.AMOUNT,
            "넷플릭스 승인 13,500원 12,000원" to MissReason.AMOUNT,
            "넷플릭스 Spotify 승인 13,500원" to MissReason.SHOP,
        )) {
            assertNull(parse(text), text)
            assertEquals(reason, missed(text), text)
        }
    }

    @Test fun aPartialRefundKeepsOnlyTheReturnedAmount() {
        for (text in listOf("넷플릭스 3,500원 부분취소", "넷플릭스 부분 취소 3,500원", "넷플릭스 일부취소 완료 3,500원\n누적 100,000원",
            "넷플릭스 부분승인취소 3,500원", "넷플릭스 일부 환불 완료 3,500원")) {
            val refund = assertNotNull(parse(text), text)
            assertEquals(Triple(3_500L, true, true), Triple(refund.amount, refund.cancelled, refund.partial), text)
        }
        assertEquals(false, parse("넷플릭스 13,500원 승인 취소")?.partial)
        reject("넷플릭스 3,500원 부분취소 실패", "넷플릭스 3,500원 부분취소 예정", "넷플릭스 3,500원 부분취소 가능", "넷플릭스 3,500원 일부 환불",
            "넷플릭스 3,500원 부분취소 승인취소", "넷플릭스 13,500원 부분취소 3,500원")
    }

    @Test fun messagesThatAreNotCompletedPaymentsAreNeverCountedAsMissed() {
        for (text in listOf(
            "넷플릭스 13,500원 승인 거절", "넷플릭스 13,500원 결제 실패", "넷플릭스 13,500원 승인 요청", "넷플릭스 13,500원 결제 예정",
            "넷플릭스 13,500원 승인 인증번호 123456", "OTP 123456 넷플릭스 USD 10 승인", "(광고) 넷플릭스 결제완료 고객 5,000원 쿠폰",
            "넷플릭스 신규 콘텐츠 안내", "넷플릭스 할인 이벤트 5,000원", "넷플릭스 승인 안내", "ChatGPT API USD 20 승인",
            "넷플릭스 5만원 이상 승인 시 적립", "이번 달 명세서 넷플릭스 13,500원 승인 내역", "",
        )) assertNull(missed(text, shops = true), text)
        val receipt = raw.copy(text = "ChatGPT USD 20 승인")
        assertNull(PaymentParser.missed(receipt.copy(isGroupSummary = true)))
        assertNull(PaymentParser.missed(receipt.copy(bigText = "가".repeat(4097))))
    }

    @Test fun unknownShopsAreMissedOnlyWhenTheUserAskedToRecordThem() {
        for ((text, reason) in listOf(
            "새봄카페\n연두서점\n4,500원 승인" to MissReason.SHOP, "홍길동\n4,500원 승인" to MissReason.SHOP,
            "카드취소 새봄카페 4,500원" to MissReason.STATUS,
        )) {
            assertNull(missed(text), text)
            assertEquals(reason, missed(text, shops = true), text)
        }
        assertNull(missed("홍길동 500,000원 출금완료", shops = true), "계좌 출금은 결제로 세지 않는다")
    }

    @Test fun aReadableReceiptIsNeverAlsoMissed() {
        val names = listOf("넷플릭스", "전기요금", "새봄카페", "가맹점: 할인마트", "스타벅스강남점")
        val money = listOf("13,500원", "₩13,500", "1만원", "USD 10", "13,500원 잔액 20,000원", "")
        val states = listOf("승인", "승인취소", "취소", "결제완료", "출금완료", "승인 외 2건", "승인 적립 10P", "승인 3개월", "거절", "예정")
        for (name in names) for (value in money) for (state in states) for (shops in listOf(false, true)) {
            val text = "$name $value $state"
            val receipt = raw.copy(text = text)
            if (PaymentParser.parse(receipt, "id", 1, shops) != null) assertNull(PaymentParser.missed(receipt, shops), text)
        }
    }

    private fun reject(vararg examples: String) {
        examples.forEach { assertNull(parse(it), it) }
    }

    @Test
    fun normalizesOnlyTheSelectedFieldsAndPreservesLocalDay() {
        val text = "넷플릭스 13,500원 승인"
        val expected = Payment("digest", "netflix", 13_500, 1L, 86_000_000L)
        assertEquals(expected, parse("$text 1건"))
        assertEquals(expected, parse("$text\n잔액 120,000원"))
        val expanded = raw.copy(title = "카드 승인", text = text,
            bigText = "$text\n누적 이용금액 150,000원\n잔액: 120,000원")
        assertEquals(expected, PaymentParser.parse(expanded, "digest", 1L))
    }

    @Test
    fun acceptsClearKoreanReceiptsForSupportedServices() {
        val examples = listOf(
            Triple("ChatGPT 승인 29,000원", "chatgpt", 29_000),
            Triple("[해외승인] KRW 29,000 OPENAI *CHATGPT", "chatgpt", 29_000),
            Triple("Claude Pro 결제 완료 ￦9,000", "claude", 9_000),
            Triple("14,900 원 승인 GOOGLE*YouTube Premium", "youtube", 14_900),
            Triple("NETFLIX₩13,500 승인", "netflix", 13_500),
            Triple("netflix.com 13500원 결제되었습니다", "netflix", 13_500),
            Triple("일시불 10,900원 Spotify 승인", "spotify", 10_900),
            Triple("MICROSOFT*365 12,500원 승인", "microsoft365", 12_500),
            Triple("MICROSOFT\t365\u202F12,500원\u00A0 \t승인", "microsoft365", 12_500),
            Triple("전기요금 자동이체 완료 35,000원", "power", 35_000),
            Triple("승인 전기요금 35,000원", "power", 35_000),
            Triple("통신비 승인 ₩24,000원", "mobile", 24_000),
            Triple("보험료 15,000원 납부 완료", "insurance", 15_000),
        )
        for ((text, merchant, amount) in examples) {
            assertEquals(Payment("digest", merchant, amount.toLong(), 1L, 86_000_000L), parse(text), text)
        }
    }

    @Test
    fun reversalNeverBecomesAnotherApproval() {
        for (text in listOf(
            "승인취소 넷플릭스 13,500원", "넷플릭스 13,500원 승인 취소",
            "넷플릭스 취소 승인 13500원", "결제 취소 완료\n넷플릭스 KRW 13,500",
            "넷플릭스 13,500원 환불 완료",
        )) {
            assertEquals(Payment("digest", "netflix", 13_500, 1L, 86_000_000L, cancelled = true), parse(text), text)
        }
        reject("넷플릭스 13,500원 구독 취소", "넷플릭스 13,500원 승인 취소 요청",
            "넷플릭스 승인 취소 13,500원 재승인", "넷플릭스 승인 13,500원 취소 가능")
    }

    @Test
    fun negativeAndIncompleteMessagesCannotCreateOrReverseAnApproval() {
        val receipt = "넷플릭스 13,500원"
        assertEquals(false, parse("$receipt 승인")?.cancelled)
        assertEquals(true, parse("$receipt 승인 취소")?.cancelled)
        for (action in listOf("승인", "승인 취소", "취소 승인", "결제 취소")) {
            for (failure in listOf("안 됨", "안됨", "안 돼요", "안 됐습니다", "안 됩니다", "되지 않음",
                "되지 못했습니다", "거절", "실패", "미완료", "미처리", "처리 중", "보류")) {
                reject("$receipt $action $failure")
            }
        }
        reject("$receipt 승인취소 실패", "$receipt 승인: 안-됨", "$receipt 승인 후 취소 안 됨")
        assertNull(PaymentParser.parse(raw.copy(title = "$receipt 승인 취소", bigText = "안 됨"), "id", 1))
    }

    @Test
    fun ignoresNonReceiptsAndAmbiguousChanges() {
        val receipt = "넷플릭스 13,500원 승인"
        for (extra in listOf(
            "인증 번호", "OTP", "본인 확인", "승인 요청", "거절", "결제 실패", "잔액 부족",
            "미승인", "보류", "예정", "승인되지 않았습니다", "할인 혜택", "광고", "무료 체험",
            "부분취소", "일부 환불", "무이자 할부", "3개월", "USD 10", "수수료 100원",
        )) reject("$receipt\n$extra")
        reject("넷플릭스 13,500원", "넷플릭스 다음 달 결제 13,500원", "넷플릭스 13,500원 승인번호",
            "넷플릭스 100원 가승인", "넷플릭스 1원 임시승인",
            "광고성 승인 시 넷플릭스 13,500원", "넷플릭스 13,500원 출금 예정")
    }

    @Test
    fun ambiguousOrMalformedAmountsAreNotGuessed() {
        reject(
            "넷플릭스 승인 잔액 120,000원", "넷플릭스 승인 누적 120,000원",
            "넷플릭스 승인 120,000원(잔액)", "넷플릭스 승인 총 이용금액 120,000원",
            "넷플릭스 승인 13,500원 12,000원", "넷플릭스 승인 13,500원 13,500원",
            "넷플릭스 13,500원 승인 잔액 120,000원 30,000원",
            "넷플릭스 승인 0원", "넷플릭스 승인 -13,500원", "넷플릭스 승인 1.5원",
            "넷플릭스 승인 1,35원", "넷플릭스 승인 1,,350원", "넷플릭스 승인 ₩1만원",
            "넷플릭스 승인 100,000,001원", "넷플릭스 승인 3,000,000,000원",
        )
    }

    @Test
    fun acceptsCompletedBillsAndRejectsMixedAmountsOrNonReceipts() {
        val bill = Payment("digest", "power", 35_000, 1L, 86_000_000L)
        assertEquals(bill, parse("전기요금 35,000\u00a0 원 납부되었습니다"))
        assertEquals(bill, parse("전기요금 KRW   35,000 출금됐어요\n사용 가능 금액 123,456원"))
        reject(
            "넷플릭스 승인 1만3,500원", "넷플릭스 승인 1만 3,500원",
            "넷플릭스 1.5원 승인 13,500원", "넷플릭스 13,500원 승인 5만원",
            "넷플릭스 13,500원 승인 외 1건", "넷플릭스 13,500원 승인 외 2건", "넷플릭스 승인 사용가능금액 20,000원",
            "넷플릭스 승인 예약 13,500원", "넷플릭스 승인취소 접수 13,500원",
            "넷플릭스 승인 13,500원 보안 코드 321654", "넷플릭스 승인 13,500원 €9",
        )
    }

    @Test
    fun rejectsUnsupportedAmbiguousAndNonPaymentNotifications() {
        reject("기타상점 13,500원 승인", "OpenAI 승인 29,000원", "ChatGPT API 승인 29,000원",
            "ClaudeShop 9,000원 승인", "MYNETFLIX 13,500원 승인", "넷플릭스 Spotify 승인 13,500원",
            "MYNETFLIX NETFLIX Spotify 13,500원 승인")
        val receipt = raw.copy(title = "승인", text = "스포티파이 10,900원")
        assertEquals("spotify", PaymentParser.parse(receipt, "digest", 1L)?.merchantId)
        assertNull(PaymentParser.parse(receipt.copy(sourceApp = ""), "digest", 1L))
        assertNull(PaymentParser.parse(receipt.copy(postedAtEpochMillis = -1), "digest", 1L))
        assertNull(PaymentParser.parse(receipt.copy(isGroupSummary = true), "digest", 1L))
        assertNull(PaymentParser.parse(receipt.copy(isOngoing = true), "digest", 1L))
        assertNull(PaymentParser.parse(receipt.copy(bigText = "가".repeat(4097)), "digest", 1L))
        assertNull(PaymentParser.parse(receipt, "", 1L))
        assertNull(PaymentParser.parse(raw, "digest", 1L))
    }
}
