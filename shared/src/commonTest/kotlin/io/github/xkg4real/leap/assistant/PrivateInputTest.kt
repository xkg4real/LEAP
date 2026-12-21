package io.github.xkg4real.leap.assistant

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrivateInputTest {
    @Test fun rejectShortPinAndOtpVariantsWithoutBlockingDatesAndOrdinaryLabels() {
        for (value in listOf("PIN 1234", "card PIN 4567", "1234 인증", "Ｐ．Ｉ．Ｎ １２３４", "핀 번호는 51", "핀 1-2-3-4",
            "ＯＴＰ 123", "오티피", "인증 321", "인증번 12", "코드 １２３４", "1 2 3 4", "ＣＶＶ １２３",
            "ＰＡＳＳＷＯＲＤ", "저축＠목표", "12-345")) {
            assertTrue(PrivateInput.mayContainSecret(value), value)
        }
        for (value in listOf("2027년 여행 적금", "이번 달 저축할 수 있는 돈이 얼마야?", "CMA 이체일 알려줘",
            "쇼핑", "Shopping", "5000원", "목표 진행 상황 보여줘", "고정비 12개월")) {
            assertFalse(PrivateInput.mayContainSecret(value), value)
        }
    }

    @Test fun rejectCredentialsAndNumberSequencesEvenWithSeparators() {
        for (value in listOf("123-456-789", "１２３４５６", "010 1234 5678", "a@example.org",
            "o.t.p 9999", "인 증 번 호", "계좌 번호", "카드번호", "비밀번호", "보안코드", "CVC 123")) {
            assertTrue(PrivateInput.mayContainSecret(value), value)
        }
        for (value in listOf("구독료 1년이면 얼마야?", "CMA 2", "2027년 적금", "12월 결제", "Spotify 구독료")) {
            assertFalse(PrivateInput.mayContainSecret(value), value)
        }
    }
}
