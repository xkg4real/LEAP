package io.github.xkg4real.leap.online

import android.app.Activity
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.Tasks
import com.google.android.play.core.integrity.StandardIntegrityManager
import com.google.android.play.core.integrity.StandardIntegrityManager.*
import io.github.xkg4real.leap.BuildConfig
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.Reach
import io.github.xkg4real.leap.assistant.RouteResult
import io.github.xkg4real.leap.gate.AiGate
import io.github.xkg4real.leap.outside.OwnKeyAi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = android.app.Application::class)
class OnlineTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Google Play 대신 답한다. 정해진 횟수만큼 만료된 준비 상태를 흉내 낸다. */
    private class Play(var expired: Int = 0, var broken: Boolean = false) : StandardIntegrityManager {
        var prepared = 0
        val hashes = mutableListOf<String?>()
        override fun prepareIntegrityToken(request: PrepareIntegrityTokenRequest): Task<StandardIntegrityTokenProvider> {
            prepared++
            if (broken) return Tasks.forException(IllegalStateException())
            return Tasks.forResult(StandardIntegrityTokenProvider { asked ->
                hashes += asked.toString()
                if (expired-- > 0) Tasks.forException(IllegalStateException())
                else Tasks.forResult(object : StandardIntegrityToken() {
                    override fun showDialog(activity: Activity, code: Int): Task<Int> = Tasks.forResult(0)
                    override fun token() = "token-$prepared"
                })
            })
        }
        override fun showDialog(request: StandardIntegrityDialogRequest): Task<Int> = Tasks.forResult(0)
    }

    // Tasks.await은 화면 스레드에서 쓸 수 없다.
    private fun <T> background(work: () -> T): T = runBlocking { withContext(Dispatchers.IO) { work() } }

    @Test fun aPreparedProviderIsReusedAndRenewedOnceWhenItExpires() {
        val play = Play()
        val attest = PlayAttest(1, play)
        background { attest.prepare() }
        assertEquals("token-1", background { attest.token("a") })
        assertEquals("token-1", background { attest.token("b") })
        play.expired = 1
        assertEquals("token-2", background { attest.token("c") })
        play.expired = 2
        assertTrue(runCatching { background { attest.token("d") } }.isFailure)
        play.expired = 0
        play.broken = true
        assertTrue(runCatching { background { PlayAttest(1, play).token("e") } }.isFailure)
    }

    @Test fun outcomesOfTheGateBecomeAnswersForTheConversation() = runBlocking {
        val asked = mutableListOf<String>()
        fun router(outcome: AiGate.Outcome) = GateRouter("OpenAI", scope, { error("Google Play 없음") }, { asked += it; outcome }, agreement(ApplicationProvider.getApplicationContext()))
        assertEquals(RouteResult.Found("PAID", "netflix", "last_month"), router(AiGate.Outcome.Codes("PAID", "netflix", "last_month")).route("가"))
        assertEquals(RouteResult.Limit, router(AiGate.Outcome.Limit).route("나"))
        val last = router(AiGate.Outcome.Unavailable)
        assertEquals(RouteResult.Unavailable, last.route("다"))
        assertEquals(listOf("가", "나", "다"), asked)
        last.prepare() // 준비에 실패해도 화면은 그대로다.
        assertEquals(Reach.RECORDS, last.reach)
        assertFalse(last.ownKey)
    }

    @Test fun theScreenStopsWaitingEvenWhileTheGateIsBlocked() = runBlocking {
        val gate = CountDownLatch(1)
        val router = GateRouter("OpenAI", scope, {}, { gate.await(10, TimeUnit.SECONDS); AiGate.Outcome.Limit }, agreement(ApplicationProvider.getApplicationContext()))
        val started = System.nanoTime()
        assertNull(withTimeoutOrNull(200) { router.route("가") })
        assertTrue(System.nanoTime() - started < 5_000_000_000)
        gate.countDown()
    }

    @Test fun consentIsKeptAndAskedAgainWhenTheReceiverChanges() {
        fun router(provider: String) = GateRouter(provider, scope, {}, { AiGate.Outcome.Limit }, agreement(ApplicationProvider.getApplicationContext()))
        assertTrue(router("OpenAI").needsConsent)
        router("OpenAI").agree()
        assertFalse(router("OpenAI").needsConsent)
        assertTrue(router("Anthropic").needsConsent)
        // 국외 이전 동의를 받을 때 알릴 내용이 빠지지 않게 한다.
        assertEquals(listOf("보내는 정보", "받는 곳", "쓰는 곳과 보관 기간", "보내지 않으려면"), router("OpenAI").terms.map { it.first })
    }

    @Test fun theInstallNumberIsRandomAndStays() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        val first = installId(context)
        assertTrue(Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}").matches(first))
        assertEquals(first, installId(context))
    }
}

/** 서버 주소 없이 만든 지금의 빌드는 문장을 보낼 수 없어야 한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OnlineApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OnlineAppTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private fun tap(text: String) {
        rule.waitUntil(12_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        val node = rule.onNode(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
        rule.waitForIdle()
    }

    @Test fun withoutAServerTheAppOffersNothingAndStillTellsWhatItCouldSend() {
        val app = ApplicationProvider.getApplicationContext<OnlineApplication>()
        assertEquals("", BuildConfig.LEAP_SERVER)
        assertNull(app.router)
        assertFalse((app as Any) is OwnKeyAi)
        assertTrue(app.desk == null && app.secretary == null && app.daily == null && app.setup == null)
        tap("LEAP AI")
        rule.waitForIdle()
        rule.onNodeWithText("비서", substring = true).assertDoesNotExist()
        tap("내 정보")
        rule.onNode(hasText("비서") and hasClickAction()).assertDoesNotExist()
        tap("개인정보 보호")
        rule.onNodeWithText("외부 AI에는 직접 보낸 문장만 전달해요").assertExists()
        rule.onNode(hasText("비서") and hasClickAction()).assertDoesNotExist()
        tap("개인정보 처리방침")
        rule.onNodeWithText("외부 AI 기능을 넣는 1.0을 위한 초안입니다.", substring = true).assertExists()
    }
}
