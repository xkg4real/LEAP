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

    /** 비서는 기록을 찾아 주는 도구가 아니라 일을 맡는 비서로 묻는다. */
    @Test fun theSecretaryAsksWhatToTakeOn() {
        val said = (20_000L..20_006L).flatMap { day -> (0..23).map { greeting(day, it) } }
        assertTrue(said.all { it.service.endsWith(" 드릴까요?") && it.service.length <= 14 && "기록" !in it.service })
        assertEquals(4, said.map { it.service }.distinct().size)
        assertTrue(said.all { it.served.offer == it.service && it.served.hello == it.hello })
        for (hour in 0..22) assertNotEquals(greeting(20_000, hour).service, greeting(20_000, hour + 1).service)
        assertNotEquals(greeting(20_000, 9).service, greeting(20_001, 9).service)
    }

    @Test fun theOfferChangesByTheHourAndByTheDayButNotWhileReading() {
        for (day in listOf(-3L, 0L, 20_000L)) for (hour in 0..22) {
            assertEquals(greeting(day, hour).offer, greeting(day, hour).offer)
            assertNotEquals(greeting(day, hour).offer, greeting(day, hour + 1).offer)
            assertNotEquals(greeting(day, hour).offer, greeting(day + 1, hour).offer)
        }
    }
}
