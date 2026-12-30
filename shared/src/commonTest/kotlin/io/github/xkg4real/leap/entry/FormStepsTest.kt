package io.github.xkg4real.leap.entry

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FormStepsTest {
    private fun ask(key: String, ready: Boolean = true, skips: Boolean = false, asked: Boolean = true) = StepKey(key, ready, skips, asked)
    private val fresh = FormSteps(false, false, emptySet(), emptyList())
    private val questions = listOf(ask("kind"), ask("amount", ready = false), ask("name", skips = true), ask("alarm", skips = true, asked = false))
    private val filled = questions.map { it.copy(ready = true) }

    @Test
    fun aNewFormAsksInOrder() {
        var steps = fresh.begin(questions)
        assertTrue(steps.counting)
        assertEquals("kind", steps.current(questions))
        steps = steps.pass("kind", questions)
        assertEquals("amount", steps.current(questions))
        steps = steps.pass("amount", filled)
        assertEquals("name", steps.current(filled))
        // 확인 화면에만 있는 줄은 묻지 않는다.
        steps = steps.pass("name", filled)
        assertEquals(REVIEW, steps.current(filled))
        assertEquals(listOf("kind", "amount", "name", REVIEW), steps.trail)
    }

    @Test
    fun aSavedItemOpensOnTheReviewEvenWhenSomethingIsMissing() {
        val steps = FormSteps(true, false, emptySet(), emptyList()).begin(questions)
        assertFalse(steps.counting)
        assertEquals(REVIEW, steps.current(questions))
        assertFalse(steps.canGoBack(questions))
    }

    @Test
    fun handedValuesAskOnlyWhatIsMissing() {
        val steps = FormSteps(false, true, emptySet(), emptyList())
        val asking = steps.begin(questions)
        assertEquals("amount", asking.current(questions))
        assertEquals(REVIEW, asking.pass("amount", filled).current(filled))
        assertEquals(REVIEW, steps.begin(filled).current(filled))
        // 저장해 둔 기록에 넘어온 값이 있어도 빠진 것부터 묻는다.
        assertEquals("amount", steps.copy(saved = true).begin(questions).current(questions))
        assertEquals(REVIEW, steps.copy(saved = true).begin(filled).current(filled))
    }

    @Test
    fun beginningAgainKeepsThePlace() {
        val steps = fresh.begin(questions).pass("kind", questions)
        assertEquals(steps, steps.begin(questions))
        // 다른 화면에서 종류를 정해 열면 금액부터 묻는다.
        assertEquals("amount", fresh.answered(setOf("kind")).begin(questions).current(questions))
    }

    @Test
    fun questionsThatDisappearedLeaveTheTrail() {
        val dated = filled.toMutableList().apply { add(2, ask("maturity", skips = true)) }
        val steps = fresh.begin(dated).pass("kind", dated).pass("amount", dated).pass("maturity", dated)
        assertEquals("name", steps.current(dated))
        assertEquals("amount", steps.back(filled).current(filled))
        // 서 있던 질문이 사라지면 바로 앞자리에 선다.
        assertEquals("amount", steps.back(dated).current(filled))
    }

    @Test
    fun answeringTwiceMovesOnce() {
        val steps = fresh.begin(questions).pass("kind", questions)
        assertEquals(steps, steps.pass("kind", questions))
    }

    @Test
    fun goingToAnOldAnswerRewindsThere() {
        val steps = fresh.begin(filled).pass("kind", filled).pass("amount", filled).goTo("kind")
        assertEquals("kind", steps.current(filled))
        assertFalse(steps.canGoBack(filled))
        // 이미 답한 질문은 다시 묻지 않고 앞서 있던 자리로 간다.
        assertEquals("name", steps.pass("kind", filled).current(filled))
        assertEquals("amount", steps.askAgain(setOf("amount")).pass("kind", filled).current(filled))
    }

    @Test
    fun savesEarlyOnlyWhenTheRestCanBeSkipped() {
        val steps = fresh.begin(filled).pass("kind", filled)
        assertTrue(steps.shortcut("amount", filled, savable = true, hasAction = true))
        assertFalse(steps.shortcut("amount", filled, savable = false, hasAction = true))
        assertFalse(steps.shortcut("amount", filled, savable = true, hasAction = false))
        // 건너뛸 수 있는 질문에는 건너뛰기가 있고, 마지막 질문에는 남은 것이 없다.
        assertFalse(steps.shortcut("name", filled, savable = true, hasAction = true))
        assertFalse(steps.shortcut("name", filled.map { it.copy(skips = false) }, savable = true, hasAction = true))
        val later = filled + ask("sort")
        assertFalse(steps.shortcut("amount", later, savable = true, hasAction = true))
        assertTrue(steps.answered(setOf("sort")).shortcut("amount", later, savable = true, hasAction = true))
        assertFalse(steps.answered(setOf("sort")).shortcut("amount", filled + ask("sort", ready = false), savable = true, hasAction = true))
    }

    @Test
    fun titlesTellWhatTheReviewIsFor() {
        assertEquals(listOf("이대로 저장할까요?", "이대로 저장할까요?", "이렇게 고칠까요?", "무엇을 고칠까요?"),
            listOf(reviewTitle(true, false), reviewTitle(true, true), reviewTitle(false, true), reviewTitle(false, false)))
        assertEquals(listOf("질문 5개 중 2번째", "마지막 확인"), listOf(stepProgress(1, 5), stepProgress(5, 5)))
    }
}
