package io.github.xkg4real.leap.assistant

import kotlin.test.*

class GreetingTest {
    private fun hello(hour: Int) = greeting(20_000, hour).hello

    @Test fun theHelloFollowsTheClock() {
        assertEquals("늦은 시간에도 반갑습니다", hello(2))
        assertEquals("안녕하세요", hello(3))
        assertEquals("안녕하세요", hello(4))
        assertEquals("좋은 아침입니다", hello(5))
        assertEquals("좋은 아침입니다", hello(10))
        assertEquals("안녕하세요", hello(11))
        assertEquals("안녕하세요", hello(13))
        assertEquals("좋은 오후입니다", hello(14))
        assertEquals("좋은 오후입니다", hello(17))
        assertEquals("좋은 저녁입니다", hello(18))
        assertEquals("좋은 저녁입니다", hello(21))
        assertEquals("늦은 시간에도 반갑습니다", hello(22))
        assertEquals("늦은 시간에도 반갑습니다", hello(0))
    }

    /** 도울 일을 묻는 말만 있고, 한 줄에 들어갈 만큼 짧다. */
    @Test fun everyOfferAsksHowToHelp() {
        val offers = (20_000L..20_006L).flatMap { day -> (0..23).map { greeting(day, it) } }
        assertTrue(offers.all { it.offer.endsWith("?") && it.offer.length <= 14 && it.hello.length <= 14 })
        assertTrue(offers.all { said -> listOf("도와", "도움", "궁금").any { it in said.offer } })
        assertEquals(5, offers.map { it.offer }.distinct().size)
    }

    @Test fun theOfferChangesByTheHourAndByTheDayButNotWhileReading() {
        for (day in listOf(-3L, 0L, 20_000L)) for (hour in 0..22) {
            assertEquals(greeting(day, hour).offer, greeting(day, hour).offer)
            assertNotEquals(greeting(day, hour).offer, greeting(day, hour + 1).offer)
            assertNotEquals(greeting(day, hour).offer, greeting(day + 1, hour).offer)
        }
    }
}
