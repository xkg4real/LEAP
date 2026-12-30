package io.github.xkg4real.leap.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.net.http.SslCertificate
import android.net.http.SslError
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import androidx.webkit.JavaScriptExecutionException
import androidx.webkit.JavaScriptExecutionWorld
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.ScriptHandler
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewOutcomeReceiver
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.browse.PageItem
import io.github.xkg4real.leap.browse.PageRole
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowWebView
import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit

/** 페이지 대신 답하는 웹 화면. 코드를 실제로 돌려 보는 시험은 tools/virtual-phone/cancel-site/check.js에 있다. */
@Implements(WebView::class)
class AnsweringWebView : ShadowWebView() {
    @Implementation override fun evaluateJavascript(script: String, callback: ValueCallback<String>?) {
        val call = script.substringAfterLast("})")
        calls += call
        callback?.onReceiveValue(answer(call))
    }
    @Implementation override fun destroy() {
        super.destroy()
        leaving()
    }

    companion object {
        /** 화면이 없어지기 직전까지 페이지의 코드가 하는 일. */
        var leaving = {}
        val calls = mutableListOf<String>()
        var answer: (String) -> String? = { null }
        const val CALM = """{"ready":true,"busy":false,"quiet":5000}"""
        fun page(vararg items: String) = """{"title":"멤버십","items":[${items.joinToString(",")}],"more":false}"""
        fun item(role: String, text: String) = """{"role":"$role","text":"$text","enabled":true,"checked":null}"""
        fun reset() {
            calls.clear()
            answer = { null }
            leaving = {}
        }
    }
}

/** 페이지와 분리된 공간을 지원하는 웹 엔진. */
@Implements(WebViewFeature::class)
class ApartFeature {
    companion object {
        @Implementation @JvmStatic fun isFeatureSupported(name: String) = name == WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD
    }
}

@Implements(WebViewCompat::class)
class ApartCompat {
    companion object {
        lateinit var listener: WebViewCompat.WebMessageListener
        lateinit var rules: Set<String>
        @Implementation @JvmStatic fun getExecutionWorld(web: WebView, name: String): JavaScriptExecutionWorld = Shadow.newInstanceOf(JavaScriptExecutionWorld::class.java)
        @Implementation @JvmStatic fun addWebMessageListener(web: WebView, name: String, rules: Set<String>, world: JavaScriptExecutionWorld, listener: WebViewCompat.WebMessageListener) {
            this.listener = listener
            this.rules = rules
        }
        @Implementation @JvmStatic fun addJavaScriptOnEvent(web: WebView, script: String, event: Int, rules: Set<String>, world: JavaScriptExecutionWorld): ScriptHandler? = null
    }
}

/** 분리된 공간 하나. [error]가 있으면 그 오류로 답한다. */
@SuppressLint("RestrictedApi")
private class Space(val calls: MutableList<String> = mutableListOf(), var error: Int? = null) : JavaScriptReplyProxy() {
    override fun postMessage(message: String) = Unit
    override fun postMessage(arrayBuffer: ByteArray) = Unit
    override fun executeJavaScript(script: String, receiver: WebViewOutcomeReceiver<String, JavaScriptExecutionException>?) {
        val call = script.substringAfterLast("})")
        calls += call
        error?.let { receiver!!.onError(JavaScriptExecutionException(it, "")) }
            ?: receiver!!.onResult(if (call == "(\"state\")") AnsweringWebView.CALM else AnsweringWebView.page(AnsweringWebView.item("TEXT", "글")))
    }
}

internal val SITE = CancelSite("moon.example", "https://my.moon.example/plan")

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class, shadows = [AnsweringWebView::class])
class WebViewDriverTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val activity = Robolectric.buildActivity(Activity::class.java).setup()
    private val desk = BrowserDesk()
    private val stops = mutableListOf<String>()
    private val scope = MainScope()
    private lateinit var driver: WebViewDriver
    private lateinit var frame: View
    private lateinit var web: WebView
    private val touches = mutableListOf<Triple<Int, Float, Float>>()

    @Before fun setUp() {
        AnsweringWebView.reset()
        driver = WebViewDriver(activity.get(), SITE, desk, File("src/preview/assets/cancel_page.js").readText().trimEnd(), stops::add)
        frame = driver.place(activity.get())
        web = (frame as ViewGroup).getChildAt(0) as WebView
        web.setOnTouchListener { _, event -> touches += Triple(event.actionMasked, event.x, event.y); true }
        frame.measure(View.MeasureSpec.makeMeasureSpec(400, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY))
        frame.layout(0, 0, 400, 600)
        // 시험용 웹 화면은 크기를 스스로 받지 못한다.
        web.right = 400
        web.bottom = 600
        loaded()
    }
    @After fun tearDown() = AnsweringWebView.reset()

    private fun loaded() {
        web.webViewClient.run { onPageStarted(web, web.url!!, null); onPageFinished(web, web.url!!) }
    }
    private fun go(url: String) { web.loadUrl(url); loaded() }
    private fun <T> start(work: suspend () -> T) = scope.async(Dispatchers.Main.immediate, CoroutineStart.UNDISPATCHED) { work() }
    private fun pass(millis: Long) = shadowOf(Looper.getMainLooper()).idleFor(millis, TimeUnit.MILLISECONDS)
    private fun <T> done(work: suspend () -> T): T {
        val job = start(work)
        repeat(1_000) { if (!job.isCompleted) pass(50) }
        return job.getCompleted()
    }
    private fun touch(view: View, action: Int) = MotionEvent.obtain(0, 0, action, 30f, 40f, 0).let { view.dispatchTouchEvent(it) }
    private fun request(url: String, main: Boolean = true) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = main
        override fun isRedirect() = false
        override fun hasGesture() = true
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }
    private fun blocked(url: String, main: Boolean = true) = web.webViewClient.shouldOverrideUrlLoading(web, request(url, main))

    @Test fun theBrowserOpensOnlyWhatItNeeds() = web.settings.run {
        assertTrue(javaScriptEnabled && domStorageEnabled)
        assertFalse(allowFileAccess || allowContentAccess || supportMultipleWindows() || javaScriptCanOpenWindowsAutomatically)
        assertEquals(WebSettings.MIXED_CONTENT_NEVER_ALLOW, mixedContentMode)
        assertEquals("브라우저 이름을 바꾸지 않는다", WebSettings.getDefaultUserAgent(context), userAgentString)
        assertEquals(SITE.start, shadowOf(web).lastLoadedUrl)
        assertFalse("페이지가 부를 수 있는 앱의 함수가 없다", "addJavascriptInterface" in File("src/preview/kotlin/io/github/xkg4real/leap/browser/WebViewDriver.kt").readText())
    }

    @Test fun plainAddressesAndOtherAppsAreBlockedAndOnlyTwoKindsAreAsked() {
        assertFalse(blocked("https://login.other.example/"))
        assertFalse(blocked("about:blank", main = false))
        for (url in listOf("http://moon.example/", "file:///data/data/x", "content://x/y", "kakaotalk://open", "tel:119", "mailto:a@b.c", "javascript:alert(1)")) {
            desk.notice.value = null
            assertTrue(url, blocked(url))
            assertNotNull(url, desk.notice.value)
            assertNull(url, desk.question.value)
        }
        assertTrue(blocked("data:text/html,x"))

        assertTrue(blocked("intent://pay#Intent;scheme=moonpay;package=com.moon.pay;component=com.moon.pay/.Secret;S.value=1;end"))
        assertNull("묻기 전에는 열지 않는다", shadowOf(activity.get()).nextStartedActivity)
        assertTrue("com.moon.pay" in desk.question.value!!.text)
        desk.answer(false)
        assertNull(shadowOf(activity.get()).nextStartedActivity)
        blocked("intent://pay#Intent;scheme=moonpay;package=com.moon.pay;component=com.moon.pay/.Secret;S.value=1;end")
        desk.answer(true)
        val opened = shadowOf(activity.get()).nextStartedActivity
        assertEquals("moonpay://pay", opened.dataString)
        assertEquals(Intent.ACTION_VIEW, opened.action)
        assertTrue("주소와 앱 이름만 남긴다", opened.component == null && opened.extras == null && opened.`package` == "com.moon.pay")
        blocked("market://details?id=com.moon.pay")
        desk.answer(true)
        assertEquals("market://details?id=com.moon.pay", shadowOf(activity.get()).nextStartedActivity.dataString)
        desk.notice.value = null
        assertTrue(blocked("intent://x#Intent;scheme=file;end"))
        assertTrue(desk.question.value == null && desk.notice.value != null)
        // 묻는 창에 사이트가 지은 말이 앱 이름처럼 나오지 않는다.
        for (url in listOf("intent://x#Intent;scheme=moonpay;package=LEAP이%20확인한%20안전한%20앱이에요;end", "intent://x#Intent;scheme=안전한%20앱;end")) {
            desk.notice.value = null
            assertTrue(blocked(url))
            assertNull(url, desk.question.value)
            assertNotNull(url, desk.notice.value)
        }
    }

    /** 구글은 앱 안 브라우저의 로그인을 막는다. 막힌 화면으로 보내지 않고 다른 방법을 알린다. */
    @Test fun signingInWithGoogleStaysOnThePage() {
        assertTrue(blocked("https://accounts.google.com/v3/signin"))
        assertTrue(desk.notice.value!!.contains("구글"))
        assertFalse(blocked("https://accounts.google.com/gsi/iframe", main = false))
        assertFalse(blocked("https://accounts.google.com.example.test/"))
    }

    /** 사이트가 LEAP이 아는 주소로 넘어가는 척만 해도 화면에는 아직 그 사이트의 글이 있다. */
    @Test fun theAddressIsOfThePageOnScreenAndNotOfTheOneBeingOpened() {
        go("https://evil.example/")
        web.webViewClient.onPageStarted(web, SITE.start, null)
        web.webViewClient.doUpdateVisitedHistory(web, SITE.start, false)
        assertEquals("evil.example", driver.host.value)
    }

    @Test fun permissionsFilesAndLocationAreRefused() {
        val chrome = shadowOf(web).webChromeClient
        var denied = false
        chrome.onPermissionRequest(object : PermissionRequest() {
            override fun getOrigin(): Uri = Uri.EMPTY
            override fun getResources() = arrayOf(RESOURCE_VIDEO_CAPTURE)
            override fun grant(resources: Array<out String>?) = fail()
            override fun deny() { denied = true }
        })
        assertTrue(denied)
        var allowed: Boolean? = null
        chrome.onGeolocationPermissionsShowPrompt("https://moon.example", GeolocationPermissions.Callback { _, allow, _ -> allowed = allow })
        assertEquals(false, allowed)
        var files: Array<Uri>? = arrayOf(Uri.EMPTY)
        assertTrue(chrome.onShowFileChooser(web, { files = it }, null))
        assertNull(files)
        desk.notice.value = null
        shadowOf(web).downloadListener.onDownloadStart("https://moon.example/a.apk", "", "", "", 1)
        assertNotNull(desk.notice.value)
        assertNull(shadowOf(activity.get()).nextStartedActivity)
    }

    @Test fun aBadCertificateStopsAndIsNeverAccepted() {
        val handler = Shadow.newInstanceOf(SslErrorHandler::class.java)
        web.webViewClient.onReceivedSslError(web, handler, SslError(SslError.SSL_UNTRUSTED, SslCertificate("a", "b", "c", "d"), "https://moon.example/"))
        assertTrue(shadowOf(handler).wasCancelCalled() && !shadowOf(handler).wasProceedCalled())
        assertTrue(stops.single().contains("인증서"))
    }

    @Test fun aLookKeepsItsNumberUntilTheScreenChanges() {
        var items = arrayOf(AnsweringWebView.item("HEADING", "멤버십"), AnsweringWebView.item("BUTTON", "해지하기"))
        AnsweringWebView.answer = { if (it == "(\"state\")") AnsweringWebView.CALM else AnsweringWebView.page(*items) }
        go("https://my.moon.example/plan?token=secret#top")
        val first = done { driver.look() }
        assertEquals("물음표 뒤는 넘기지 않는다", "https://my.moon.example/plan", first.url)
        assertEquals("멤버십", first.title)
        assertEquals(listOf(PageItem(1, PageRole.HEADING, "멤버십"), PageItem(2, PageRole.BUTTON, "해지하기")), first.items)
        assertEquals(first.version, done { driver.look() }.version)
        items = arrayOf(AnsweringWebView.item("HEADING", "해지 완료"))
        assertNotEquals(first.version, done { driver.look() }.version)
        assertFalse("옛 화면의 번호로는 누를 수 없다", done { driver.press(2, first.version) })
        assertTrue(touches.isEmpty())
    }

    /** 로그인하러 다른 회사로 넘어간 화면이 그 예다. */
    @Test fun nothingIsReadOrPressedOutsideTheSite() {
        AnsweringWebView.answer = { if (it == "(\"state\")") AnsweringWebView.CALM else AnsweringWebView.page(AnsweringWebView.item("TEXT", "비밀 글")) }
        for (url in listOf("https://login.other.example/", "https://moon.example.evil.test/", "https://notmoon.example/")) {
            go(url)
            AnsweringWebView.calls.clear()
            val page = done { driver.look() }
            assertEquals(url, page.url)
            assertTrue(url, page.items.isEmpty() && page.title.isEmpty())
            assertFalse(done { driver.press(1, page.version) } || done { driver.scroll(true) })
            assertTrue("그 화면에서는 코드를 돌리지도 않는다", AnsweringWebView.calls.isEmpty())
            assertEquals(Uri.parse(url).host, driver.host.value)
        }
    }

    /** 보는 사이에 로그인 화면으로 넘어가면 어느 쪽의 글인지 알 수 없다. */
    @Test fun aPageThatChangesWhileBeingReadIsThrownAway() {
        AnsweringWebView.answer = {
            if (it == "(\"state\")") AnsweringWebView.CALM
            else AnsweringWebView.page(AnsweringWebView.item("TEXT", "비밀 글")).also { web.loadUrl("https://login.other.example/") }
        }
        val page = done { driver.look() }
        assertEquals("https://login.other.example/", page.url)
        assertTrue(page.items.isEmpty())
    }

    /** 페이지가 오류를 내게 해서 제 코드와 같은 공간으로 끌어내지 못한다. */
    @Config(shadows = [AnsweringWebView::class, ApartFeature::class, ApartCompat::class], instrumentedPackages = ["androidx.webkit"])
    @Test fun theSeparateWorldIsNeverSwappedForThePagesOwn() {
        fun arrive(space: Space, main: Boolean = true) = ApartCompat.listener.onPostMessage(web, WebMessageCompat(""), Uri.parse(SITE.start), main, space)
        assertEquals(setOf("https://moon.example", "https://*.moon.example"), ApartCompat.rules)
        assertTrue("공간이 오기 전에는 보지 않는다", done { driver.look() }.items.isEmpty())
        val inner = Space()
        arrive(inner, main = false)
        val first = Space()
        arrive(first)
        assertEquals("글", done { driver.look() }.items.single().text)
        first.error = JavaScriptExecutionException.ERROR_GENERIC
        assertTrue(done { driver.look() }.items.isEmpty())
        first.error = null
        assertEquals("한 번 틀려도 같은 공간에서 다시 본다", 1, done { driver.look() }.items.size)
        first.error = JavaScriptExecutionException.ERROR_FRAME_DESTROYED
        assertTrue(done { driver.look() }.items.isEmpty())
        val next = Space()
        arrive(next)
        assertEquals(1, done { driver.look() }.items.size)
        assertTrue(inner.calls.isEmpty() && next.calls.isNotEmpty())
        assertEquals("페이지와 같은 공간에서는 한 번도 돌리지 않는다", emptyList<String>(), AnsweringWebView.calls)
    }

    @Test fun aPressTouchesTheAimedSpotOnceAndClicksOnlyWhenNothingArrived() {
        var hit = "\"click\""
        AnsweringWebView.answer = {
            when {
                it == "(\"state\")" -> AnsweringWebView.CALM
                it.startsWith("(\"look\"") -> AnsweringWebView.page(AnsweringWebView.item("BUTTON", "해지하기"))
                it.startsWith("(\"aim\"") -> """{"x":0.5,"y":0.25}"""
                it.startsWith("(\"hit\"") -> hit
                it.startsWith("(\"click\"") -> "true"
                else -> "null"
            }
        }
        val version = done { driver.look() }.version
        assertTrue(done { driver.press(1, version) })
        assertEquals(listOf(Triple(MotionEvent.ACTION_DOWN, 200f, 100f), Triple(MotionEvent.ACTION_UP, 200f, 100f)), touches)
        assertEquals("비서가 누른 것을 사용자의 손으로 보지 않는다", Turn.Agent, desk.turn.value)
        fun clicked() = AnsweringWebView.calls.any { it.startsWith("(\"click\"") }
        assertFalse(clicked())
        hit = "\"touch\""
        assertTrue(done { driver.press(1, version) })
        assertFalse("닿았으면 다시 누르지 않는다", clicked())
        hit = "\"other\""
        assertFalse(done { driver.press(1, version) })
        hit = "null"
        assertTrue("눌러서 다른 페이지로 넘어갔다", done { driver.press(1, version) })
        assertFalse(clicked())
        fun late() = AnsweringWebView.calls.any { it.startsWith("(\"late\"") }
        assertFalse(late())
        hit = "\"none\""
        assertTrue(done { driver.press(1, version) })
        assertTrue("뒤늦게 온 터치를 막아 둔다", clicked() && late())
    }

    /** 대고 떼는 것은 한 번에 끝나 그사이에 끼어들 수 없다. 겨누는 동안이나 닿기를 기다리는 동안 사용자가 화면을 만지면 더 누르지 않는다. */
    @Test fun aHandDuringThePressStopsIt() {
        var aiming = {}
        AnsweringWebView.answer = {
            when {
                it == "(\"state\")" -> AnsweringWebView.CALM
                it.startsWith("(\"look\"") -> AnsweringWebView.page(AnsweringWebView.item("BUTTON", "해지하기"))
                it.startsWith("(\"aim\"") -> """{"x":0.5,"y":0.25}""".also { aiming() }
                it.startsWith("(\"click\"") -> "true"
                else -> "\"none\""
            }
        }
        val version = done { driver.look() }.version
        val press = start { driver.press(1, version) }
        touch(frame, MotionEvent.ACTION_DOWN)
        pass(3_000)
        assertEquals("사용자의 첫 손짓은 페이지에 닿지 않는다", listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP), touches.map { it.first })
        assertFalse(press.getCompleted())
        assertFalse("넘겨받은 뒤에는 대신 누르지 않는다", AnsweringWebView.calls.any { it.startsWith("(\"click\"") })
        assertTrue("이미 보낸 터치가 뒤늦게 눌리지 않게 막는다", AnsweringWebView.calls.any { it.startsWith("(\"late\"") })

        desk.reply(true)
        val again = done { driver.look() }.version
        touches.clear()
        aiming = { desk.take() }
        assertFalse(done { driver.press(1, again) })
        assertTrue(touches.isEmpty())
    }

    @Test fun aHandOnTheScreenTakesOverAndTheAgentWaits() {
        var state = AnsweringWebView.CALM
        AnsweringWebView.answer = { if (it == "(\"state\")") state else AnsweringWebView.page() }
        val version = done { driver.look() }.version
        state = AnsweringWebView.CALM.replace("false", "true")
        val look = start { driver.look() }
        pass(300)
        touch(frame, MotionEvent.ACTION_DOWN)
        touch(frame, MotionEvent.ACTION_UP)
        assertEquals(BrowserDesk.TAKEN, desk.turn.value)
        assertTrue("넘겨받은 첫 손짓은 페이지에 닿지 않는다", touches.isEmpty())
        AnsweringWebView.calls.clear()
        pass(60_000)
        assertFalse(look.isCompleted)
        assertTrue("사용자가 하는 동안 화면을 보지 않는다", AnsweringWebView.calls.isEmpty())
        touch(frame, MotionEvent.ACTION_DOWN)
        assertEquals("그다음부터는 사용자의 손이 닿는다", 1, touches.size)
        val press = start { driver.press(1, version) }
        state = AnsweringWebView.CALM
        desk.reply(true)
        pass(3_000)
        assertTrue(look.isCompleted)
        assertFalse("사용자가 만진 뒤에는 다시 보기 전까지 누르지 않는다", press.getCompleted())
    }

    @Test fun aSiteDialogIsAnsweredByTheUserAndARefusalStopsTheAgent() {
        val chrome = shadowOf(web).webChromeClient
        val answers = mutableListOf<Boolean>()
        // 공개되지 않은 생성자라 직접 부른다.
        val receiver = Class.forName("android.webkit.JsResult\$ResultReceiver")
        fun result() = JsResult::class.java.getConstructor(receiver).newInstance(Proxy.newProxyInstance(javaClass.classLoader, arrayOf(receiver)) { _, _, _ -> answers += true; null })
        assertTrue(chrome.onJsConfirm(web, SITE.start, "정말 해지할까요?", result()))
        assertEquals("정말 해지할까요?", desk.question.value!!.text)
        assertTrue(answers.isEmpty())
        desk.answer(true)
        assertEquals(listOf(true), answers)
        assertEquals(Turn.Agent, desk.turn.value)
        val refused = result()
        chrome.onJsConfirm(web, SITE.start, "정말 해지할까요?", refused)
        assertFalse(shadowOf(refused).wasCancelled())
        desk.answer(false)
        assertTrue(shadowOf(refused).wasCancelled())
        assertEquals(BrowserDesk.TAKEN, desk.turn.value)
    }

    @Test fun losingTheConnectionHandsTheScreenOverAndResumingLoadsItAgain() {
        AnsweringWebView.answer = { if (it == "(\"state\")") AnsweringWebView.CALM else AnsweringWebView.page() }
        web.webViewClient.onReceivedError(web, request("https://moon.example/a.png", main = false), null)
        assertEquals("그림 하나를 못 받은 것은 멈출 일이 아니다", Turn.Agent, desk.turn.value)
        web.webViewClient.onReceivedError(web, request(SITE.start), null)
        assertEquals(BrowserDesk.OFFLINE, desk.turn.value)
        val look = start { driver.look() }
        desk.reply(true)
        pass(500)
        assertEquals(1, shadowOf(web).reloadInvocations)
        loaded()
        pass(3_000)
        assertTrue(look.isCompleted)
    }

    @Test fun closingErasesEveryTraceAndSoDoesTheNextStart() {
        CookieManager.getInstance().setCookie("https://moon.example", "moon=in")
        assertTrue(CookieManager.getInstance().hasCookies())
        AnsweringWebView.leaving = { CookieManager.getInstance().setCookie("https://moon.example", "late=1") }
        driver.close()
        driver.close()
        assertFalse(CookieManager.getInstance().hasCookies())
        shadowOf(web).run { assertTrue(wasClearCacheCalled() && didClearCacheIncludeDiskFiles() && wasClearHistoryCalled() && wasClearFormDataCalled() && wasDestroyCalled()) }
        assertNull(done { driver.back().takeIf { it } })

        // 앱이 해지하다가 꺼지면 이 파일들이 남는다.
        val left = listOf(File(context.dataDir, "app_webview/Default/Cookies"), File(context.cacheDir, "WebView/Default/HTTP Cache/a"))
        left.forEach { it.parentFile!!.mkdirs(); it.writeText("moon=in") }
        val mine = File(context.noBackupFilesDir, "follow-ups.v1").apply { writeText("기록") }
        wipeBrowser(context)
        assertTrue(left.none { it.exists() } && !File(context.dataDir, "app_webview").exists())
        assertTrue(mine.delete())
    }
}
