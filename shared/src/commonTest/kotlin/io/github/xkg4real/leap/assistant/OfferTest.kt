package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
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
