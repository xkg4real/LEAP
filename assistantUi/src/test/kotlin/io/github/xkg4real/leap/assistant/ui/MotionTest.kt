package io.github.xkg4real.leap.assistant.ui

import androidx.compose.runtime.BroadcastFrameClock
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 말풍선과 카드의 시계를 확인한다. */
class MotionTest {
    @Test fun choicesFollowTheAnswerOneByOne() = runBlocking {
        val frames = BroadcastFrameClock()
        val clock = Clock(running = true)
        val job = launch(frames, CoroutineStart.UNDISPATCHED) { clock.run(1_000) }
        suspend fun at(millis: Long) { frames.sendFrame(millis * 1_000_000); yield() }
        at(0)
        at(ANSWER.toLong())
        assertEquals("답이 자리 잡기 전에는 나오지 않는다", 0f, clock.pop(0))
        at(ANSWER + 60L)
        val first = clock.pop(0)
        assertTrue(first > clock.pop(1) && clock.pop(1) > 0f && clock.pop(2) == 0f)
        at(ANSWER + 100L)
        assertEquals("40ms 뒤에 다음 것이 같은 만큼 나온다", first, clock.pop(1), .001f)
        at(1_000)
        assertTrue(job.isCompleted && clock.done)
        assertEquals(1f, clock.pop(20))
    }

    @Test fun whatIsNotNewIsAlreadyInPlace() {
        val clock = Clock(running = false)
        assertTrue(clock.done)
        assertEquals(1f, clock.dots(behind = true))
        assertEquals(1f, clock.pop(7))
    }
}
