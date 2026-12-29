package io.github.xkg4real.leap.concept

import android.app.Application
import android.content.Intent
import androidx.activity.compose.setContent
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.assistant.ui.CancelHost
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUpStore
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.Reminders
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.outside.CancelBrowser
import io.github.xkg4real.leap.outside.CancelPilot
import io.github.xkg4real.leap.outside.CancelPilotHost
import io.github.xkg4real.leap.outside.KeyLinks
import io.github.xkg4real.leap.outside.OwnKeyAi
import io.github.xkg4real.leap.outside.PilotState
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SiteRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** 비서, 해지 브라우저, 버튼을 대신 누르는 기능이 모두 있는 앱. 실제로 여는 것은 없다. */
internal class CancelApp : Application(), OwnKeyAi, CancelBrowser, CancelPilotHost {
    override val router = null
    override val sent by lazy { SentLog(this) }
    override var secretary by mutableStateOf<Secretary?>(DailyApp.Quiet(shops = true))
    /** 화면을 따로 읽는 웹 엔진인지. */
    var apart = true
    /** 버튼을 대신 누르는 일의 상태. */
    var running by mutableStateOf<PilotState?>(null)
    /** 열려 있는 브라우저를 끝낸다. */
    var finish: ((BrowseEnd) -> Unit)? = null
    @Composable override fun ConnectScreen(links: KeyLinks) = Unit
    @Composable override fun ExamScreen() = Unit
    override fun eraseKey() = Unit
    override fun site(offer: CancelOffer) = CancelSite("moon.example", "https://moon.example/").takeIf { apart && offer.channel == BillingChannel.WEB }
    override fun rule(host: String) = SiteRule.ALLOWED
    override val ready = true
    @Composable override fun ConsentScreen(done: () -> Unit) = Unit
    @Composable override fun BrowserScreen(offer: CancelOffer, site: CancelSite, finished: (BrowseEnd) -> Unit) {
        finish = finished
        Text("해지 브라우저")
    }
    override val pilot = object : CancelPilot {
        override fun plan(offer: CancelOffer) = listOf("‘정기 결제 취소’를 눌러요.").takeIf { offer.channel == BillingChannel.GOOGLE_PLAY }
        override val ready = true
        override val state get() = running
        override fun start(offer: CancelOffer) = true
        override fun stop() = Unit
        override fun clear() = Unit
        @Composable override fun ConsentScreen(done: () -> Unit) = Unit
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = CancelApp::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CancelHostTest {
    private val app = ApplicationProvider.getApplicationContext<CancelApp>()
    @get:Rule(order = 0) val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            FollowUpStore.write(app, Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 17_000, 20))))
        }
        override fun after() {
            for (name in listOf("follow-ups.v1", "detection.v1", "sent.v1")) File(app.noBackupFilesDir, name).delete()
            TestKeys.unregister()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val nav get() = ViewModelProvider(rule.activity)[Navigation::class.java]
    private val model get() = ViewModelProvider(rule.activity)[ConceptModel::class.java]

    private val web = CancelOffer("달빛웹툰", null, null, BillingChannel.WEB, emptyList(), null, site = "moon.example")
    private val store = CancelOffer("넷플릭스", "netflix", null, BillingChannel.GOOGLE_PLAY, emptyList(), null)
    private lateinit var host: CancelHost

    /** 대화가 카드에 넘기는 것만 꺼낸다. */
    private fun show() {
        rule.waitUntil(6_000) { rule.waitForIdle(); !model.loading }
        rule.runOnUiThread { rule.activity.setContent { host = Concept(model, nav.current, nav, false, null) {}.cancelHost() } }
        rule.waitForIdle()
    }
    private fun await(text: String) = rule.waitUntil(6_000) { rule.waitForIdle(); rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) {
        // 사람이 다음 단추를 찾아 누를 만한 시간. 이보다 빠르면 두 번 누른 것으로 본다.
        rule.mainClock.advanceTimeBy(400)
        rule.onNode(hasText(text) and hasClickAction()).performScrollTo().performClick()
        rule.waitForIdle()
    }

    /** 브라우저 뒤에서 대화를 떠나면 해지 카드가 결과를 읽지 못한다. */
    @Test fun aNoticeWaitsUntilTheBrowserClosesAndTheEndIsRecorded() {
        rule.tapTab("LEAP AI")
        rule.onNodeWithTag("assistant-input").performTextInput("넷플릭스 해지해 줘")
        rule.waitForIdle()
        rule.onNodeWithContentDescription("보내기").performClick()
        await("넷플릭스를 해지할까요?")
        tap("서비스 직접 결제")
        tap("해지하기")
        await("해지 브라우저")
        rule.runOnIdle {
            InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(rule.activity, Intent(rule.activity, MainActivity::class.java).setAction(Reminders.SHOW_TODAY))
        }
        rule.waitForIdle()
        assertEquals(Page.ASSISTANT, nav.current.page)
        rule.runOnIdle { app.finish!!(BrowseEnd.Cancelled("해지가 완료되었어요", null)) }
        rule.waitUntil(6_000) { rule.waitForIdle(); model.state.records.isNotEmpty() }
        assertEquals("netflix", model.state.records.single().serviceId)
        assertNull(nav.browsed)
        assertEquals("닫은 뒤에는 알림이 부른 화면을 연다", Page.HOME, nav.current.page)
    }

    @Test fun anExampleNeverReachesTheRealAccount() {
        show()
        assertFalse(host.example)
        for (offer in listOf(web, store)) assertNotNull(host.hands(offer))
        rule.runOnIdle { model.reset(Scenario.DETECTION) }
        rule.waitForIdle()
        assertTrue(host.example)
        for (offer in listOf(web, store)) assertNull(host.hands(offer))
        app.secretary = null
        rule.waitForIdle()
        assertNull("예시에서는 비서를 켜도 맡길 수 없다", host.caution(web))
    }

    @Test fun aPhoneThatCannotReadApartIsNotToldToTurnTheSecretaryOn() {
        show()
        assertNull(host.caution(web))
        app.apart = false
        assertNull(host.hands(web))
        for (helped in listOf(true, false)) {
            if (!helped) app.secretary = null
            rule.waitForIdle()
            assertEquals("이 휴대폰의 웹 엔진에서는 비서가 맡을 수 없어요. 화면만 열고 버튼은 직접 눌러 주세요.", host.caution(web))
        }
        app.apart = true
        assertTrue(host.caution(web)!!.startsWith("비서를 켜면"))
    }

    @Test fun theBrowserSaysWhatItSendsAndRefusingIsNotStopping() {
        show()
        assertTrue(host.hands(web)!!.sends)
        assertFalse(host.hands(store)!!.sends)
        nav.browsed = web to BrowseEnd.Declined
        host.hands(web)!!.let { assertTrue(it.declined && it.stopped == null && !it.seen) }
        nav.browsed = web to BrowseEnd.Stopped("멈췄어요")
        host.hands(web)!!.let { assertTrue(!it.declined && it.stopped == "멈췄어요") }
        val end = LocalDate.of(2027, 1, 21)
        nav.browsed = web to BrowseEnd.Cancelled("해지가 완료되었어요", end)
        host.hands(web)!!.let { assertTrue(it.seen && it.until == end) }
    }

    @Test fun oneCancellationRunsAtATime() {
        show()
        assertFalse(host.busy())
        app.running = PilotState.Running("정기 결제 목록을 찾고 있어요")
        assertTrue(host.busy())
        app.running = null
        rule.runOnIdle { nav.browsing = web to app.site(web)!! }
        rule.waitForIdle()
        assertTrue(host.busy())
    }

    /** 카드가 읽지 못한 지난 결과로 새 해지를 끝난 것으로 보지 않는다. */
    @Test fun anOldEndIsForgotten() {
        show()
        nav.browsed = web to BrowseEnd.Cancelled("해지가 완료되었어요", null)
        host.hands(web)!!.start()
        assertEquals(web, nav.browsing?.first)
        assertFalse(host.hands(web)!!.seen)
        nav.browsing = null
        nav.browsed = web to BrowseEnd.Cancelled("해지가 완료되었어요", null)
        nav.restart()
        assertNull(nav.browsed)
    }
}
