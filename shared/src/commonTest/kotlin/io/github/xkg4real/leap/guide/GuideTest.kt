package io.github.xkg4real.leap.guide

import io.github.xkg4real.leap.assistant.Assistant
import io.github.xkg4real.leap.assistant.welcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuideTest {
    private fun GuideProgress.reopened(hasRecords: Boolean = true) = GuideProgress.opened(saved, hasRecords)

    @Test
    fun startsOnlyForSomeoneWithNothingWrittenDown() {
        assertTrue(GuideProgress.opened(null, hasRecords = false).showing)
        assertFalse(GuideProgress.opened(null, hasRecords = true).showing)
        assertFalse(GuideProgress.done.reopened(hasRecords = false).showing, "지난 기록을 모두 지워도 다시 나오지 않는다")
        assertFalse(GuideProgress.done.visited(GuideTab.TODAY).showing, "끝난 뒤에 탭을 눌러도 다시 시작하지 않는다")
    }

    @Test
    fun aHiddenSpaceIsNotSomethingToPress() {
        val step = Guide.step(GuideTab.SPACES)
        assertEquals(setOf("정기지출"), step.without(setOf("자산", "예·적금")).presses)
        assertEquals(emptySet(), step.without(step.presses).presses)
        assertTrue(step.without(setOf("예·적금")) === step)
    }

    @Test
    fun doesNotAskForWhatIsAlreadyDone() {
        val today = Guide.step(GuideTab.TODAY, recorded = true)
        assertEquals(GuideTab.TODAY, today.tab)
        assertTrue(today.title != Guide.step(GuideTab.TODAY).title && today.presses.isEmpty())
        for (tab in GuideTab.entries) {
            assertTrue(Guide.step(tab, recorded = false) === Guide.step(tab))
            if (tab != GuideTab.TODAY) assertTrue(Guide.step(tab, recorded = true) === Guide.step(tab))
        }
    }

    @Test
    fun keepsGoingAfterTheFirstExpenseAndARestart() {
        val first = GuideProgress.started.visited(GuideTab.TODAY)
        assertEquals("TODAY", first.saved)
        val later = first.reopened()
        assertTrue(later.showing)
        assertEquals(GuideTab.SPACES, later.next(GuideTab.TODAY))
        assertTrue(GuideProgress.started.reopened().showing)
    }

    @Test
    fun nextGoesToTheFirstTabNotSeenYet() {
        // 내 정보를 먼저 눌러도 나머지 네 곳을 마저 보여 준다.
        var progress = GuideProgress.started.visited(GuideTab.MORE)
        var tab = GuideTab.MORE
        val order = mutableListOf<GuideTab>()
        assertEquals(1, progress.count(tab))
        // 탭을 막 열어 아직 본 것으로 적기 전에도 그 탭을 세고, 다음으로 가리키지 않는다.
        assertEquals(2, progress.count(GuideTab.TODAY))
        assertEquals(GuideTab.SPACES, progress.next(GuideTab.TODAY))
        while (true) {
            tab = progress.next(tab) ?: break
            progress = progress.visited(tab)
            order += tab
        }
        assertEquals(GuideTab.entries - GuideTab.MORE, order)
        assertEquals(5, progress.count(tab))
        assertNull(progress.next(GuideTab.TODAY))
    }

    @Test
    fun everyTabHasACardAndTheExampleIsTheOneOnScreen() {
        assertEquals(GuideTab.entries.toList(), Guide.steps.map { it.tab })
        for (step in Guide.steps) assertEquals(2, step.presses.size)
        val examples = Assistant(emptyList(), 20_000, emptyList(), demo = false).welcome(writes = true).examples
        assertTrue(Guide.step(GuideTab.ASSISTANT).tips.first().press in examples)
    }

    @Test
    fun theManualListsEachPlaceOnceAndOnlyAndroidReadsNotifications() {
        val android = Guide.manual(automatic = true).flatMap { it.items }.map { it.place }
        val iphone = Guide.manual(automatic = false).flatMap { it.items }.map { it.place }
        assertEquals(ManualPlace.entries.toSet(), android.toSet())
        assertEquals(android.size, android.toSet().size)
        assertEquals(android - ManualPlace.DETECTION, iphone)
    }
}
