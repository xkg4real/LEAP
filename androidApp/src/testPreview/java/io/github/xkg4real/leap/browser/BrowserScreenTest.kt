package io.github.xkg4real.leap.browser

import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebView
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ApplicationProvider
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.agent.AgentStep
import io.github.xkg4real.leap.agent.ToolResult
import io.github.xkg4real.leap.browse.Approval
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.browse.CancelDesk
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.browse.HandOver
import io.github.xkg4real.leap.concept.ConceptTheme
import io.github.xkg4real.leap.concept.DisplayMode
import io.github.xkg4real.leap.followup.TestKeys
import io.github.xkg4real.leap.outside.SentResult
import io.github.xkg4real.leap.outside.SiteRule
import io.github.xkg4real.leap.ownkey.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = OwnKeyApplication::class, shadows = [AnsweringWebView::class], qualifiers = "ko-rKR-w390dp-h844dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BrowserScreenTest {
    private val app get() = ApplicationProvider.getApplicationContext<OwnKeyApplication>()
    private val consent get() = File(app.noBackupFilesDir, "browser-consent.v1")

    @get:Rule(order = 0) val storage = object : ExternalResource() {
        override fun before() {
            TestKeys.register()
            AnsweringWebView.reset()
        }
        override fun after() {
            for (name in listOf("ai-consent.v1", "ai-key.v1", "sent.v1", "browser-consent.v1")) File(app.noBackupFilesDir, name).delete()
            TestKeys.unregister()
        }
    }
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()

    private val ends = mutableListOf<BrowseEnd>()
    private val laftel = SiteList(ByteArray(0), ByteArray(0)).site(offer())!!
    private var open by mutableStateOf(true)
    /** 브라우저 뒤의 화면이 눌린 횟수. */
    private var behind = 0

    /** 비서를 연결하고, [agree]면 해지 화면을 보내는 데도 동의한다. */
    private fun connect(company: String = "haiku", https: Https = https(Vendor()), agree: Boolean = true) {
        app.fake = https(Vendor())
        // 화면이 열리며 저장한 동의를 읽는 중이다. 다 읽기 전에 연결하면 늦게 온 ‘동의 없음’이 방금 한 동의를 덮는다.
        until { app.connection.ready }
        runBlocking {
            app.connection.connect(spec.models.first { it.id == company }, KEYS.getValue(company))
            app.connection.asking?.let { assertTrue(app.connection.agree(it.copy(at = 1))) }
            app.fake = https
            if (agree) assertTrue(app.browser.agree())
        }
    }
    private fun show(site: CancelSite = laftel) {
        rule.runOnUiThread { rule.activity.setContent { ConceptTheme(DisplayMode.GLASS) {
            Box(Modifier.fillMaxSize().clickable { behind++ })
            if (open) app.BrowserScreen(offer(), site) { ends += it }
        } } }
        rule.waitForIdle()
    }
    private fun web(): WebView {
        fun find(view: android.view.View): WebView? = view as? WebView ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { find(group.getChildAt(it)) } }
        return find(rule.activity.window.decorView) ?: error("브라우저가 없다")
    }
    private fun waitsFor(work: suspend CancelDesk.() -> BrowseEnd) { app.errand = { _, _, desk, _, _ -> desk.work() } }
    private fun tap(text: String) { rule.onNode(hasText(text) and hasClickAction()).performClick(); rule.waitForIdle() }
    /** 기다리는 동안 화면 스레드에 쌓인 일도 돌린다. */
    private fun until(met: () -> Boolean) = rule.waitUntil(6_000) { rule.waitForIdle(); met() }
    private fun back() { rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }; rule.waitForIdle() }
    private fun secure() = rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0

    @Test fun nothingOpensWithoutBothConsentsAndACheckedSite() {
        var ran = 0
        app.errand = { _, _, _, _, _ -> ran++; BrowseEnd.Stopped("") }
        fun refused(site: CancelSite = laftel) {
            ends.clear()
            open = true
            show(site)
            assertTrue("${ends}", ends.single() is BrowseEnd.Stopped)
            assertTrue(runCatching { web() }.isFailure)
            open = false
            rule.waitForIdle()
        }
        assertFalse(app.ready)
        refused()
        connect(agree = false)
        assertFalse("비서 동의만으로는 열지 않는다", app.ready)
        refused()
        runBlocking { app.browser.agree() }
        assertTrue(app.ready)
        refused(CancelSite("moon.example", "https://moon.example/"))
        refused(laftel.copy(start = "http://laftel.net/"))
        refused(laftel.copy(start = "https://other.example/"))
        assertEquals(0, ran)
        assertEquals(SiteRule.UNKNOWN, app.rule("moon.example"))
    }

    @Test fun theConsentIsAskedApartAndGoesAwayWithTheSecretary() {
        connect(agree = false)
        var done = 0
        rule.runOnUiThread { rule.activity.setContent { ConceptTheme(DisplayMode.GLASS) { Column(Modifier.verticalScroll(rememberScrollState())) { app.ConsentScreen { done++ } } } } }
        rule.waitForIdle()
        val terms = BrowserTerms("Anthropic")
        assertTrue(terms.sends.first().second.startsWith("해지할 구독의 이름"))
        for ((title, text) in terms.facts) {
            rule.onNodeWithText(title, substring = true).assertExists()
            rule.onNodeWithText(text, substring = true).assertExists()
        }
        for (button in listOf("동의하지 않기", "동의하고 맡기기")) rule.onNodeWithText(button).assertHeightIsAtLeast(48.dp)
        rule.onNodeWithText("동의하지 않기").performScrollTo()
        tap("동의하지 않기")
        assertTrue(done == 1 && !consent.exists() && !app.ready)
        tap("동의하고 맡기기")
        until { done == 2 }
        assertTrue(app.ready)
        assertFalse("글은 잠가 둔다", "보내는" in consent.readBytes().decodeToString())

        runBlocking { app.connection.withdraw() }
        assertTrue("비서 동의를 거두면 함께 지워진다", !consent.exists() && app.browser.agreed == null && !app.ready)
        connect()
        assertTrue(app.ready)
        runBlocking { app.connection.disconnect() }
        assertTrue(!consent.exists() && !app.ready)
        connect("haiku")
        runBlocking { app.browser.withdraw() }
        assertTrue("이 동의만 거두면 비서는 남는다", !app.ready && app.secretary != null && !consent.exists())
        connect("haiku")
        connect("luna", agree = false)
        assertFalse("다른 회사에 한 동의를 쓰지 않는다", app.ready || consent.exists())
        connect("luna")
        app.eraseKey()
        assertFalse(consent.exists())
    }

    @Test fun onlyTheCancelButtonOfTheSheetApproves() {
        connect()
        val answers = mutableListOf<Boolean>()
        val ask = Approval("라프텔 멤버십", "멤버십 해지하기", "스탠다드", null, listOf("해지하면 보관함이 지워져요"))
        waitsFor {
            repeat(4) { answers += approve(ask) }
            awaitCancellation()
        }
        show()
        rule.onNode(SemanticsMatcher.expectValue(SemanticsProperties.PaneTitle, "해지 승인")).assertExists()
        for (text in listOf("라프텔 멤버십", "멤버십 해지하기", "스탠다드", "화면에서 찾지 못했어요", "해지하면 보관함이 지워져요")) rule.onNodeWithText(text).assertExists()
        // 창 안에서 뒤로 가기는 그 창이 받는다.
        val sheet = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        rule.runOnUiThread { sheet.onBackPressed() }
        until { answers.size == 1 }
        rule.waitForIdle()
        tap("그만두기")
        assertEquals(listOf(false, false), answers)
        rule.mainClock.autoAdvance = false
        rule.mainClock.advanceTimeBy(300)
        rule.onNode(hasText("해지하기") and hasClickAction()).performClick()
        rule.mainClock.advanceTimeBy(100)
        assertEquals("막 올라온 창의 단추는 바로 눌리지 않는다", 2, answers.size)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        tap("해지하기")
        until { answers.size == 3 }
        assertTrue(answers.last())
        assertTrue(ends.isEmpty())
    }

    @Test fun touchingThePageTakesOverAndTheUserHandsItBack() {
        connect()
        var turns = 0
        app.errand = { _, page, desk, _, _ ->
            desk.doing("멤버십 화면을 보고 있어요")
            while (true) { page.scroll(true); turns++; kotlinx.coroutines.delay(500) }
            @Suppress("UNREACHABLE_CODE") BrowseEnd.Stopped("")
        }
        show()
        rule.onNodeWithText("laftel.net").assertExists()
        rule.onNodeWithText("laftel.net").performTouchInput { click() }
        assertEquals("뒤의 화면은 눌리지 않는다", 0, behind)
        assertFalse(secure())
        rule.onNodeWithText("멤버십 화면을 보고 있어요").assertExists()
        assertEquals("비서가 움직이는 동안 화면 읽기는 페이지를 따라가지 않는다", android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS, web().importantForAccessibility)
        rule.onRoot().performTouchInput { down(Offset(centerX, centerY)); up() }
        rule.waitForIdle()
        rule.onNodeWithText("직접 하는 중이에요").assertIsDisplayed()
        assertTrue("스스로 넘겨받은 동안에도 비밀번호를 적을 수 있다", secure())
        val before = turns
        rule.mainClock.advanceTimeBy(20_000)
        rule.waitForIdle()
        assertTrue("넘겨받은 뒤로 비서는 움직이지 않는다", turns <= before + 1)
        tap("이어서 맡기기")
        assertFalse(secure())
        rule.onNodeWithText("직접 하는 중이에요").assertDoesNotExist()
        // 뒤로 가기도 먼저 넘겨받는 일이다.
        back()
        rule.onNodeWithText("직접 하는 중이에요").assertIsDisplayed()
        tap("이어서 맡기기")
        tap("직접 하기")
        rule.onNodeWithText("직접 하는 중이에요").assertIsDisplayed()
        tap("그만두기")
        rule.onNodeWithText("여기부터는 직접 해 주세요").assertIsDisplayed()
        assertTrue("멈춰도 화면은 남는다", ends.isEmpty())
        tap("마치고 닫기")
        assertTrue(ends.single() is BrowseEnd.Stopped)
    }

    @Test fun signingInIsHiddenFromCapturesAndRefusingEndsTheErrand() {
        connect()
        val answers = mutableListOf<Boolean>()
        waitsFor {
            answers += handOver(HandOver.LOGIN, "이메일로 로그인")
            answers += handOver(HandOver.CHOICE, null)
            BrowseEnd.Stopped("고르지 않았어요.")
        }
        assertFalse(secure())
        show()
        rule.onNodeWithText("로그인해 주세요").assertIsDisplayed()
        rule.onNodeWithText("사이트의 글: “이메일로 로그인”").assertExists()
        assertTrue(secure())
        // 로그인은 흔히 다른 주소에서 한다. 비슷한 이름의 가짜일 수 있어 어디인지 크게 알린다.
        rule.onNodeWithText("다른 사이트예요", substring = true).assertDoesNotExist()
        rule.runOnUiThread { web().run { loadUrl("https://laftel.net.login.example/"); webViewClient.onPageStarted(this, url!!, null) } }
        rule.waitForIdle()
        rule.onNodeWithText("‘laftel.net.login.example’", substring = true).assertIsDisplayed()
        tap("이어서 맡기기")
        rule.onNodeWithText("직접 골라 주세요").assertIsDisplayed()
        assertFalse(secure())
        tap("그만두기")
        assertEquals(listOf(true, false), answers)
        rule.onNodeWithText("고르지 않았어요.", substring = true).assertIsDisplayed()
    }

    @Test fun leavingTheAppPausesAndTurningThePhoneDoesNot() {
        connect()
        waitsFor { awaitCancellation() }
        show()
        val page = web()
        rule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        rule.activityRule.scenario.recreate()
        show()
        assertSame("화면을 돌려도 로그인한 페이지가 그대로 있다", page, web())
        assertFalse(shadowOf(page).wasDestroyCalled())
        rule.onNodeWithText("직접 하기").assertIsDisplayed()
        rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        rule.onNodeWithText("앱을 내린 사이 멈췄어요").assertIsDisplayed()
        tap("이어서 맡기기")
        rule.onNodeWithText("앱을 내린 사이 멈췄어요").assertDoesNotExist()
        assertTrue(ends.isEmpty())
    }

    @Test fun closingAsksOnceAndErasesTheTraces() {
        connect()
        var running = true
        waitsFor { try { awaitCancellation() } finally { running = false } }
        show()
        val page = web()
        rule.onNodeWithContentDescription("브라우저 닫기").performClick()
        tap("계속 보기")
        assertTrue(running && ends.isEmpty())
        rule.onNodeWithContentDescription("브라우저 닫기").performClick()
        rule.onNode(hasText("닫기") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        assertTrue(!running && ends.single() is BrowseEnd.Stopped)
        shadowOf(page).run { assertTrue(wasDestroyCalled() && wasClearCacheCalled() && wasClearHistoryCalled()) }
        open = false
        rule.waitForIdle()
        assertEquals("끝은 한 번만 알린다", 1, ends.size)
    }

    /** 닫을지 묻는 동안 비서가 해지까지 가지 않고, 그사이 나온 결과는 버리지 않는다. */
    @Test fun askingToCloseHoldsTheSecretaryAndKeepsAnEndingThatCame() {
        connect()
        lateinit var turn: () -> Turn
        val read = CompletableDeferred<Unit>()
        val done = BrowseEnd.Cancelled("해지가 완료되었어요", null)
        app.errand = { _, _, desk, _, _ -> turn = { desk.turn.value }; read.await(); done }
        show()
        assertEquals(Turn.Agent, turn())
        rule.onNodeWithContentDescription("브라우저 닫기").performClick()
        rule.waitForIdle()
        assertEquals(BrowserDesk.TAKEN, turn())
        tap("계속 보기")
        tap("이어서 맡기기")
        assertEquals(Turn.Agent, turn())
        rule.onNodeWithContentDescription("브라우저 닫기").performClick()
        read.complete(Unit)
        until { turn() is Turn.Over }
        rule.onNode(hasText("닫기") and hasClickAction() and hasAnyAncestor(isDialog())).performClick()
        rule.waitForIdle()
        assertEquals(listOf<BrowseEnd>(done), ends)
    }

    /** 어떻게 끝났는지를 제목과 위의 상태 줄이 같게 말한다. */
    @Test fun eachEndingHasItsOwnWords() {
        connect()
        fun ended(end: BrowseEnd, state: String, title: String, body: String, button: String) {
            waitsFor { end }
            open = true
            show()
            for (text in listOf(state, title, body)) rule.onNodeWithText(text).assertIsDisplayed()
            tap(button)
            assertEquals(end, ends.last())
            open = false
            rule.waitForIdle()
        }
        ended(BrowseEnd.Cancelled("해지가 완료되었어요", null), "비서가 할 일을 마쳤어요", "해지됐다는 글을 확인했어요", "아래 글과 화면이 맞는지 봐 주세요.", "확인")
        for (reason in listOf("15분 안에 해지까지 가지 못했어요", "15분 안에 해지까지 가지 못했어요."))
            ended(BrowseEnd.Stopped(reason), "비서가 멈췄어요", "여기부터는 직접 해 주세요", "15분 안에 해지까지 가지 못했어요. 화면은 그대로 두었어요.", "마치고 닫기")
        ended(BrowseEnd.Declined, "비서가 멈췄어요", "해지하지 않기로 했어요", "화면은 그대로 두었어요.", "확인")
    }

    /** 뒤의 입력란이 글자판을 쥐고 있으면 멈추기와 직접 하기가 나오지 않는다. */
    @Test fun openingTakesTheKeyboardFromTheScreenBehind() {
        connect()
        waitsFor { awaitCancellation() }
        var typing = false
        open = false
        rule.runOnUiThread { rule.activity.setContent { ConceptTheme(DisplayMode.GLASS) {
            BasicTextField("", {}, Modifier.testTag("behind").onFocusChanged { typing = it.isFocused })
            if (open) app.BrowserScreen(offer(), laftel) { ends += it }
        } } }
        rule.onNodeWithTag("behind").performClick()
        rule.waitForIdle()
        assertTrue(typing)
        open = true
        rule.waitForIdle()
        assertFalse(typing)
        rule.onNodeWithText("멈추기").assertIsDisplayed()
    }

    /** 사이트의 긴 글이 잘리면 뒤에 적힌 환불 안내를 못 보고 확인을 누른다. */
    @Test @Config(fontScale = 2f, qualifiers = "ko-rKR-w780dp-h360dp-land-xhdpi") fun aLongQuestionFromTheSiteCanBeReadToTheEnd() {
        connect()
        val text = "해지하면 쿠폰이 사라져요. ".repeat(18) + "환불되지 않습니다."
        app.errand = { _, _, desk, _, _ -> desk.raise(Question("사이트가 물어요", text, "확인", "취소") {}); awaitCancellation() }
        show()
        val scroll = rule.onNodeWithText(text).fetchSemanticsNode().config[SemanticsProperties.VerticalScrollAxisRange]
        assertTrue(scroll.maxValue() > 0)
        for (button in listOf("확인", "취소")) rule.onNode(hasText(button) and hasClickAction()).assertIsDisplayed()
    }

    /** 부르는 쪽이 화면을 그냥 걷어도 흔적은 남지 않는다. */
    @Test fun theEndIsShownFirstAndRemovingTheScreenAlsoCloses() {
        connect()
        waitsFor { BrowseEnd.Cancelled("2027년 1월 14일까지 볼 수 있어요", null) }
        show()
        rule.onNodeWithText("해지됐다는 글을 확인했어요").assertIsDisplayed()
        rule.onNodeWithText("사이트의 글: “2027년 1월 14일까지 볼 수 있어요”").assertExists()
        assertTrue("사용자가 본 뒤에 끝난다", ends.isEmpty())
        tap("확인")
        assertEquals(listOf<BrowseEnd>(BrowseEnd.Cancelled("2027년 1월 14일까지 볼 수 있어요", null)), ends)
        open = false
        rule.waitForIdle()
        open = true
        rule.waitForIdle()
        val page = web()
        open = false
        rule.waitForIdle()
        assertTrue(shadowOf(page).wasDestroyCalled())
        assertEquals(1, ends.size)
    }

    /** 사이트가 이상한 답을 하게 만들어도 앱이 꺼지지 않는다. */
    @Test fun aBrokenErrandStopsAndLeavesThePage() {
        connect()
        app.errand = { _, page, _, _, _ -> page.look(); BrowseEnd.Stopped("") }
        AnsweringWebView.answer = { if (it == "(\"state\")") AnsweringWebView.CALM else AnsweringWebView.page(AnsweringWebView.item("ROBOT", "글")) }
        show()
        rule.runOnUiThread { web().run { webViewClient.onPageFinished(this, url!!) } }
        until { rule.onAllNodesWithText("여기부터는 직접 해 주세요").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(ends.isEmpty() && !shadowOf(web()).wasDestroyCalled())
    }

    @Test fun changingTheConnectionStopsTheErrand() {
        connect()
        var running = true
        waitsFor { try { awaitCancellation() } finally { running = false } }
        show()
        runBlocking { app.connection.withdraw() }
        until { !running }
        rule.onNodeWithText("AI 연결이나 동의가 바뀌어", substring = true).assertIsDisplayed()
    }

    /** 요청을 보내는 사이에 동의를 거두면 그 요청이 끊기고, 사용자가 멈춘 것과 나누어 알린다. */
    @Test fun theLogNamesTheCancellationAndCountsTheScreensAndOpenAiUsesTheCarefulModel() {
        val script = Scripted(Company.OPENAI.calls(Triple("a", "press", "{}")), null)
        connect("luna", script.https)
        val steps = mutableListOf<AgentStep>()
        app.errand = { brain, _, _, _, _ ->
            val chat = brain.open("지침", emptyList(), emptyList(), daily = false)
            steps += chat.say("화면을 보고 다음에 누를 것을 고르세요", 60_000)
            steps += chat.answer(listOf(ToolResult("a", "press", "{}", kinds = mapOf("해지 화면" to 1))), null, 60_000)
            BrowseEnd.Stopped("")
        }
        show()
        until { script.sent.size == 2 && script.sent[1].text.isNotEmpty() || steps.any { it is AgentStep.Stopped } }
        assertEquals("$steps ${steps.map { (it as? AgentStep.Stopped)?.reason }}", 2, script.sent.size)
        assertEquals("gpt-6.2-sol", script.sent[0].body.getString("model"))
        val row = app.sent.read(System.currentTimeMillis()).single()
        assertEquals("라프텔 해지", row.text)
        assertEquals("OpenAI · GPT-6.2 Sol", row.provider)
        assertEquals("해지 화면 1번 · 요청 2번", row.along)
        assertEquals("두 번째 답은 아직 오지 않았다", SentResult.UNKNOWN, row.result)
        runBlocking { app.connection.withdraw() }
        until { script.sent[1].isClosed }
        rule.waitForIdle()
        assertEquals(1, steps.size)
        rule.onNodeWithText("AI 연결이나 동의가 바뀌어", substring = true).assertIsDisplayed()
    }

    @Test fun theButtonsStayReachableInEveryShape() {
        connect()
        waitsFor {
            handOver(HandOver.LOGIN, "가".repeat(150))
            approve(Approval("라프텔 멤버십", "멤버십 해지하기", null, null, List(4) { "주의할 점 ${it + 1} ".repeat(6) }))
            awaitCancellation()
        }
        for (shape in listOf("w360dp-h780dp-port", "w780dp-h360dp-land", "w600dp-h960dp-port")) for (scale in listOf(1f, 2f)) {
            org.robolectric.RuntimeEnvironment.setQualifiers("+$shape")
            org.robolectric.RuntimeEnvironment.setFontScale(scale)
            rule.activityRule.scenario.recreate()
            open = true
            show()
            fun reach(text: String) = rule.onNode(hasText(text) and hasClickAction()).assertIsDisplayed().assertHeightIsAtLeast(48.dp)
            reach("이어서 맡기기")
            reach("그만두기")
            assertTrue("$shape $scale 페이지가 남는다", (web().parent as android.view.View).height > rule.activity.window.decorView.height / 4)
            tap("이어서 맡기기")
            // 주의할 점이 다 보이기 전에는 해지하기가 나오지 않는다.
            fun more() = rule.onAllNodesWithText("아래 더 보기").fetchSemanticsNodes().isNotEmpty()
            while (more()) {
                rule.onNodeWithText("해지하기").assertDoesNotExist()
                reach("그만두기")
                tap("아래 더 보기")
            }
            reach("해지하기")
            reach("그만두기")
            rule.onNodeWithText("주의할 점 4", substring = true).assertIsDisplayed()
            open = false
            rule.waitForIdle()
        }
    }
}
