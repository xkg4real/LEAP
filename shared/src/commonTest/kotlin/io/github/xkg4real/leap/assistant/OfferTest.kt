package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.SHOP
import io.github.xkg4real.leap.date.LocalDate
import kotlin.test.*

/** 한 말에 따라 바깥에 맡길 수 있는 것이 정해진다. 화면은 여기서 정한 것만 보내기를 제안한다. */
class OfferTest {
    private class Path(override val reach: Reach, override val takesRecords: Boolean = true) : QuestionRouter {
        override val provider = "시험"
        override suspend fun route(question: String) = RouteResult.Unavailable
    }

    private fun app(demo: Boolean = false) = Assistant(emptyList(), LocalDate.of(2026, 12, 27).toEpochDay(), listOf(
        SampleCharge("n", "넷플릭스", 13_500, 5, false, 0, service = "netflix"),
        SampleCharge("g", "한빛피트니스", 55_000, 10, false, 0, service = CUSTOM_SERVICE)), demo = demo,
        bankPlans = listOf(BankPlan("b", BankKind.TRANSFER, "수민이 용돈", 100_000, 5)))
    /** 이름에 기호와 날짜가 있고, 엔진이 모르는 공간과 확인할 일의 이름도 있는 기록. */
    private fun named(demo: Boolean = false) = Assistant(emptyList(), LocalDate.of(2026, 12, 27).toEpochDay(), listOf(
        SampleCharge("a", "헬스장(강남)", 55_000, 10, false, 0, service = CUSTOM_SERVICE),
        SampleCharge("b", "솔", 5_000, 10, false, 0, service = CUSTOM_SERVICE),
        SampleCharge("c", "Sumin's Gym", 5_000, 10, false, 0, service = CUSTOM_SERVICE)), demo = demo,
        bankPlans = listOf(BankPlan("d", BankKind.SAVINGS, "결혼-적금", 100_000, 5), BankPlan("e", BankKind.SAVINGS, "적금 2", 100_000, 5)),
        goals = listOf(GoalView("g", "5월 이사 자금", "")), otherNames = listOf("이혼 준비방", "구독"))

    private val own = Path(Reach.BOTH)

    @Test fun aQuestionLeavesOnlyWhenThereIsNothingToHide() {
        for (text in listOf("넷플 저번에 얼마나 뜯긴 거려나", "요새 구독이 뭐가 있더라")) assertSame(Offer.Question, app().offer(text, own), text)
        for (text in listOf(
            "한빛피트니스 저번에 얼마나 뜯긴 거려나", "수민이 용돈 저번에 언제 나갔더라", "월급 300만원이면 얼마나 남을까", "25일에 뭐가 나가더라",
            "연봉 오천인데 얼마나 쓰는 게 맞아?", "대출이 이억인데 구독 좀 줄일까?", "칠일에 뭐가 나가더라", "유월에 뭐가 나가더라", "이십오 일에 뭐가 나가더라",
            "통신비를 45,000원으로 바꾸면 얼마나 아껴?", "애플뮤직이 8900원이던데 갈아탈까 말까", "매달 9,900원짜리 하나 더 볼까 어때", "코웨이 3개월마다 그거 뭐였지",
        )) assertSame(Offer.Private, app().offer(text, own), text)
    }

    @Test fun aRecordLeavesWithItsFiguresAndOwnNamesHidden() {
        for ((text, masked) in listOf(
            "왓챠를 요새 본다고 매달 3일에 9900원" to "왓챠를 요새 본다고 매달 [날짜1]에 [금액1]",
            "한빛피트니스 이번에 6만원으로 올랐네" to "[항목1] 이번에 [금액1]으로 올랐네",
            "수민이 용돈 이제 안 보내" to "[항목1] 이제 안 보내",
            "적금 30만원 매달 5일 적어 줄래?" to "적금 [금액1] 매달 [날짜1] 적어 줄래?",
        )) assertEquals(masked, assertIs<Offer.Record>(app().offer(text, own), text).masked.text, text)
        assertSame(Offer.Unmasked, app().offer("회원 12345번 그거 적어 줘", own))
    }

    @Test fun anOwnNameIsHiddenHoweverItIsWritten() {
        for (demo in listOf(false, true)) {
            for ((text, masked) in listOf(
                "헬스장 강남 이번에 올랐네" to "[항목1] 이번에 올랐네",
                "헬스장(강남)이 이번에 올랐네" to "[항목1]이 이번에 올랐네",
                "SUMIN’S GYM 이제 안 다녀" to "[항목1] 이제 안 다녀",
                "결혼 적금 이제 안 넣어" to "[항목1] 이제 안 넣어",
                "솔이 이번에 올랐네, 솔직히 비싸" to "[항목1]이 이번에 올랐네, 솔직히 비싸",
                "5월 이사 자금 이제 안 모아" to "[항목1] 이제 안 모아",
                "이혼 준비방 이제 안 볼래" to "[항목1] 이제 안 볼래",
                // "적금 2"라는 이름이 있어도 2만원은 금액이다.
                "적금 2만원으로 올렸어" to "적금 [금액1]으로 올렸어",
            )) assertEquals(masked, assertIs<Offer.Record>(named(demo).offer(text, own), text).masked.text, text)
            for (text in listOf("이혼 준비방 저번에 뭐가 있었더라", "헬스장 강남 저번에 얼마나 뜯긴 거려나", "5월 이사 자금 저번에 뭐였더라"))
                assertSame(Offer.Private, named(demo).offer(text, own), text)
            // 누구나 쓰는 말로 지은 이름은 가리지 않는다. 가리면 구독을 묻는 말을 하나도 맡길 수 없다.
            assertSame(Offer.Question, named(demo).offer("요새 구독이 뭐가 있더라", own))
        }
    }

    /** 가맹점 기록을 켠 사람. 알림에서 읽은 이름은 직접 적은 적이 없다. */
    private fun paid(demo: Boolean = false): Assistant {
        val today = LocalDate.of(2026, 12, 27).toEpochDay()
        return Assistant(emptyList(), today, listOf(SampleCharge("n", "넷플릭스", 13_500, 5, false, 0, service = "netflix")), demo = demo,
            receipts = listOf("별빛정신과의원", "새봄약국 강남점", "넷플릭스").mapIndexed { i, name -> Payment("p$i", SHOP, 30_000, today - i, 0, source = "KB Pay", shop = name) } +
                Payment("n", "netflix", 13_500, today - 5, 0, source = "KB Pay"))
    }

    @Test fun aShopReadFromANotificationStaysOnThePhone() {
        for (text in listOf("별빛정신과의원 저번에 얼마 나갔더라", "이번 달 별빛정신과의원에 얼마 썼어?", "새봄약국 강남점에 저번에 얼마나 뜯긴 거려나", "새봄약국 저번에 얼마나 뜯긴 거려나", "별빛정신과의워에 얼마 썼어?")) {
            assertSame(Offer.Private, paid().offer(text, own), text)
            assertFalse(paid().maySend(text, Reach.BOTH), text)
        }
        assertEquals("[항목1] 이번에 [금액1]으로 올랐네", assertIs<Offer.Record>(paid().offer("별빛정신과의원 이번에 6만원으로 올랐네", own)).masked.text)
        // 누구나 아는 서비스는 알림에서 읽었어도 가리지 않는다. 가리면 넷플릭스를 묻는 말을 맡길 수 없다.
        assertSame(Offer.Question, paid().offer("넷플릭스 저번에 얼마나 뜯긴 거려나", own))
    }

    /** 다 읽기 전에는 어느 말이 가게의 이름인지 모른다. 내역은 읽었고 감지 중지만 확인하지 못했으면 이름을 안다. */
    @Test fun nothingLeavesBeforeTheShopNamesAreKnown() {
        val today = LocalDate.of(2026, 12, 27).toEpochDay()
        val clinic = listOf(Payment("p", SHOP, 30_000, today, 0, source = "KB Pay", shop = "별빛정신과의원"))
        fun app(access: DetectionAccess, demo: Boolean = false, unread: Boolean? = null, receipts: List<Payment> = emptyList()) = listOf(SampleCharge("n", "넷플릭스", 13_500, 5, false, 0, service = "netflix")).let { charges ->
            if (unread == null) Assistant(emptyList(), today, charges, demo, access = access, receipts = receipts) else Assistant(emptyList(), today, charges, demo, access = access, receipts = receipts, unread = unread)
        }
        val said = listOf("별빛정신과의원 저번에 얼마 나갔더라", "별빛정신과의원 이번에 6만원으로 올랐네", "넷플릭스 저번에 얼마나 뜯긴 거려나")
        for (text in said) for (closed in listOf(app(DetectionAccess.LOADING), app(DetectionAccess.FAILED), app(DetectionAccess.READY, demo = true, unread = true))) {
            assertSame(Offer.Unread, closed.offer(text, own), text)
            assertSame(Offer.Unread, closed.offer(text, Path(Reach.BOTH, takesRecords = false)), text)
            assertFalse(closed.maySend(text, Reach.BOTH), text)
            assertNull(closed.mask(text, Reach.BOTH), text)
        }
        assertSame(Offer.None, app(DetectionAccess.FAILED, demo = true).offer(said.last(), Path(Reach.RECORDS)))
        val read = app(DetectionAccess.FAILED, unread = false, receipts = clinic)
        assertSame(Offer.Private, read.offer(said[0], own))
        assertSame(Offer.Question, read.offer(said[2], own))
    }

    @Test fun anOwnNameWithATypoIsStillAnOwnName() {
        val today = LocalDate.of(2026, 12, 27).toEpochDay()
        val app = Assistant(emptyList(), today, listOf(SampleCharge("g", "한빛피트니스 강남점", 55_000, 10, false, 0, service = CUSTOM_SERVICE)), demo = false,
            bankPlans = listOf(BankPlan("b", BankKind.TRANSFER, "장모님 용돈", 100_000, 5)), goals = listOf(GoalView("g", "결혼 자금", "")))
        for (text in listOf("한빛피드니스 강남점 얼마야?", "장모님 용든 얼마야?", "결혼 자긍 얼마 모았어?")) assertSame(Offer.Private, app.offer(text, own), text)
        // 예시를 둘러보는 엔진은 내 기록의 이름만 받는다. 그 이름도 틀리게 적을 수 있다.
        val example = Assistant(emptyList(), today, emptyList(), demo = true, otherNames = listOf("한빛피트니스 강남점", "별빛정신과의원"))
        for (text in listOf("한빛피드니스 강남점 얼마야?", "한빛피트니스 얼마야?", "별빛정싱과의원 저번에 얼마 나갔더라")) assertSame(Offer.Private, example.offer(text, own), text)
        // 가릴 자리를 모르는 이름은 번호로 바꾸지 못하므로 기록하는 말도 보내지 않는다.
        assertSame(Offer.Unmasked, app.offer("장모님 용든 이제 안 보내", own))
    }

    /** 답하는 쪽은 줄여 부르거나 조금 틀린 이름도 알아듣는다. 보내는 쪽이 그만큼 알아보지 못하면 가려야 할 이름이 나간다. */
    @Test fun aShortenedOrSlightlyWrongNameIsStillAnOwnName() {
        val today = LocalDate.of(2026, 12, 27).toEpochDay()
        val app = Assistant(emptyList(), today, listOf("민지과외비", "민지", "Sumin's Gym", "헬스장", "통신비 가족", "넷플릭스 가족").mapIndexed { i, name ->
            SampleCharge("c$i", name, 55_000, 10, false, 0, service = CUSTOM_SERVICE) }, demo = false, bankPlans = listOf(BankPlan("b", BankKind.TRANSFER, "장모님 용돈", 100_000, 5)),
            receipts = listOf(Payment("p", SHOP, 30_000, today, 0, source = "KB Pay", shop = "별빛정신과의원")))
        for (text in listOf("민지과외 얼마야?", "민지과외가 얼마더라", "민자 얼마야?", "sumins gim 얼마야?", "sumin gym 얼마야?", "헬스 얼마야?", "장모님 얼마 보냈지?",
            "별빛정신과 얼마 썼어?", "별빛정 신과에 얼마 썼어?", "지난달별빛정신과얼마나왔어", "별빛정신 얼마 썼어?", "별빗정신과 얼마 썼어?")) {
            assertSame(Offer.Private, app.offer(text, own), text)
            assertFalse(app.maySend(text, Reach.BOTH), text)
        }
        assertEquals("[항목1] [금액1]으로 올랐네", assertIs<Offer.Record>(app.offer("별빛정신과 6만원으로 올랐네", own)).masked.text)
        assertSame(Offer.Unmasked, app.offer("별빗정신과 6만원으로 올랐네", own))
        // 이름의 앞부분이 누구나 쓰는 말이면 이름이 아니다. 가리면 통신비를 묻는 말을 맡길 수 없다.
        for (text in listOf("통신비 저번에 얼마나 뜯긴 거려나", "넷플릭스 저번에 얼마나 뜯긴 거려나", "요새 구독이 뭐가 있더라")) assertSame(Offer.Question, app.offer(text, own), text)
    }

    @Test fun aPathWithoutRecordsAlsoKeepsAmountsAndGoalNames() {
        val questions = Path(Reach.RECORDS, takesRecords = false)
        for (text in listOf("5월 이사 자금 저번에 뭐였더라", "이혼 준비방 저번에 뭐가 있었더라", "연봉 오천인데 구독은 적당한가", "대출이 이억이야"))
            assertSame(Offer.None, named().offer(text, questions), text)
    }

    @Test fun anAnswerToAQuestionOfTheAppIsNotSentAsARecordOfItsOwn() {
        for (text in listOf("25일이야", "9900원", "수민이 용돈", "회원 12345번")) assertSame(Offer.None, app().offer(text, own, answering = true), text)
        assertSame(Offer.Question, app().offer("그건 잘 모르겠어", own, answering = true))
    }

    @Test fun eachPathServesOnlyItsOwnConversations() {
        val text = "왓챠를 요새 본다고 매달 3일에 9900원"
        for (demo in listOf(false, true)) assertIs<Offer.Record>(app(demo).offer(text, own))
        assertSame(Offer.None, app(demo = true).offer(text, Path(Reach.RECORDS)))
        assertSame(Offer.None, app().offer(text, Path(Reach.EXAMPLES)))
        assertSame(Offer.None, app(demo = true).offer("넷플 저번에 얼마나 뜯긴 거려나", Path(Reach.RECORDS)))
        // 기록을 맡지 않는 통로는 금액이나 이름이 있는 말을 아예 제안하지 않는다.
        val questions = Path(Reach.RECORDS, takesRecords = false)
        assertSame(Offer.None, app().offer(text, questions))
        assertSame(Offer.None, app().offer("수민이 용돈 저번에 언제 나갔더라", questions))
        assertSame(Offer.Question, app().offer("넷플 저번에 얼마나 뜯긴 거려나", questions))
    }
}
