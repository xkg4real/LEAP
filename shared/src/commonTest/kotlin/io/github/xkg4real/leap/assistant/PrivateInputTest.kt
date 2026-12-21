package io.github.xkg4real.leap.assistant

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrivateInputTest {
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
