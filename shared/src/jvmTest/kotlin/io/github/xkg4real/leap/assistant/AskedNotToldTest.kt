package io.github.xkg4real.leap.assistant

import kotlin.test.*

/** 이름과 금액을 말했어도 묻는 말이면 기록 카드를 내지 않는다. 카드의 단추를 잘못 누르면 맞던 금액이 바뀐다. */
class AskedNotToldTest {
    private val full = TalkRecords.full
    private val empty = TalkRecords.empty

    private val priced = listOf("넷플릭스 17000원", "헬스장 6만원", "통신비 55000원", "월급 200만원", "적금 30만원", "예금 500만원", "티빙 9900원")
    private val endings = listOf("인가", "이야?", "이었나", "아닌가", "아니야?", "맞아?", "맞죠", "맞나요", "이던가요", "인지 모르겠네", "까지 올랐나", "으로 오른 거야?", "넘나", "넘어?", "이면 비싼 거야?",
        "밖에 안 되나", "나갔나", "더 내야 돼?", "까지 써도 돼?", "이면 얼마 남아?")
    private val choosing = listOf("넷플릭스 17000원으로 바꿀까", "넷플릭스 17000원으로 바꿔야 하나", "넷플릭스 17000원으로 바꾸는 게 나을까", "헬스장 10일로 바꿀지 말지", "월급 350만원으로 바꾸기로 했나",
        "티빙 9900원 매달 5일 추가할까", "티빙 9900원 매달 5일 추가해야 하나", "월세 50만원 매달 1일 추가하는 게 좋아?", "비상금 100만원 적어야 하나", "용돈 20만원 매달 1일 추가할지 말지",
        "넷플릭스 지울까", "헬스장 지워야 하나", "적금 지우는 게 나아?", "월급 지워진 거 아냐", "통신비 지워버릴까", "여행 자금 목표 지울까", "정기예금 지워도 되나",
        "통신비 3일 아닌가", "월급 매달 20일 맞지", "헬스장 10일에 나가나", "만원짜리 구독 있어?", "비상금 천만원 만들기 진행률", "고정비에 구독까지 포함해서 이번달 토탈", "통장에서 통장으로 50만 원 옮겨줄래")

    @Test fun aQuestionWithAnAmountNeverBecomesARecord() {
        val cards = (priced.flatMap { name -> endings.map { "$name$it" } + endings.map { "$name $it" } } + choosing).flatMap { said ->
            listOf(full, empty).mapNotNull { who -> who.respond(said, null).reply.cards.firstOrNull()?.let { "$said → ${it.title} ${it.rows}" } } }
        assertTrue(cards.isEmpty(), cards.joinToString("\n"))
    }

    /** 이름에 든 숫자는 금액이 아니다. */
    @Test fun aNumberInsideANameIsNotAnAmount() {
        for (said in listOf("마이크로소프트 365 얼마야?", "마이크로소프트 365 비싼 거야?", "마소365 비싼 거야?")) full.respond(said, null).reply.let {
            assertFalse("365원" in it.title + it.detail, "$said → ${it.title}")
            assertTrue(it.cards.isEmpty(), said) }
    }

    /** 하겠다는 말은 그대로 기록한다. */
    @Test fun aStatementStillBecomesARecord() {
        for (said in listOf("넷플릭스 17000원으로 바꿔줘", "넷플릭스 17000원으로 올랐어", "넷플릭스 17000원으로 바꾸는 게 좋겠어", "보험료 5만원 매달 10일에 내야 하니까 적어줘", "보험료 매달 10일 5만원 내야 해",
            "티빙 9900원 매달 5일 추가해줘", "월급 350만원으로 올랐어", "헬스장 지워줘", "비상금 100만원 추가해줘", "여행 자금 목표 지워줘"))
            assertEquals(1, full.respond(said, null).reply.cards.size, said)
    }

    /** 말한 금액이나 날짜가 맞는지 물으면 적어 둔 값으로 답한다. 적어 둔 것이 없으면 없다고 한다. */
    @Test fun aGuessedAmountIsCheckedAgainstTheRecord() {
        for ((said, title) in listOf(
            "넷플릭스 13500원 맞아?" to "맞아요. 넷플릭스는 월 13,500원으로 적혀 있어요", "헬스장 6만원인가" to "헬스장은 월 50,000원으로 적혀 있어요",
            "월급 200만원이었나" to "월급은 매월 3,000,000원으로 적혀 있어요", "대출 500만원 남았나" to "대출은 6,000,000원으로 적혀 있어요",
            "챗지피티 29000원이지?" to "ChatGPT는 2건이고 합하면 월 58,000원이에요", "티빙 9900원인가" to "‘티빙’ 기록은 없어요",
            "통신비 3일 아닌가" to "통신비는 매월 25일로 적혀 있어요", "월급 25일이지?" to "맞아요. 월급은 매월 25일로 적혀 있어요",
            "스타벅스 5600원 맞아?" to "12월 스타벅스 결제 5,600원", "넷플릭스 17000원 나갔나" to "12월 넷플릭스 결제 13,500원",
            "여행 자금 목표 지울까" to "여행 자금 목표를 지워도 모은 돈은 그대로예요", "넷플릭스 지울까" to "넷플릭스 기록을 지워도 실제 결제는 그대로예요",
        )) assertEquals(title, full.respond(said, null).reply.title, said)
        for ((said, title) in listOf("넷플릭스 13500원 맞나" to "‘넷플릭스’ 기록은 없어요", "월급 200만원인가" to "등록한 월급 일정이 없어요", "대출 100만원 남았나" to "기록한 대출 금액이 없어요", "목표 200만원이었나" to "아직 정한 목표가 없어요"))
            assertEquals(title, empty.respond(said, null).reply.title, said)
    }

    /** 실제 앱이 넘기는 목표의 글은 여러 줄이다. 제목과 같은 남은 돈을 설명에서 되풀이하지 않는다. */
    @Test fun theGoalAnswerDoesNotRepeatItself() {
        val goal = GoalView("g", "여행 자금", "저축 목표 · 2027-06까지 직접 확인한 일정 기준\n1,050,000원 / 1,500,000원\n남은 450,000원 · 이번 달 포함 7개월\n월초 기준 월 목표 64,286원",
            target = 1_500_000, deadline = io.github.xkg4real.leap.date.YearMonth.of(2027, 6))
        val reply = Assistant(emptyList(), io.github.xkg4real.leap.date.LocalDate.of(2026, 12, 26).toEpochDay(), emptyList(), demo = false, goals = listOf(goal)).respond("여행 자금 얼마 남았어", null).reply
        assertEquals("여행 자금은 450,000원 남았어요", reply.title)
        assertEquals("저축 목표 · 2027년 6월까지 직접 확인한 일정 기준\n모은 돈 1,050,000원 · 목표 1,500,000원\n이번 달 포함 7개월\n월초 기준 월 목표 64,286원", reply.detail)
    }
}
