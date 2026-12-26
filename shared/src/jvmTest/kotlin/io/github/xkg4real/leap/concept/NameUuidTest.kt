package io.github.xkg4real.leap.concept

import java.util.UUID
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class NameUuidTest {
    /** 저장한 기록과 백업에 들어가는 값이므로 자바가 만들던 값과 한 글자도 달라지면 안 된다. */
    @Test
    fun matchesTheValuesSavedByEarlierVersions() {
        val random = Random(7)
        val letters = listOf("가", "힣", "a", "Z", ":", "0", "-", " ", "é", "😀")
        val samples = (0..200).map { size -> (0 until size).joinToString("") { letters.random(random) } } +
            listOf("EXPENSE:DUE:a", "GOAL_REVIEW:PLAN:여행")
        for (text in samples) assertEquals(UUID.nameUUIDFromBytes(text.toByteArray()).toString(), nameUuid(text), text)
    }
}
