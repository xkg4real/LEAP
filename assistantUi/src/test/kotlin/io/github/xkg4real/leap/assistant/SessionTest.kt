package io.github.xkg4real.leap.assistant

import org.junit.Assert.*
import org.junit.Test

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
}
