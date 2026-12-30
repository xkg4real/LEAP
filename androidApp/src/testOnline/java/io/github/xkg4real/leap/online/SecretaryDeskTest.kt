package io.github.xkg4real.leap.online

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.agent.AgentBook
import io.github.xkg4real.leap.agent.AgentOutcome
import io.github.xkg4real.leap.agent.AgentWatch
import io.github.xkg4real.leap.agent.Said
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.agent.Share
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.secretary.AiConsent
import io.github.xkg4real.leap.secretary.EarlyReview
import io.github.xkg4real.leap.secretary.KeptConsent
import io.github.xkg4real.leap.secretary.KeptReview
import io.github.xkg4real.leap.secretary.Passes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** 앱을 바꿔 설치하거나 다시 켰을 때 동의와 오늘의 살펴보기가 어떻게 이어지는지. 파일은 진짜이고 화면은 없다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SecretaryDeskTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val consent = File(context.noBackupFilesDir, "ai-consent.v1")
    private val backend = Backend()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() {
        backend.close()
        TestKeys.unregister()
        for (name in listOf("ai-consent.v1", "daily.v1", "daily.day", "sent.v1")) File(context.noBackupFilesDir, name).deleteRecursively()
    }

    private class Quiet(override val share: Share) : Secretary {
        override val provider = ""
        override suspend fun ask(question: String, before: List<Said>, book: AgentBook, watch: AgentWatch) = AgentOutcome.Failed("")
        override suspend fun review(book: AgentBook, watch: AgentWatch) = AgentOutcome.Failed("")
    }

    /** 그 회사들을 쓰는 앱을 설치하고 켰다. */
    private fun install(companies: String) = runBlocking {
        val terms = GateTerms(companies)
        SecretaryDesk(terms, companies, KeptConsent(context) { terms.text }, KeptReview(context), Passes(), {}) { share, _ -> Quiet(share) }.apply { restore() }
    }

    /** 회사가 늘어 사라진 동의는, 그 회사가 다시 빠져 글이 되돌아가도 되살아나지 않는다. */
    @Test fun aConsentThatStoppedCountingNeverComesBack() = runBlocking {
        install("OpenAI").run { assertTrue(agree(AiConsent(companies, terms.text, shops = true))) }
        assertTrue(install("OpenAI").agreed!!.shops)
        install("OpenAI, Anthropic").run { assertTrue(ready && agreed == null && secretary == null && lapsed) }
        // 다시 동의하거나 거둘 때까지 왜 꺼졌는지 알린다.
        install("OpenAI").run {
            assertTrue(ready && agreed == null && secretary == null && lapsed)
            withdraw()
            assertFalse(lapsed)
        }
        assertFalse(consent.exists())
    }

    @Test fun aConsentThatCannotBeReadIsErased() {
        consent.writeText("읽을 수 없는 파일")
        assertNull(install("OpenAI").agreed)
        assertFalse(consent.exists())
    }

    private val today = LocalDate.of(2026, 12, 29)
    private val book = AgentBook(Ledger(emptyList(), emptyList()), today)
    /** 앱을 켤 때마다 새로 만든다. */
    private fun start(): EarlyReview {
        val passes = Passes()
        val line = GateLine(backend.gateway, scope, "OpenAI", SentLog(context), Quota(context), passes, passes.now)
        val secretary = GateSecretary(line, Share()) { 0 }
        return EarlyReview(KeptReview(context), CoroutineScope(Dispatchers.Unconfined), "꺼짐", { line.quota.looked }) { secretary }
    }

    /** 아무것도 나가지 않았으면 오늘 보냈다고 하지 않고, 앱을 다시 켜면 다시 살펴본다. */
    @Test fun aLookThatNeverLeftThePhoneIsNotTheOneOfToday() = runBlocking {
        val port = backend.port
        backend.port = java.net.ServerSocket(0).use { it.localPort }
        backend.calls(Triple("r", "report_today", """{"items":[]}"""), left = 20)
        start().run {
            open(book)
            assertTrue(problem!!, "인터넷" in problem!!)
            assertFalse("다시 살펴보기를 누를 수 있다", over)
            // 화면을 다시 그려도 스스로 되풀이하지 않는다.
            val before = backend.sent.size
            open(book)
            assertEquals(before, backend.sent.size)
        }
        assertFalse(File(context.noBackupFilesDir, "daily.day").exists())
        backend.port = port
        start().run {
            open(book)
            assertNull(problem)
            assertNotNull(today)
        }
        assertEquals(1, backend.asked.size)
        start().run { open(book) }
        assertEquals("보낸 날에는 다시 보내지 않는다", 1, backend.asked.size)
    }

    /** 서버까지 간 살펴보기는 답을 받지 못했어도 오늘 보낸 것이다. */
    @Test fun aLookThatLeftThePhoneCountsEvenWithoutAnAnswer() = runBlocking {
        backend.fails(503, "unavailable")
        start().open(book)
        start().run {
            open(book)
            assertEquals("오늘 한 번 보냈지만 결과가 남아 있지 않아요.", problem)
            assertFalse(over)
        }
        assertEquals(1, backend.asked.size)
    }

    /** 살펴보는 사이에 앱이 꺼졌다. 서버는 이미 썼다고 세므로 다시 눌러도 거절당한다. */
    @Test fun aLookThatWasCutOffLeavesNoButtonThatIsAlwaysRefused() = runBlocking {
        backend.calls(Triple("a", "overview", "{}"), left = 20).fails(503, "unavailable")
        start().open(book)
        start().run {
            open(book)
            assertNotNull(problem)
            assertTrue(over)
        }
    }
}
