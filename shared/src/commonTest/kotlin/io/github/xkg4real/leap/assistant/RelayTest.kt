package io.github.xkg4real.leap.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RelayTest {
    @Test fun noExternalActionForLookupOrUnrelatedText() {
        for (text in listOf("이번 달 얼마 나가?", "구독 몇 개야?", "다음 월급일은?", "넷플릭스 17000원 매달 5일",
            "ㅇㅇ", "계좌 잔액 알려줘", "오늘 기분을 분석해 줘", "날씨 어때?", "월급은 언제야?"))
            assertEquals(RelayTask.DEVICE, relayTask(text), text)
    }

    @Test fun analysisAndFollowUpButNotUnrelatedTopics() {
        for (text in listOf("지난 3개월 소비를 분석하고 저축 계획을 다시 짜줘", "적금 일정을 70만 원으로 바꾸고 점검도 해 줘",
            "구독 5개 정리하고 다음 달 예산도 재설정해줘", "생활비를 어떻게 줄이면 좋을까?"))
            assertEquals(RelayTask.ANALYSIS, relayTask(text), text)
        assertEquals(RelayTask.DEVICE, relayTask("그럼 다음 달은 어떨까?"))
        assertEquals(RelayTask.DEVICE, relayTask("이건 날씨 분석해 줘", true))
        assertEquals(RelayTask.DEVICE, relayTask("일기 내용을 정리해 줘", true))
        assertEquals(RelayTask.ANALYSIS, relayTask("그럼 다음 달은 어떨까?", true))
        assertEquals(RelayTask.BUDGET, relayTask("월 입금 320만원으로 1년 예측 초안"))
    }

    @Test fun explicitPrivacyRequestAlwaysWins() {
        for (prefix in listOf("기기에서만", "외부 AI 쓰지 말고", "서버로 전송은 하지 말고", "클라우드 호출하지 마",
            "온라인 전송 없이", "AI 없이", "외부로 보내지 마", "휴대폰 안에서만", "전송 금지",
            "서버에 안 보내고", "외부 AI 사용하지 않고", "서버를 거치지 않고", "외부로 넘기지 마")) {
            val question = "$prefix 월 350만 원 예측 초안을 작성하고 소비 분석해 줘"
            assertTrue(deviceOnlyRequest(question), prefix)
            assertEquals(RelayTask.DEVICE, relayTask(question, true), prefix)
        }
    }
}
