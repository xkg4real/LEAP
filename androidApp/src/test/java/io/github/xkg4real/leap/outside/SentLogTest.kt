package io.github.xkg4real.leap.outside

import android.app.Application
import androidx.activity.compose.setContent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.assistant.QuestionRouter
import io.github.xkg4real.leap.assistant.RouteResult
import io.github.xkg4real.leap.followup.TestKeys
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

private const val DAY = 86_400_000L

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SentLogTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val file = File(context.noBackupFilesDir, "sent.v1")
    private val log = SentLog(context)

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() { TestKeys.unregister(); file.delete() }

    private class Fake(val answer: suspend () -> RouteResult) : QuestionRouter {
        override val provider = "OpenAI"
        var asked = 0
        override suspend fun route(question: String): RouteResult { asked++; return answer() }
    }

    @Test fun entriesAreEncryptedLimitedAndErased() {
        val now = 200 * DAY
        assertEquals(emptyList<SentSentence>(), log.read(now))
        log.start("넷플 저번에 얼마", "OpenAI", now - SentLog.MAX_DAYS * DAY - 1)
        assertFalse("넷플" in file.readBytes().decodeToString())
        assertEquals(1, log.read(now - DAY).size)
        assertEquals(0, log.read(now).size)
        assertEquals("기한이 지난 문장은 파일에도 없다", 0, log.read(now - DAY).size)
        repeat(SentLog.MAX_COUNT + 5) { log.start("질문 $it", "OpenAI", now + it) }
        val kept = log.read(now)
        assertEquals(SentLog.MAX_COUNT, kept.size)
        assertEquals("질문 5", kept.first().text)
        assertEquals(kept.size, kept.map { it.id }.toSet().size)
        val last = kept.last()
        log.finish(last.id, SentResult.LIMIT)
        assertEquals(last.copy(result = SentResult.LIMIT), SentLog(context).read(now).last())
        log.clear()
        assertEquals(emptyList<SentSentence>(), log.read(now))
        log.finish(last.id, SentResult.READ) // 기다리는 동안 지운 기록은 되살아나지 않는다.
        assertEquals(emptyList<SentSentence>(), log.read(now))
    }

    @Test fun eachRequestOfTheSecretaryIsCountedWithTheRecordsItCarried() {
        val now = 200 * DAY
        val sentence = log.start("넷플 저번에 얼마", "OpenAI", now)
        val question = log.start("이번 달 얼마야?", "Anthropic · 모델", now, requests = 1)
        assertEquals("함께 보낸 기록 없음 · 요청 1번", log.read(now).last().along)
        log.more(question, mapOf("정기지출" to 12, "결제 합계" to 2))
        log.more(question, mapOf("결제 내역" to 3, "정기지출" to 1))
        log.more(question, emptyMap())
        log.finish(question, SentResult.ANSWERED)
        val (first, last) = SentLog(context).read(now)
        assertEquals("정기지출 13건, 결제 합계 2달, 결제 내역 3건 · 요청 4번", last.along)
        assertEquals(SentResult.ANSWERED, last.result)
        assertEquals("문장 하나만 보낸 것은 전과 같다", SentSentence(sentence, now, "넷플 저번에 얼마", "OpenAI", SentResult.UNKNOWN), first)
        assertNull(first.along)
        // 이어서 보낸 요청의 답은 아직 오지 않았다.
        log.more(question, emptyMap())
        assertEquals(SentResult.UNKNOWN, log.read(now).last().result)
        // 적을 곳이 없어졌으면 보내지 않게 알린다.
        log.clear()
        assertTrue(runCatching { log.more(question, emptyMap()) }.isFailure)
        assertEquals(emptyList<SentSentence>(), log.read(now))
    }

    /** 0.11.1까지는 다섯 항목만 적었다. */
    @Test fun aFileFromBeforeTheSecretaryStillOpens() {
        LockedFile(context, "sent.v1", "leap.sent.v1").write("""[{"id":3,"at":${200 * DAY},"text":"넷플 저번에 얼마","provider":"OpenAI","result":"READ"}]""".encodeToByteArray())
        assertEquals(listOf(SentSentence(3, 200 * DAY, "넷플 저번에 얼마", "OpenAI", SentResult.READ)), log.read(200 * DAY))
        assertEquals(4, log.start("다음", "OpenAI", 200 * DAY))
    }

    @Test fun everySentSentenceIsRecordedWithItsResult() = runBlocking {
        val found = RouteResult.Found("PAID", "none", "none")
        val answers = listOf(found to SentResult.READ, RouteResult.Limit to SentResult.LIMIT,
            RouteResult.Unavailable to SentResult.UNKNOWN, RouteResult.Failed("이유") to SentResult.UNKNOWN)
        for ((answer, _) in answers) assertEquals(answer, LoggedRouter(Fake { answer }, log).route("질문"))
        assertTrue(runCatching { LoggedRouter(Fake { error("끊김") }, log).route("질문") }.isFailure)
        // 답을 기다리다 화면을 닫아도 나갔을 수 있는 문장이 남는다.
        val waiting = CompletableDeferred<RouteResult>()
        val fake = Fake { waiting.await() }
        val job = launch(start = CoroutineStart.UNDISPATCHED) { LoggedRouter(fake, log).route("질문") }
        while (fake.asked == 0) yield()
        job.cancel()
        job.join()
        assertEquals(answers.map { it.second } + SentResult.UNKNOWN + SentResult.UNKNOWN, log.read(System.currentTimeMillis()).map { it.result })
    }

    @Test fun recordingDoesNotHideThatConsentIsStillNeeded() {
        val inner = object : QuestionRouter {
            override val provider = "OpenAI"
            override val terms = listOf("받는 곳" to "OpenAI")
            override var needsConsent = true
            override fun agree() { needsConsent = false }
            override suspend fun route(question: String) = RouteResult.Limit
        }
        val logged = LoggedRouter(inner, log)
        assertTrue(logged.needsConsent)
        assertEquals(inner.terms, logged.terms)
        logged.agree()
        assertFalse(inner.needsConsent || logged.needsConsent)
    }

    @Test fun nothingIsSentWhenItCannotBeRecordedAndErasingFixesIt() = runBlocking {
        file.writeText("읽을 수 없는 파일")
        val fake = Fake { RouteResult.Limit }
        val refused = LoggedRouter(fake, log).route("질문")
        assertTrue(refused is RouteResult.Failed && "보내지 않았어요" in refused.reason)
        assertEquals(0, fake.asked)
        assertTrue(runCatching { log.read(0) }.isFailure)
        log.clear()
        assertEquals(RouteResult.Limit, LoggedRouter(fake, log).route("질문"))
        assertEquals(1, fake.asked)
    }
}

internal class OutsideApplication : Application(), OutsideAi {
    override val router: QuestionRouter? = null
    override val sent by lazy { SentLog(this) }
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OutsideApplication::class, qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SentScreenTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before fun setUp() = TestKeys.register()
    @After fun tearDown() = TestKeys.unregister()

    private fun await(text: String) {
        rule.waitUntil(12_000) { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.waitForIdle()
    }
    private fun tap(text: String) {
        await(text)
        val node = rule.onNode(hasText(text) and hasClickAction())
        if (!node.isDisplayed()) node.performScrollTo()
        node.performClick()
        rule.waitForIdle()
    }

    @Test fun theUserSeesAndErasesWhatWasSent() {
        val sent = ApplicationProvider.getApplicationContext<OutsideApplication>().sent
        val now = System.currentTimeMillis()
        sent.finish(sent.start("넷플에 저번에 얼마나 줬는지", "OpenAI", now - 1_000), SentResult.READ)
        sent.more(sent.start("통신비는 언제더라", "Anthropic", now, requests = 1), mapOf("정기지출" to 12))
        tap("내 정보")
        tap("개인정보 보호")
        tap("외부 AI에 보낸 내역")
        await("넷플에 저번에 얼마나 줬는지")
        rule.onNodeWithText("뜻을 해석해 받았어요", substring = true).assertExists()
        rule.onNodeWithText("답을 받지 못했어요", substring = true).assertExists()
        rule.onNodeWithText("정기지출 12건 · 요청 2번", substring = true).assertExists()
        tap("목록 지우기")
        tap("취소")
        assertEquals(2, sent.read(now).size)
        tap("목록 지우기")
        tap("삭제")
        await("아직 보낸 것이 없어요.")
        assertEquals(0, sent.read(now).size)
        rule.onNodeWithText("목록 지우기").assertDoesNotExist()
    }
}
