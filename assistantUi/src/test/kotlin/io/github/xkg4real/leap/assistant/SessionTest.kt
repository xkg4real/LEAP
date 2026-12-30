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
            assertEquals(2, session.told(null).size)
            WeakReference<Secretary>(it)
        }
        val gone = talk()
        session.serve(null)
        repeat(20) { if (gone.get() != null) { System.gc(); Thread.sleep(50) } }
        assertNull(gone.get())
        assertEquals(1, session.history.size)
        talk()
    }
}
