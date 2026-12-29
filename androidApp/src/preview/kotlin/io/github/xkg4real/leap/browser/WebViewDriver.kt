package io.github.xkg4real.leap.browser

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.MutableContextWrapper
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.SafeBrowsingResponse
import android.webkit.SslErrorHandler
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import androidx.core.net.toUri
import androidx.webkit.JavaScriptExecutionException
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebStorageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import androidx.webkit.WebViewFeature.isFeatureSupported
import androidx.webkit.WebViewOutcomeReceiver
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.browse.PageDriver
import io.github.xkg4real.leap.browse.PageItem
import io.github.xkg4real.leap.browse.PageRole
import io.github.xkg4real.leap.browse.PageView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener
import java.io.File
import kotlin.coroutines.resume

/** 화면을 읽는 코드를 페이지가 손댈 수 없는 자리에서 돌릴 수 있는지. */
internal fun readsApart() = isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)

/**
 * 이 앱에서 웹페이지를 여는 유일한 파일. 다른 파일이 android.webkit을 쓰면 NetworkGuardTest가 실패한다.
 * https만 열고 파일, 위치, 카메라, 내려받기와 다른 앱으로 나가는 길을 막는다. 페이지가 부를 수 있는 앱의 함수는 만들지 않는다.
 * [stop]은 이어 갈 수 없을 때 까닭과 함께 부른다.
 */
@SuppressLint("SetJavaScriptEnabled")
internal class WebViewDriver(
    activity: Activity, private val site: CancelSite, private val desk: BrowserDesk, private val script: String, private val stop: (String) -> Unit,
) : PageDriver {
    /** 화면을 돌리면 Activity가 새로 만들어진다. 페이지와 로그인을 잃지 않게 품고 있는 화면만 바꾼다. */
    private val around = MutableContextWrapper(activity)
    private val web = WebView(around)
    private val cookies: CookieManager
    private val storage: WebStorage
    private val frame = Frame(around)
    val host = MutableStateFlow(site.start.toUri().host.orEmpty())
    val loading = MutableStateFlow(true)

    /** 페이지의 코드와 분리된 공간. 기기의 웹 엔진이 지원하면 페이지가 열릴 때마다 온다. */
    private var apart: JavaScriptReplyProxy? = null
    private var parted = false
    private var version = 0
    private var looks = 0
    private var last = ""
    /** 마지막으로 페이지를 움직인 때와 페이지가 무엇인가를 받으려 한 때. */
    private var moved = 0L
    private var asked = 0L
    private var failed = false
    private var closed = false

    init {
        // 로그인한 흔적이 다른 해지와 섞이지 않게 할 때마다 새 자리를 쓴다. 프로필은 웹페이지를 열기 전에만 바꿀 수 있다.
        if (isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            WebViewCompat.setProfile(web, "cancel-${SystemClock.elapsedRealtimeNanos()}")
            val profile = WebViewCompat.getProfile(web)
            cookies = profile.cookieManager
            storage = profile.webStorage
        } else {
            cookies = CookieManager.getInstance()
            storage = WebStorage.getInstance()
        }
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            safeBrowsingEnabled = true
            setGeolocationEnabled(false)
            // 새 창은 같은 화면에서 열린다.
            setSupportMultipleWindows(false)
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
        }
        web.webViewClient = Pages()
        web.webChromeClient = Asks()
        web.setDownloadListener { _, _, _, _, _ -> desk.notice.value = "파일은 내려받지 않아요." }
        if (isFeatureSupported(WebViewFeature.JS_INJECTION_IN_FRAME_AND_WORLD)) {
            parted = true
            val world = WebViewCompat.getExecutionWorld(web, "leap")
            val rules = setOf("https://${site.domain}", "https://*.${site.domain}")
            WebViewCompat.addWebMessageListener(web, "leap", rules, world) { _, _, _, isMain, proxy -> if (isMain) apart = proxy }
            WebViewCompat.addJavaScriptOnEvent(web, "leap.postMessage('')", WebViewCompat.INJECTION_EVENT_DOCUMENT_START, rules, world)
        }
        frame.addView(web, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web.loadUrl(site.start)
    }

    // ---- 비서가 쓰는 길

    override suspend fun look(): PageView = onMain {
        var url: String
        var copy: JSONObject?
        var tries = 0
        while (true) {
            settle()
            url = address()
            copy = if (within()) run("look", ++looks) as? JSONObject else null
            // 보는 사이에 다른 페이지로 넘어갔으면 어느 쪽의 글인지 알 수 없다.
            val slipped = address() != url
            if (slipped) copy = null
            if (desk.untilMine() || ((slipped || copy == null && within()) && ++tries < 3)) continue
            break
        }
        // 확인한 사이트 밖의 화면은 글을 넘기지 않는다.
        val items = copy?.getJSONArray("items")?.let { list ->
            List(list.length()) { at ->
                val item = list.getJSONObject(at)
                PageItem(at + 1, PageRole.valueOf(item.getString("role")), item.getString("text"), item.getBoolean("enabled"), if (item.isNull("checked")) null else item.getBoolean("checked"))
            }
        }.orEmpty()
        val now = "$url $copy"
        if (now != last) version++
        last = now
        PageView(url, copy?.getString("title").orEmpty(), items, copy?.getBoolean("more") == true, version)
    }

    override suspend fun press(ref: Int, version: Int): Boolean = onMain {
        if (desk.untilMine() || version != this.version || !within()) return@onMain false
        val number = looks
        val spot = run("aim", number, ref) as? JSONObject ?: return@onMain false
        moved = now()
        if (spot.optBoolean("done")) return@onMain true
        // 기다리는 사이에 사용자가 화면을 넘겨받았을 수 있다.
        if (desk.turn.value != Turn.Agent) return@onMain false.also { run("disarm") }
        if (!tap((spot.getDouble("x") * web.width).toFloat(), (spot.getDouble("y") * web.width).toFloat())) return@onMain false.also { run("disarm") }
        var hit = "none"
        for (i in 1..8) {
            delay(100)
            // 답이 없으면 페이지가 넘어가고 있거나 사이트가 확인 창을 띄운 것이다. 둘 다 눌린 것이다.
            hit = run("hit", number) as? String ?: "gone"
            if (hit != "none" && hit != "touch") break
        }
        run("disarm")
        moved = now()
        when (hit) {
            "other" -> false
            // 터치가 페이지에 아예 닿지 않은 때만 이 길을 쓴다. 닿았는데 또 누르면 두 번 눌린다.
            "none" -> desk.turn.value == Turn.Agent && run("click", number, ref) == true
            else -> true
        }
    }

    override suspend fun scroll(down: Boolean): Boolean = onMain {
        if (desk.untilMine() || !within()) return@onMain false
        (run("scroll", down) == true).also { moved = now() }
    }

    override suspend fun back(): Boolean = onMain {
        val pages = web.copyBackForwardList()
        val before = pages.currentIndex - 1
        if (desk.untilMine() || before < 0 || pages.getItemAtIndex(before).url?.toUri()?.host?.isUnder(site.domain) != true) return@onMain false
        moved = now()
        web.goBack()
        true
    }

    private suspend fun <T> onMain(work: suspend () -> T): T = withContext(Dispatchers.Main.immediate) { work() }
    private fun now() = SystemClock.uptimeMillis()

    /** 비서가 움직여도 되는 사이트인지. */
    private fun within() = web.url?.toUri()?.let { it.scheme == "https" && it.host?.isUnder(site.domain) == true } == true

    /** 물음표 뒤에는 로그인 번호나 이메일이 들 수 있어 비서에게 주지 않는다. */
    private fun address() = web.url.orEmpty().substringBefore('#').substringBefore('?')

    /** 페이지가 가라앉을 때까지 기다린다. 글이 바뀌지 않고 받는 것도 없으면 가라앉은 것이다. 계속 움직이는 페이지는 다 받은 뒤 [SOON]까지만 기다린다. */
    private suspend fun settle() {
        var since = now()
        var ready: Long? = null
        while (true) {
            if (desk.untilMine()) {
                since = now()
                ready = null
            }
            if (failed) {
                failed = false
                loading.value = true
                web.reload()
            }
            if (now() - since > LONG) return
            if (now() - moved >= BREATH && !loading.value) {
                if (!within()) return
                val state = run("state") as? JSONObject
                if (state?.getBoolean("ready") == true) {
                    val loaded = ready ?: now().also { ready = it }
                    val calm = !state.getBoolean("busy") && state.getDouble("quiet") >= QUIET && now() - asked >= QUIET
                    if (calm || now() - loaded > SOON) return
                }
            }
            delay(TICK)
        }
    }

    /** 페이지에서 [script]의 일 하나를 시킨다. 페이지가 넘어갔거나 답할 수 없으면 null이다. */
    @SuppressLint("RequiresFeature") // [apart]는 [parted]일 때만 생긴다.
    private suspend fun run(vararg call: Any): Any? {
        if (closed) return null
        val code = script + call.joinToString(",", "(", ")") { if (it is String) JSONObject.quote(it) else it.toString() }
        val answer = withTimeoutOrNull(REPLY) {
            suspendCancellableCoroutine<String?> { waiting ->
                val space = apart
                // 분리된 공간을 쓸 수 있는데 아직 없거나 오류가 났다고 페이지와 같은 공간에서 돌리면, 페이지가 일부러 그렇게 만들어 답을 지어낼 수 있다.
                if (space == null) if (parted) waiting.resume(null) else web.evaluateJavascript(code) { if (waiting.isActive) waiting.resume(it) }
                else space.executeJavaScript(code, object : WebViewOutcomeReceiver<String, JavaScriptExecutionException> {
                    override fun onResult(result: String) { if (waiting.isActive) waiting.resume(result) }
                    override fun onError(error: JavaScriptExecutionException) {
                        if (error.errorType == JavaScriptExecutionException.ERROR_FRAME_DESTROYED && apart == space) apart = null
                        if (waiting.isActive) waiting.resume(null)
                    }
                })
            }
        } ?: return null
        return JSONTokener(answer).nextValue().takeIf { it != JSONObject.NULL }
    }

    /** 앱이 자기 화면에 보내는 터치. [Frame]을 거치지 않으므로 사용자의 손과 섞이지 않는다. 그사이 사용자가 넘겨받으면 떼지 않고 거두며 false다. */
    private suspend fun tap(x: Float, y: Float): Boolean {
        val down = now()
        val finger = arrayOf(MotionEvent.PointerProperties().apply { toolType = MotionEvent.TOOL_TYPE_FINGER })
        val spot = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 1f; size = 1f })
        fun touch(action: Int) {
            val event = MotionEvent.obtain(down, now(), action, 1, finger, spot, 0, 0, 1f, 1f, 0, 0, InputDevice.SOURCE_TOUCHSCREEN, 0)
            web.dispatchTouchEvent(event)
            event.recycle()
        }
        touch(MotionEvent.ACTION_DOWN)
        var end = MotionEvent.ACTION_CANCEL
        try {
            delay(60)
            if (desk.turn.value == Turn.Agent) end = MotionEvent.ACTION_UP
        } finally {
            touch(end)
        }
        return end == MotionEvent.ACTION_UP
    }

    // ---- 사용자가 쓰는 길

    /** 비서가 움직이는 동안 손이 닿으면 화면을 넘겨받는다. 그 첫 손짓은 페이지에 보내지 않아, 움직이던 화면에서 엉뚱한 단추가 눌리지 않는다. */
    private inner class Frame(context: Context) : FrameLayout(context) {
        private var taking = false
        override fun dispatchTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) taking = desk.take()
            return taking || super.dispatchTouchEvent(event)
        }
    }

    /** 비서가 움직이는 동안에는 글자판이 올라오거나 화면 읽기가 바뀌는 페이지를 따라가지 않게 한다. */
    fun heldByUser(held: Boolean) {
        frame.descendantFocusability = if (held) ViewGroup.FOCUS_BEFORE_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
        web.importantForAccessibility = if (held) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (!held) web.clearFocus()
    }

    /** 화면에 붙일 것. 다른 곳에 붙어 있었으면 떼어서 준다. */
    fun place(activity: Activity): View {
        around.baseContext = activity
        (frame.parent as? ViewGroup)?.removeView(frame)
        return frame
    }

    fun detach() { around.baseContext = around.applicationContext }

    fun goBack(): Boolean = web.canGoBack().also { if (it) web.goBack() }

    /** 로그인한 흔적을 지운다. 쓰던 프로필의 빈 폴더는 앱이 켜져 있는 동안 지울 수 없어 다음에 켤 때 [wipeBrowser]가 지운다. */
    fun close() {
        if (closed) return
        closed = true
        web.stopLoading()
        web.clearCache(true)
        web.clearHistory()
        web.clearFormData()
        (frame.parent as? ViewGroup)?.removeView(frame)
        frame.removeAllViews()
        // 페이지의 코드가 멈춘 뒤에 지운다. 먼저 지우면 그사이 로그인한 흔적을 다시 적을 수 있다.
        web.destroy()
        cookies.removeAllCookies(null)
        cookies.flush()
        storage.deleteAllData()
        if (isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) WebStorageCompat.deleteBrowsingData(storage) {}
    }

    // ---- 막는 것

    private inner class Pages : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val url = request.url
            when (url.scheme?.lowercase()) {
                "https" -> {
                    if (!request.isForMainFrame || url.host != "accounts.google.com") return false
                    desk.notice.value = "구글 로그인은 앱 안의 브라우저에서 할 수 없어요. 다른 방법으로 로그인하거나, 닫고 해지 화면을 열어 주세요."
                }
                "about", "blob", "data" -> return request.isForMainFrame
                "http" -> desk.notice.value = "암호화하지 않은 주소라 열지 않았어요."
                "intent", "market" -> askOut(url)
                else -> desk.notice.value = "다른 앱을 여는 링크라 열지 않았어요."
            }
            return true
        }

        override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
            showHost()
            loading.value = true
        }
        override fun onPageFinished(view: WebView, url: String) { loading.value = false }
        /** 페이지를 새로 받지 않고 주소만 바꾸는 사이트가 많다. */
        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) = showHost()
        /** 알려 주는 주소는 아직 열리지 않은 것일 수 있다. 화면에 있는 페이지의 주소를 적는다. */
        private fun showHost() { host.value = web.url?.toUri()?.host.orEmpty() }
        override fun onLoadResource(view: WebView, url: String) { asked = now() }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError?) {
            if (request.isForMainFrame && desk.take(BrowserDesk.OFFLINE)) failed = true
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            stop("사이트의 인증서가 올바르지 않아 멈췄어요.")
        }

        @RequiresApi(27)
        override fun onSafeBrowsingHit(view: WebView, request: WebResourceRequest, threatType: Int, callback: SafeBrowsingResponse) {
            callback.backToSafety(true)
            stop("위험하다고 알려진 사이트라 멈췄어요.")
        }

        // 처리하지 않으면 앱 전체가 꺼진다.
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            stop("브라우저가 갑자기 꺼졌어요. 닫고 다시 열어 주세요.")
            return true
        }
    }

    private inner class Asks : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) { loading.value = newProgress < 100 }
        override fun onPermissionRequest(request: PermissionRequest) = request.deny()
        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) = callback.invoke(origin, false, false)
        override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams?): Boolean {
            callback.onReceiveValue(null)
            desk.notice.value = "휴대폰의 파일은 올리지 않아요."
            return true
        }

        override fun onJsAlert(view: WebView, url: String, message: String, result: JsResult) = show(message, result, no = null)
        override fun onJsConfirm(view: WebView, url: String, message: String, result: JsResult) = show(message, result, no = "취소")
        override fun onJsPrompt(view: WebView, url: String, message: String, default: String?, result: JsPromptResult): Boolean {
            result.cancel()
            return true
        }
        override fun onJsBeforeUnload(view: WebView, url: String, message: String, result: JsResult): Boolean {
            result.confirm()
            return true
        }

        /** 사이트의 확인 창에는 사용자가 답한다. 취소했으면 비서가 이어서 누르지 않게 화면을 넘겨받는다. */
        private fun show(message: String, result: JsResult, no: String?): Boolean {
            val shown = desk.raise(Question("${host.value}의 말", message.take(300), "확인", no) { yes ->
                if (yes) result.confirm() else result.cancel()
                if (!yes) desk.take()
            })
            if (!shown) result.cancel()
            return true
        }
    }

    /** 페이지가 정한 것 가운데 주소와 앱 이름만 쓴다. 앱 안의 화면을 골라 열거나 다른 값을 건네지 못하게 한다. */
    private fun askOut(url: Uri) {
        val wanted = if (url.scheme.equals("market", true)) Intent(Intent.ACTION_VIEW, url) else runCatching { Intent.parseUri(url.toString(), Intent.URI_INTENT_SCHEME) }.getOrNull()
        val link = wanted?.data
        // 이름의 자리에 사이트가 지은 말이 나오지 않게 앱 이름의 모양이 아니면 열지 않는다.
        val name = if (link?.scheme == "market") "앱 스토어" else (wanted?.`package` ?: link?.scheme)?.takeIf(Regex("[A-Za-z][A-Za-z0-9_.+-]*")::matches)
        if (wanted == null || name == null || link?.scheme?.lowercase() in setOf(null, "file", "content", "javascript", "data")) {
            desk.notice.value = "다른 앱을 여는 링크라 열지 않았어요."
            return
        }
        val out = Intent(Intent.ACTION_VIEW, link).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(wanted.`package`)
        desk.raise(Question("다른 앱을 열까요?", "이 사이트가 ‘$name’ 앱을 열려고 해요. 그 앱에서 하는 일은 LEAP이 볼 수 없어요.", "열기", "열지 않기") { yes ->
            if (yes && runCatching { around.baseContext.startActivity(out) }.isFailure) desk.notice.value = "그 앱을 열지 못했어요. 설치돼 있는지 확인해 주세요."
        })
    }

    private companion object {
        /** 움직인 뒤 페이지가 반응하기 시작할 때까지. */
        const val BREATH = 700L
        const val TICK = 150L
        const val QUIET = 500L
        const val SOON = 3_000L
        const val LONG = 12_000L
        const val REPLY = 4_000L
    }
}

/**
 * 브라우저가 남긴 파일을 모두 지운다. 웹 엔진이 켜지기 전에만 부른다. 이 앱에서 웹 엔진을 쓰는 것은 해지뿐이라 통째로 지워도 된다.
 * 앱이 해지하다가 꺼졌으면 로그인한 흔적이 여기에 남아 있다.
 */
internal fun wipeBrowser(app: Context) {
    val data = File(app.dataDir, "app_webview")
    if (!data.exists()) return
    data.deleteRecursively()
    File(app.cacheDir, "WebView").deleteRecursively()
    for (name in listOf("WebViewChromiumPrefs", "AwOriginVisitLoggerPrefs")) app.deleteSharedPreferences(name)
}
