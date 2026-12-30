package io.github.xkg4real.leap.assistant

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 정규식 엔진이 기기마다 달라 아이폰에서도 돌린다. 서버와 함께 쓰는 예(ml/leaks.json) 전부는 [SecretsTest]가 JVM에서 본다. */
class TellsSecretTest {
    @Test
    fun aValueWrittenWithItsNameIsHeldBack() {
        for (text in listOf(
            "비번은 1234야", "비밀번호 9876", "인증번호 482913", "[Web발신] 인증번호[482913]", "1234가 내 비밀번호야", "PIN 1234", "Your verification code is 123456",
            "비밀번호: sample2!", "공유기 암호는 abcd1234인데 통신비를 줄이려면?", "내 비밀번호는 abcd", "암호는 sample이에요", "{\"비밀번호\":\"sample22\"}",
            // 전각 글자와 보이지 않는 글자를 섞어도 같다.
            "９８７６이 우리 패스워드", "ＰＡＳＳＷＤ＝sample22", "암\u200b호는 abcd1234",
        )) {
            assertTrue(text.tellsSecret(), text)
            assertTrue(holdsSecret(text, null), text)
        }
    }

    @Test
    fun aNumberThatIsNotTheValueIsNot() {
        for (text in listOf(
            "비밀번호 변경", "비밀번호 100일마다 변경", "비밀번호 2026-12-29 변경", "인증번호 6자리", "비밀번호 12자 이상", "비밀번호는 Google에서 관리해요",
            "shopping 1234", "1Password 299달러", "암호 바꾸는 데 얼마 들어?", "{\"name\":\"비밀번호\",\"amount\":\"17,000원\"}",
        )) assertFalse(text.tellsSecret(), text)
        for (text in listOf("암호화폐 얼마나 샀어?", "패스워드 관리 앱 5,000원 매달 3일", "넷플릭스 17,000원 매달 5일")) assertFalse(holdsSecret(text, null), text)
    }
}
