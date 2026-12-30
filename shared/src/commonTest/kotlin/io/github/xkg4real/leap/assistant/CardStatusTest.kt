package io.github.xkg4real.leap.assistant

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CardStatusTest {
    private val charge = Card(Entry.Charge(null, CUSTOM_SERVICE, "시험구독"), "시험구독", listOf("금액" to "9,900원"))
    private val removal = Card(Entry.Remove(Shelf.CHARGE, "t"), "시험구독", listOf("지우기" to "매월 5일 9,900원"))

    @Test
    fun theBandSaysHowFarTheCardHasCome() {
        assertEquals(
            listOf("저장 전이에요", "저장하고 있어요", "기록했어요", "되돌렸어요", "기록하지 않았어요", "아래에서 고친 내용을 확인해 주세요", "기록하지 못했어요"),
            CardState.entries.map { listOf(charge).statusLabel(it, entered = false) },
        )
        // 여러 건을 저장해도 띠에는 수를 적지 않는다. 적기와 지우기가 섞였으면 둘 다 말한다.
        fun saved(vararg cards: Card) = cards.toList().statusLabel(CardState.SAVED, entered = false)
        assertEquals(listOf("기록했어요", "지웠어요", "기록하고 삭제했어요"), listOf(saved(charge, charge), saved(removal, removal), saved(charge, removal)))
    }

    /** 화면에서 저장한 뒤에 되돌리면 단추로 저장한 것과 같은 말이다. */
    @Test
    fun onlyASavedCardSaysItWasEnteredOnAScreen() {
        assertEquals("화면에서 기록했어요", listOf(charge).statusLabel(CardState.SAVED, entered = true))
        assertEquals("화면에서 지웠어요", listOf(removal).statusLabel(CardState.SAVED, entered = true))
        for (state in CardState.entries - CardState.SAVED)
            assertEquals(listOf(charge).statusLabel(state, entered = false), listOf(charge).statusLabel(state, entered = true))
    }

    /** 문장을 밖으로 보내지 않는 앱은 외부 AI를 말하지 않는다. */
    @Test
    fun theChatSaysWhereSentencesGo() {
        assertEquals("대화는 저장하지 않아요. 계좌·카드번호는 적지 마세요.", chatNote(outside = false))
        assertTrue("외부 AI에 보낸 문장만 이 휴대폰에 90일까지 적어 둬요. 계좌" in chatNote(outside = true))
        assertEquals(listOf("내 기록 · 기기에서만 처리", "예시 내역 · 기기에서만 처리"), listOf(chatPlace(demo = false), chatPlace(demo = true)))
        assertEquals("질문은 200자까지 입력할 수 있어요.", lengthNote(IntentModel.MAX_LENGTH))
        assertEquals("‘다음 결제는 언제야?’로 읽었어요.", heardAs("다음 결제는 언제야?"))
        assertEquals(listOf("답이 나온 뒤에 고를 수 있어요.", "쓰던 말을 보내거나 지운 뒤에 고를 수 있어요.", null),
            listOf(holdNote(waiting = true, written = true), holdNote(waiting = false, written = true), holdNote(waiting = false, written = false)))
    }
}
