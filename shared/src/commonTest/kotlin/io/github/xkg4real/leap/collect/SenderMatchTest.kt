package io.github.xkg4real.leap.collect

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 보낸 곳 이름과 번호는 형식만 흉내 낸 예시다. */
class SenderMatchTest {

    @Test
    fun matchesTheSameNameIgnoringSpacesAndCase() {
        val senders = setOf("OO카드")
        assertTrue(SenderMatch.matches("OO카드", senders))
        assertTrue(SenderMatch.matches("  OO카드 ", senders))
        assertTrue(SenderMatch.matches("oo카드", senders))
        assertTrue(SenderMatch.matches("OO  은행", setOf("OO 은행")))
    }

    @Test
    fun doesNotMatchByContainment() {
        // 친구 이름이나 단체방 이름이 우연히 보낸 곳 이름을 품고 있어도 걸리지 않아야 한다.
        val senders = setOf("OO카드")
        assertFalse(SenderMatch.matches("OO카드 모임", senders))
        assertFalse(SenderMatch.matches("OO", senders))
        assertFalse(SenderMatch.matches("XOO카드", senders))
    }

    @Test
    fun comparesPhoneNumbersByDigits() {
        val senders = setOf("1588-0000", "010-1234-5678")
        assertTrue(SenderMatch.matches("15880000", senders))
        assertTrue(SenderMatch.matches("1588 0000", senders))
        assertTrue(SenderMatch.matches("+82 10-1234-5678", senders))
        assertTrue(SenderMatch.matches("+821012345678", senders))
        assertFalse(SenderMatch.matches("1588-0001", senders))
    }

    @Test
    fun keepsLettersInNamesThatHoldDigits() {
        // 숫자가 섞인 이름은 전화번호로 보지 않는다.
        assertEquals("oo카드 24", SenderMatch.normalize("OO카드 24"))
        assertFalse(SenderMatch.matches("24", setOf("OO카드 24")))
    }

    @Test
    fun shortNumbersStayAsTheyAre() {
        // 숫자 두 자리 이하는 번호로 다루지 않는다.
        assertEquals("12", SenderMatch.normalize(" 12 "))
    }

    @Test
    fun emptyTitlesAndSendersNeverMatch() {
        assertFalse(SenderMatch.matches(null, setOf("OO카드")))
        assertFalse(SenderMatch.matches("   ", setOf("OO카드")))
        assertFalse(SenderMatch.matches("OO카드", emptySet()))
        assertFalse(SenderMatch.matches("   ", setOf("  ")))
    }

    @Test
    fun parsesACommaOrLineSeparatedList() {
        assertEquals(
            setOf("OO카드", "1588-0000", "XX 은행"),
            SenderMatch.parseList(" OO카드, 1588-0000 ,\nXX  은행,, "),
        )
        assertEquals(emptySet(), SenderMatch.parseList(" , \n "))
    }
}
