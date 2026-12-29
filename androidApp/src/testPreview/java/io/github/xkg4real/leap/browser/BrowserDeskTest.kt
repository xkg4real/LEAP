package io.github.xkg4real.leap.browser

import android.app.Application
import io.github.xkg4real.leap.browse.Approval
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.browse.HandOver
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BrowserDeskTest {
    private val desk = BrowserDesk()
    private val scope = MainScope()
    private fun <T> start(work: suspend () -> T) = scope.async(Dispatchers.Main.immediate, CoroutineStart.UNDISPATCHED) { work() }
    private fun idle() = shadowOf(android.os.Looper.getMainLooper()).idle()
    private val ask = Approval("달빛TV", "해지하기", null, null, emptyList())

    @Test fun anAnswerComesOnlyFromTheButtons() {
        for (yes in listOf(true, false)) {
            val answer = start { desk.approve(ask) }
            assertEquals(ask, (desk.turn.value as Turn.Asking).ask)
            assertFalse("묻는 동안에는 화면을 만져도 넘겨받는 것이 아니다", desk.take())
            desk.doing("다른 일")
            idle()
            assertFalse(answer.isCompleted)
            desk.reply(yes)
            idle()
            assertEquals(yes, answer.getCompleted())
            assertEquals(Turn.Agent, desk.turn.value)
        }
    }

    @Test fun theAgentWaitsWhileTheUserDrivesAndAsksOnlyAfterwards() {
        assertTrue(desk.take())
        val mine = start { desk.untilMine() }
        val login = start { desk.handOver(HandOver.LOGIN, "이메일로 로그인") }
        idle()
        assertFalse(mine.isCompleted || login.isCompleted)
        assertEquals(BrowserDesk.TAKEN, desk.turn.value)
        desk.reply(false)
        assertEquals("스스로 넘겨받은 것은 거절할 물음이 없다", BrowserDesk.TAKEN, desk.turn.value)
        desk.reply(true)
        idle()
        assertTrue("기다린 뒤에는 화면을 다시 봐야 한다", mine.getCompleted())
        val asked = desk.turn.value as Turn.User
        assertTrue(asked.secret && asked.note == "이메일로 로그인" && desk.waiting)
        desk.reply(true)
        idle()
        assertTrue(login.getCompleted())
        assertFalse(start { desk.untilMine() }.getCompleted())
    }

    @Test fun aSiteDialogHoldsTheAgentAndTheFirstEndingStays() {
        val answers = mutableListOf<Boolean>()
        assertTrue(desk.raise(Question("a", "b", "확인", "취소", answers::add)))
        assertFalse("앞의 창에 답하기 전에는 겹쳐 묻지 않는다", desk.raise(Question("c", "d", "확인", null, answers::add)))
        val mine = start { desk.untilMine() }
        idle()
        assertFalse(mine.isCompleted)
        desk.over(BrowseEnd.Stopped("멈춤"))
        assertEquals(listOf(false), answers)
        desk.over(BrowseEnd.Cancelled("해지가 완료됐어요", null))
        assertEquals(Turn.Over(BrowseEnd.Stopped("멈춤")), desk.turn.value)
        assertFalse("끝난 뒤에 비서가 다시 움직이지 않는다", mine.isCompleted)
        mine.cancel()
    }

    @Test fun onlySigningInHidesTheScreenFromCaptures() {
        for (why in HandOver.entries) {
            val asked = start { desk.handOver(why, null) }
            assertEquals("$why", why == HandOver.LOGIN || why == HandOver.VERIFY, (desk.turn.value as Turn.User).secret)
            desk.reply(false)
            idle()
            assertFalse(asked.getCompleted())
        }
    }
}
