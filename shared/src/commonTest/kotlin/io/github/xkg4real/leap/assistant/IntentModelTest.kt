package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.assistant.QuestionIntent.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IntentModelTest {
    private fun expect(intent: QuestionIntent, vararg questions: String) {
        for (question in questions) {
            assertEquals(intent, IntentModel.predict(question), question)
            if (intent != HELP && intent != UNKNOWN) assertTrue(IntentModel.supportsScope(question), question)
        }
    }

    @Test fun suggestedQuestionsHaveStableTopics() {
        expect(TOTAL, "이번 달 정기지출 얼마야?")
        expect(PAID, "이미 낸 돈은?")
        expect(UPCOMING, "다음 결제는 언제야?", "앞으로 얼마 나가?")
        expect(SUBSCRIPTIONS, "구독료는 얼마야?", "구독료 얼마야?")
        expect(FIXED, "고정비가 왜 늘었어?")
        expect(REVIEW, "오늘 확인할 구독은?", "내 해지 기록 보여줘")
        expect(CANCEL, "해지 방법 알려줘", "넷플릭스 해지 방법 알려줘", "챗GPT 취소하려면?")
        expect(INQUIRY, "이중 결제가 됐어", "재결제 문의 문구", "재결제 문의 문구 써줘")
        expect(SAVINGS, "지출을 줄이려면?", "지출 줄이는 방법")
        expect(HELP, "할 수 있는 일", "안녕")
    }

    // 학습 문장과 다른 조사, 어순, 질문 표현을 사용한다.
    @Test fun unseenPaymentParaphrases() {
        expect(TOTAL, "한 달에 총 얼마 나가요?", "내 정기지출 합계는 어떻게 돼?")
        expect(PAID, "벌써 낸 돈이 얼마지?", "지금까지 쓴 돈이 궁금해요.")
        expect(UPCOMING, "앞으로 나갈 돈은 얼마나 돼?", "다음 출금일은 언제죠?")
        expect(SUBSCRIPTIONS, "제가 구독 중인 서비스는?", "월 구독료가 얼마나 돼?")
        expect(FIXED, "고정비가 왜 오른 거야?", "고정비 변동 내역이 궁금해")
    }

    @Test fun unseenIntentParaphrasesAndSpacing() {
        expect(REVIEW, "오늘 확인할 게 남았어?", "내 해지 신청 기록은?")
        expect(CANCEL, "유 튜 브 프리미엄 어떻게 취소하나요?", "NETFLIX 해지하려면 어떻게 해야 돼?")
        expect(INQUIRY, "해지했는데 또 청구가 됐어요", "이중 결제 문의 문구를 만들어줘")
        expect(SAVINGS, "구독료 절약하려면 어떻게 해?", "정기지출을 줄이는 방법이 있을까?")
        expect(HELP, "어떤 질문을 할 수 있어요?", "앱 사용법이 궁금해요")
    }

    @Test fun rejectsUnrelatedAndAmbiguousQuestions() {
        expect(UNKNOWN, "내일 비 올까", "오늘의 추천 영화", "이모티콘 보여줘", "친구 생일은 언제야",
            "계좌 이체 부탁해", "카드번호가 뭐예요?", "휴대폰 사도 돼?", "Spotify Premium", "얼마야?")
    }

    @Test fun unrecognizedMerchantsNeverCountAsAnUnscopedQuestion() {
        for (question in listOf(
            "가상상점 구독료 얼마야?", "쿠팡 중복 결제 있어?", "유튜브와 가상상점 구독료", "이번 달 디즈니 구독료",
            "중복 결제 있어? 쿠팡", "재결제 문의 문구 가상상점", "Apple TV+ 정기결제 감지", "가 상상점구독료",
        )) assertFalse(IntentModel.supportsScope(question), question)
        expect(SUBSCRIPTIONS, "티빙 구독료 얼마야?", "이번 달 Disney+ 구독료", "웨이브 구독료 얼마야?")
        expect(TOTAL, "전체 합계")
    }

    @Test fun supportsNotificationReviewAndSavingsWithoutAcceptingActions() {
        expect(INSIGHTS, "통신비 가격 인상", "가격 인상된 구독 있어?", "구독료 인상", "정기결제 감지 내역 보여줘", "이번 달 감지 내역")
        expect(INQUIRY, "이번 달 중복 결제 있어?", "해지 후 재청구 있어?", "재청구 문의 문구")
        expect(SAVINGS, "고정비 절약 방법", "넷플릭스 절약 방법")
        expect(UNKNOWN, "중복 결제 환불해줘", "정기결제 취소해줘", "해지 후 재청구 결제 막아줘", "정기결제 감지 꺼줘")
    }

    @Test fun rejectsFinancialActionsAndInvestmentAdviceEvenWithRelevantPhrases() {
        expect(UNKNOWN, "구독료로 주식 추천해줘", "이번 달 정기지출 투자 종목", "코인 매수할까?",
            "넷플릭스 구독 해지해 줘", "챗GPT 취소해 주세요", "재결제 문의 문구 보내줘",
            "정기지출을 대신 결제해줘", "월정액 환불해줘", "보험료 내줘")
    }

    // 제품이 바로 답해야 할 질문이다. 비슷한 어순의 해지 기록이나 재청구와 섞이면 안 된다.
    @Test fun coreQuestionsAreNotConfusedWithNeighbouringTopics() {
        expect(TOTAL, "이번 달에 얼마가 자동으로 빠져나가?")
        expect(INSIGHTS, "어떤 구독이 가격을 인상했어?", "가격 올린 구독 있어?", "넷플릭스 요금 올랐어?")
        expect(INQUIRY, "해지했는데 다시 청구된 서비스가 있어?", "해지한 구독이 또 청구됐어?", "취소한 구독이 또 결제됐어?")
        expect(SAVINGS, "이번 달에는 무엇을 줄이는 것이 효과적이야?", "이번 달에 뭘 줄이면 좋을까?")
        expect(UPCOMING, "넷플릭스 언제 결제돼?", "보험료 언제 결제돼?")
        expect(CANCEL, "티빙 해지하는 방법 알려줘")
        expect(REVIEW, "해지 기록 보여줘")
        for (question in listOf("택시 요금 올랐어?", "비행기 예약 취소했는데 또 결제됐어")) {
            assertFalse(IntentModel.supportsScope(question), question)
        }
        expect(UNKNOWN, "삼성전자 주가 올랐어?", "해지했는데 또 결제된 거 환불해줘")
    }

    @Test fun inputLengthIsBoundedAndTrainingDoesNotUseHistory() {
        val question = "이번 달 정기지출 얼마야?"
        expect(TOTAL, question.padEnd(200))
        expect(UNKNOWN, "", "  ", "???", "원", question.padEnd(201))
        repeat(5) { expect(UNKNOWN, "단어없는문장") }
        expect(TOTAL, question)
    }

    @Test
    fun moneyAlreadyPaidIsNeverReadAsTheScheduledTotal() {
        for (question in listOf("지금까지 빠져나간 정기지출은?", "이미 나간 정기지출 얼마야?", "벌써 빠져나간 돈 합계")) {
            assertEquals(QuestionIntent.PAID, IntentModel.predict(question), question)
        }
        for (question in listOf("이번 달 정기지출 합계", "자동으로 빠져나가는 돈 얼마야")) {
            assertEquals(QuestionIntent.TOTAL, IntentModel.predict(question), question)
        }
    }

    // 0.9.7에서 알아듣는 말을 넓혔다. 뜻이 반대인 질문을 섞어 읽으면 안 된다.
    @Test fun everydayPhrasingKeepsItsMeaning() {
        expect(SUBSCRIPTIONS, "구독료만 합치면 얼마야", "구독료 내역 좀 볼 수 있을까요?")
        expect(FIXED, "고정비만 합치면 얼마지", "고정비로 뭐 나가는지 알려주세요")
        expect(TOTAL, "구독료랑 고정비 합치면 얼마야?")
        expect(UPCOMING, "아직 안 나간 정기지출 뭐 있어?")
        expect(PAID, "벌써 나간 정기지출 뭐 있어?")
        expect(CANCEL, "멜론 어디서 해지하면 돼?")
        expect(REVIEW, "해지한 구독 목록 보고 싶어요")
        // 일부만 물었는데 지금 내는 구독료 전체를 답하면 안 된다.
        for (which in listOf("해지한", "취소한", "끊은", "중지한", "탈퇴한", "해지할", "끝난", "새로 추가한", "새로 등록한", "확인한", "또 나간")) {
            for (rest in listOf("구독 목록 보여줘", "구독 목록 보고 싶어요", "구독 얼마야", "구독료 합치면 얼마야", "고정비 목록 보여줘", "구독 몇 개야")) {
                val intent = IntentModel.predict("$which $rest")
                assertTrue(intent in setOf(REVIEW, INSIGHTS, INQUIRY, UNKNOWN), "$which $rest → $intent")
            }
        }
        for (question in listOf("치과 언제 나가?", "네일 얼마야?", "커피값 줄이고 싶어요")) assertFalse(IntentModel.supportsScope(question), question)
    }
}
