package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import org.junit.Assert.*
import org.junit.Test
import java.lang.ref.WeakReference

class SessionTest {
    @Test fun theConversationIsKeptUntilTheDayModeOrClear() {
        val session = AssistantSession()
        val seen = Seen(emptyList(), emptyList())
        session.enter(20_000, false)
        session.topic = Topic.Service("netflix")
        session.add(Turn("넷플릭스 얼마야?", Reply("답", ""), seen, null))
        session.enter(20_000, false)
        assertEquals(Topic.Service("netflix"), session.topic)
        // 날짜가 바뀌면 앞의 말을 잇지 않지만 읽던 대화는 남긴다.
        session.enter(20_001, false)
        assertNull(session.topic)
        assertEquals(1, session.history.size)
        // 둘러보기의 예시와 내 기록의 대화는 섞지 않는다.
        session.enter(20_001, true)
        assertTrue(session.history.isEmpty())
        repeat(40) { session.add(Turn("$it", Reply("답", ""), seen, null)) }
        assertEquals(30, session.history.size)
        assertEquals("39", session.history.last().question)
        val before = session.generation
        session.clear()
        assertTrue(session.history.isEmpty() && session.input.isEmpty() && session.generation > before)
    }

    private class Helper : Secretary {
        override val provider = "시험"
        override val share = Share()
        override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch) = error("묻지 않는다")
        override suspend fun review(book: AgentBook, watch: AgentWatch) = error("묻지 않는다")
    }

    /** 비서는 사용자의 키를 들고 있다. 연결을 끊거나 시간이 지나 키를 잊으면 남아 있는 대화도 놓아주어야 한다. */
    @Test fun theConversationDoesNotHoldASecretaryThatWasTurnedOff() {
        val session = AssistantSession()
        fun talk() = Helper().let {
            session.serve(it)
            session.add(Turn("구독 정리해 줘", Reply("답", ""), Seen(emptyList(), emptyList()), null))
            assertEquals(2, session.told(null, Seen(emptyList(), emptyList()), shops = false).size)
            WeakReference<Secretary>(it)
        }
        val gone = talk()
        session.serve(null)
        repeat(20) { if (gone.get() != null) { System.gc(); Thread.sleep(50) } }
        assertNull(gone.get())
        assertEquals(1, session.history.size)
        talk()
    }

    /** 가게의 이름은 지금 있는 결제를 보고 가린다. 내역이 사라졌거나 달라졌으면 그때 나눈 말의 이름을 가릴 수 없고, 앞뒤 합계를 빼면 한 건의 금액이 나온다. */
    @Test fun wordsFromBeforeTheDetectionsChangedAreNotToldAgain() {
        val session = AssistantSession()
        session.serve(Helper())
        val had = Seen(emptyList(), listOf("별빛정신과의원"))
        fun written(name: String) = Reply(name, "").let { Turn("어디에 많이 썼어?", it, had, null, written = Written("시험", emptyList())) }
        session.add(written("별빛정신과의원에 가장 많이 갔어요"))
        assertEquals("별빛정신과의원에 가장 많이 갔어요", session.told(null, had, shops = false).last().text)
        for (now in listOf(had.copy(detected = emptyList<Any?>()), had.copy(detected = listOf("별빛정신과의원", "달빛책방")), had.copy(veiled = listOf("달빛책방")))) {
            assertEquals("$now", emptyList<Said>(), session.told(null, now, shops = false))
            assertEquals("이름까지 보내기로 했으면 그대로 잇는다", 2, session.told(null, now, shops = true).size)
        }
        // 직접 적은 기록이 바뀐 것은 앞말을 끊지 않는다. 그 뒤에 나눈 말부터는 다시 이어진다.
        assertEquals(2, session.told(null, had.copy(ledger = listOf("넷플릭스"), stops = listOf("해지")), shops = false).size)
        val now = had.copy(detected = emptyList<Any?>())
        session.add(Turn("그럼 이번 달은?", Reply("답", ""), now, null))
        assertEquals(listOf("그럼 이번 달은?", "앱이 답함"), session.told(null, now, shops = false).map { it.text })
    }
}
