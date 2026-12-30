package io.github.xkg4real.leap.browser

import android.app.Activity
import android.app.Application
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import io.github.xkg4real.leap.agent.AgentBrain
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.browse.PageDriver
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.outside.CancelBrowser
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SiteRule
import io.github.xkg4real.leap.ownkey.AgentClient
import io.github.xkg4real.leap.ownkey.AgentLine
import io.github.xkg4real.leap.ownkey.OwnKeyConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/** 화면을 보고 해지까지 가는 반복. 공용 코드가 맡고, 이 앱은 브라우저와 묻는 자리만 준다. */
internal typealias Errand = suspend (brain: AgentBrain, page: PageDriver, desk: BrowserDesk, offer: CancelOffer, site: CancelSite) -> BrowseEnd

/** 열려 있는 브라우저 하나. 화면을 돌려도 이어지고, 닫으면 로그인한 흔적까지 사라진다. */
internal class BrowserSession(val offer: CancelOffer, val site: CancelSite, val line: AgentLine, activity: Activity, script: String, scope: CoroutineScope, work: suspend (BrowserSession) -> BrowseEnd) {
    val desk = BrowserDesk()
    val page = WebViewDriver(activity, site, desk, script, ::halt)
    private val job = scope.launch {
        // 연결이나 동의가 바뀌면 보내던 일만 끊긴다. 그것을 사용자가 멈춘 것과 나누어 알린다.
        val end = try {
            supervisorScope { async { work(this@BrowserSession) }.await() }
        } catch (_: CancellationException) {
            currentCoroutineContext().ensureActive()
            BrowseEnd.Stopped(CHANGED)
        } catch (_: Exception) {
            // 사이트가 이상한 답을 하게 만들어도 앱이 꺼지지 않는다.
            BrowseEnd.Stopped("비서가 이 화면을 읽지 못해 멈췄어요.")
        }
        desk.over(end)
    }

    /** 비서를 끊는다. 화면은 그대로 두어 사용자가 이어서 할 수 있다. */
    fun halt(reason: String) {
        job.cancel()
        desk.over(BrowseEnd.Stopped(reason))
    }

    fun close() {
        halt("브라우저를 닫았어요.")
        page.close()
    }

    companion object { const val CHANGED = "AI 연결이나 동의가 바뀌어 비서가 멈췄어요." }
}

/** 해지 전용 브라우저. 비서가 연결돼 있고 따로 동의한 동안에만, 약관을 확인한 사이트에서만 연다. */
internal class LeapBrowser(
    private val app: Application, private val connection: OwnKeyConnection, private val sent: SentLog, private val scope: CoroutineScope, private val errand: () -> Errand,
) : CancelBrowser {
    private val sites by lazy { SiteList(asset("cancel_allowed.bin"), asset("cancel_banned.bin")) }
    private val script by lazy { app.assets.open("cancel_page.js").bufferedReader().use { it.readText() }.trimEnd() }
    private val kept = KeptBrowserConsent(app)
    var agreed by mutableStateOf<BrowserConsent?>(null)
        private set
    private var session: BrowserSession? = null

    /** 목록이 없는 빌드에서는 사람이 확인한 곳만 쓴다. */
    private fun asset(name: String) = try { app.assets.open(name).use { it.readBytes() } } catch (_: FileNotFoundException) { ByteArray(0) }

    /** 비서 동의를 먼저 읽은 뒤에 부른다. 비서 동의가 없으면 이 동의도 없는 것이고, 못 읽은 동의도 없는 동의다. */
    suspend fun restore() {
        // 화면이 거듭 만들어지면 비서 동의를 아직 읽는 중일 수 있다. 그때 지우면 멀쩡한 동의가 사라진다.
        if (!connection.ready) return
        if (connection.agreed == null) withdraw() else if (agreed == null) agreed = onDisk { kept.read() }.getOrNull()
    }

    suspend fun agree(): Boolean = withContext(NonCancellable) {
        val company = connection.line?.vendor?.company ?: return@withContext false
        val given = BrowserConsent(company, System.currentTimeMillis())
        onDisk { kept.write(given) }.isSuccess.also { agreed = if (it) given else null }
    }

    /** 비서 동의를 거두거나 연결을 끊을 때도 부른다. 파일을 지우지 못해도 잠근 열쇠는 사라지므로 동의가 되살아나지 않는다. */
    fun forget() {
        agreed = null
        kept.clear()
    }

    suspend fun withdraw() { onDisk(::forget) }

    private suspend fun <T> onDisk(work: () -> T): Result<T> = withContext(NonCancellable + Dispatchers.IO) { runCatching(work) }

    /** 옛 웹 엔진에서는 화면을 읽는 코드가 페이지와 같은 자리에서 돌아, 사이트가 비서에게 보일 것을 꾸밀 수 있다. 그런 휴대폰에서는 맡지 않는다. */
    private val apart by lazy(::readsApart)
    override fun site(offer: CancelOffer) = sites.site(offer)?.takeIf { apart }
    override fun rule(host: String): SiteRule = sites.rule(host)
    override val ready get() = connection.line?.let { it.vendor.company == agreed?.company } == true

    @Composable override fun ConsentScreen(done: () -> Unit) = BrowserConsentScreen(this, connection.line?.vendor?.company, done)

    @Composable override fun BrowserScreen(offer: CancelOffer, site: CancelSite, finished: (BrowseEnd) -> Unit) {
        val activity = LocalActivity.current ?: return
        val finish by rememberUpdatedState(finished)
        val opened = remember(activity) { open(offer, site, activity) }
        if (opened == null) {
            LaunchedEffect(Unit) { finish(BrowseEnd.Stopped("비서를 쓸 수 없어 브라우저를 열지 않았어요.")) }
            return
        }
        DisposableEffect(opened) {
            onDispose { if (activity.isChangingConfigurations) opened.page.detach() else close(opened) }
        }
        // 연결이나 동의가 바뀌면 보내는 중이 아니어도 멈춘다.
        val still = ready && connection.line === opened.line
        LaunchedEffect(still) { if (!still) opened.halt(BrowserSession.CHANGED) }
        BrowserPage(opened, activity) { end ->
            close(opened)
            finish(end)
        }
    }

    /** 화면을 돌린 것이면 열려 있던 것을 그대로 준다. */
    private fun open(offer: CancelOffer, site: CancelSite, activity: Activity): BrowserSession? {
        session?.let { if (it.offer == offer && it.site == site) return it else close(it) }
        val line = connection.line
        val start = site.start.toUri()
        if (!ready || line == null || rule(site.domain) != SiteRule.ALLOWED || start.scheme != "https" || start.host?.isUnder(site.domain) != true) return null
        // 숨긴 글에 덜 속는 모델을 쓴다. 근거는 docs/cancel.md의 ‘다른 에이전트에서 가져온 것’에 있다.
        val brain = AgentClient(if (line.vendor.company == "OpenAI") line.careful() else line, sent, title = "${offer.name} 해지")
        return BrowserSession(offer, site, line, activity, script, scope) { errand()(brain, it.page, it.desk, offer, site) }.also { session = it }
    }

    private fun close(opened: BrowserSession) {
        opened.close()
        if (session === opened) session = null
    }
}
