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
import io.github.xkg4real.leap.concept.SENT_TITLE
import io.github.xkg4real.leap.outside.OwnKeyAi
import io.github.xkg4real.leap.secretary.DAILY
import io.github.xkg4real.leap.secretary.SHOPS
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

    @Test fun theSummaryAndBothDisclosuresIncludeTheActualRetentionAndChoices() {
        val terms = GateTerms("OpenAI")
        assertEquals(3, terms.opening.lines().size)
        assertTrue("자동으로 보내요" in terms.opening)
        assertTrue("앱이 답한 질문과 앱의 답 본문을 넣지 않아요" in terms.text)
        assertTrue("예산 초안은 방금 입력한 문장만 보내요" in terms.text)
        for (part in listOf("앱이 답한 질문", "앱의 답 본문", "“응”", "이번 달에 직접 확인", "다음 날 앱을 열면")) assertTrue(part, part in terms.text)
        val sentence = GateRouter("OpenAI", scope, {}, { AiGate.Outcome.Limit }, agreement(ApplicationProvider.getApplicationContext())).terms
        for (text in listOf(terms.text, sentence.joinToString(" ") { it.second }))
            for (part in listOf("24시간", "메모리", "다음 세션 요청")) assertTrue(part, part in text)
    }

    /** 비서의 동의에 국외 이전과 처리 위탁에서 알릴 것이 빠지지 않고, 처리방침과 같은 말을 한다. */
    @Test fun theTermsOfTheSecretaryMatchThePolicy() {
        for (companies in listOf("OpenAI", "Anthropic", "OpenAI, Anthropic")) {
            val terms = GateTerms(companies)
            val titles = terms.facts.map { it.first }
            for (part in listOf("알림에서 읽은 것은 보내지 않아요", "보내는 것", "그대로 나가는 이름", "보내지 않는 것", "받는 곳", "때와 방법", "목적", "보관 기간", "동의하지 않아도", "횟수", "AI가 답을 만들어요")) assertTrue(part, titles.any { part in it })
            for (part in listOf("LEAP 서버(서울)가 받아 $companies(미국)", "질문과 앞의 대화", "비서를 켠 뒤 나눈 대화에는 앱이 답한 질문", "알림의 원문, 계좌번호, 카드번호", "비서 동의 거두기", "저장하지 않아요", "무작위 번호", "틀릴 수 있어요", "엄마 용돈", "합계도 보내지 않아요", "만 19세 이상만", "묻지 않아도"))
                assertTrue(part, part in terms.text)
            for (company in companies.split(", ")) assertTrue(company, "($company)" in terms.receiver.first().second)
            for (wrong in listOf(SHOPS, "더한 금액과 건수", "바로 보내", "LEAP 서버를 거치지", "API 키", "→", "—")) assertFalse(wrong, wrong in terms.text)
        }
        assertNotEquals(GateTerms("OpenAI").text, GateTerms("OpenAI, Anthropic").text)
        val policy = java.io.File("../docs/privacy-policy-1.0.md").readText()
        for (name in listOf(DAILY, "비서 동의 거두기")) assertTrue(name, "**$name**" in policy)
        assertFalse(SHOPS in policy)
        assertTrue("개인정보 보호 → $SENT_TITLE → **목록 지우기**" in policy)
        // 알림에서 나온 것과 서버에 두는 것은 두 글이 같은 낱말로 빠짐없이 적는다. 도구가 보내는 것은 AgentToolsTest가 지킨다.
        val given = GateTerms("OpenAI").text
        val received = policy.substringAfter("## 5.").substringBefore("## 6.")
        for (part in listOf("알림에서 읽은 결제와 입출금", "합계도 보내지 않", "만 19세 이상", "되돌릴 수 없게 바꾼", "대화의 무작위 번호", "이용자 번호", "규정에 어긋나 거절된 횟수", "처음 쓴 날",
            "처음 온 지 7일이 안 ", "걸린 시간, 오류의 종류", "30일", "여섯 마디, 곧 주고받은 세 번까지", "번호로 바꿔 보내", "넷플릭스처럼 누구나 아는 구독의 이름과 줄여 적은",
            "알림에서 찾은 것이라도", "확인해서 정기지출, 입출금 일정이나 할 일로 저장했으면", "기록이라 이름, 금액, 날짜를 보")) assertTrue(part, part in given && part in received)
        for (old in listOf("금액만 보내요", "숫자만 두었다가", "시각만 두었다가", "전에는 알림에서", "여섯 번까지", "이 휴대폰에서만 써요")) assertFalse(old, old in given)
        // 보내지 않는다는 말 바로 뒤에 저장한 것은 보낸다고 적는다. 아래에만 있으면 맨 위만 읽은 사람이 모른다.
        assertTrue(GateTerms("OpenAI").change.second.endsWith("저장했으면 내 기록이라 이름, 금액, 날짜를 보내요."))
        for (told in listOf("알림에서 읽은 결제와 입출금은 보내지 않지만, 확인해서 기록으로 저장한 것은 보냅니다.", "질문과 기록, 답을 저장하지 않습니다.")) assertTrue(told, told in policy.substringBefore("## 1."))
    }

    /** AI 회사에 함께 가는 번호, 막히는 때와 그동안 서버에 남는 것, 휴대폰이 돌려보내는 날을 두 동의에서 모두 말한다. */
    @Test fun bothTermsTellAboutTheNumberTheBlockAndTheFirstDay() {
        val secretary = GateTerms("OpenAI, Anthropic")
        val sentence = GateRouter("OpenAI, Anthropic", scope, {}, { AiGate.Outcome.Limit }, agreement(ApplicationProvider.getApplicationContext())).terms
        for (terms in listOf(secretary.facts, sentence)) {
            val text = terms.joinToString("\n") { it.second }
            for (part in listOf("이용자 번호", "되돌릴 수 없게 바꾼", "규정에 어긋나는", "30일까지", "처음 쓴 날", "규정에 어긋나 거절된 횟수", "걸린 시간, 오류의 종류는 30일 동안 둬요")) assertTrue(part, part in text)
        }
        val received = secretary.receiver.toMap()
        assertTrue("OpenAI, Anthropic" in received.getValue("함께 가는 이용자 번호"))
        for (part in listOf("규정에 어긋나 거절된 횟수", "막은 이용자 번호와 끝나는 날")) assertTrue(part, part in received.getValue("보관 기간"))
        // 번호까지 저장하지 않는다고 하지 않는다. AI 회사가 번호를 얼마나 두는지는 LEAP이 정하지 못한다.
        assertTrue("AI 회사에는 질문과 기록, 답을 저장하지 않도록" in received.getValue("보관 기간").replace("OpenAI, Anthropic", "AI 회사"))
    }

    /** 동의 글에 적은 회사와 서버에 부르라고 하는 회사가 같고, 서버가 맡긴 글은 앱을 다시 켠 뒤에도 돌아간다. */
    @Test fun theSessionNamesTheAgreedCompaniesAndGivesBackTheFirstDay() {
        assertEquals(listOf("openai", "anthropic"), vendors("OpenAI, Anthropic"))
        assertEquals(listOf("anthropic"), vendors("Anthropic"))
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        assertNull(since(context))
        Backend().use { backend ->
            fun open(): org.json.JSONObject {
                backend.sent.clear()
                val gate = AiGate("https://api.example.com", vendors("OpenAI, Anthropic"), { installId(context) }, { "proof" }, { since(context) }, { keepSince(context, it) }, connect = backend::connect)
                assertTrue(background { gate.route("가") } is AiGate.Outcome.Codes)
                return org.json.JSONObject(backend.sent.first().second)
            }
            val first = open()
            assertEquals("""["openai","anthropic"]""", first.getJSONArray("companies").toString())
            assertFalse(first.has("since"))
            backend.since = "second"
            assertEquals("first", open().getString("since"))
            assertEquals("second", since(context))
            assertEquals("설치 번호와 한 파일에 있어 함께 지워진다", setOf("install", "since"), context.getSharedPreferences("outside", 0).all.keys)
        }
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
