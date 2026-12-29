package io.github.xkg4real.leap.ownkey

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.browse.CancelErrand
import io.github.xkg4real.leap.browse.CancelSite
import io.github.xkg4real.leap.browser.BrowserConsentPanel
import io.github.xkg4real.leap.browser.Errand
import io.github.xkg4real.leap.browser.LeapBrowser
import io.github.xkg4real.leap.browser.wipeBrowser
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.outside.CancelBrowser
import io.github.xkg4real.leap.agent.AgentRunner
import io.github.xkg4real.leap.agent.Secretary
import io.github.xkg4real.leap.outside.CancelPilotHost
import io.github.xkg4real.leap.outside.DailyReview
import io.github.xkg4real.leap.outside.KeyLinks
import io.github.xkg4real.leap.outside.LoggedRouter
import io.github.xkg4real.leap.outside.OwnKeyAi
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.pilot.Pilot
import io.github.xkg4real.leap.secretary.EarlyReview
import io.github.xkg4real.leap.secretary.KeptReview
import io.github.xkg4real.leap.date.LocalDate
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** 키가 없을 때 ‘다시 살펴보기’를 누르면 보이는 말. */
internal const val GONE = "연결이 끊겼어요. 내 정보의 ‘실제 AI 연결’에서 키를 다시 넣어 주세요."

/** 체험판. 본인 API 키를 넣으면 LEAP이 못 알아들었거나 잘못 읽은 말을 실제 AI에 한 문장씩 맡길 수 있다. */
internal class OwnKeyApplication : Application(), OwnKeyAi, CancelPilotHost, CancelBrowser {
    private val scope = MainScope()
    private val spec by lazy { RequestSpec(assets.open("requests.json").bufferedReader().use { it.readText() }) }
    private val real by lazy { VendorClient(spec) }
    /** Tests replace the network and nothing else. It is looked up for every request, so none can slip past. */
    var fake: Https? = null
    val connection: OwnKeyConnection by lazy {
        OwnKeyConnection({ spec.models }, { fake?.let { VendorClient(spec, https = it) } ?: real }, { fake?.let(::AgentPost) ?: AgentPost() },
            KeptKey(this), KeptConsent(this), keptReview, SystemClock::elapsedRealtime, onWithdraw = { browser.forget() }) { LoggedRouter(it, sent) }
    }
    private val keptReview by lazy { KeptReview(this) }
    private val review by lazy { EarlyReview(keptReview, scope, GONE) { secretary } }
    /** 해지 화면을 보고 판단하는 반복. 시험이 바꿔 끼운다. */
    var errand: Errand = { brain, page, desk, offer, site -> CancelErrand(brain, page, desk, offer, site, LocalDate.ofEpochDay(java.time.LocalDate.now().toEpochDay())) { SystemClock.elapsedRealtime() - desk.held }.run() }
    val browser: LeapBrowser by lazy { LeapBrowser(this, connection, sent, scope) { errand } }
    override val secretary: Secretary? by derivedStateOf { connection.line?.let { AgentRunner(AgentClient(it, sent), it.provider, it.share, SystemClock::elapsedRealtime) } }
    override val daily: DailyReview? by derivedStateOf { review.takeIf { connection.agreed?.daily == true } }
    val exam by lazy { Exam(connection, spec.questions, spec.sentences) }
    override val sent by lazy { SentLog(this) }
    override val router get() = connection.router
    override val pilot by lazy { Pilot(this) }

    override fun onCreate() {
        super.onCreate()
        // 해지하다가 앱이 꺼졌으면 로그인한 흔적이 남아 있다. 브라우저를 열기 전에 지운다.
        wipeBrowser(this)
        val main = Handler(Looper.getMainLooper())
        // 결제 알림을 읽는 동안에는 화면이 없어도 앱이 살아 있다. 돌아올 때까지 기다리지 않고 시간이 되면 키를 잊는다.
        val expire = Runnable { connection.expire() }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            // 새 화면이 앞의 화면보다 먼저 시작할 수 있다. 마지막 화면이 가려졌을 때만 떠난 것이다.
            private var shown = 0
            // 알림을 받느라 앱이 켜졌을 때는 보관한 키를 꺼내지 않는다.
            override fun onActivityCreated(activity: Activity, state: Bundle?) { scope.launch { connection.restore(); browser.restore() } }
            override fun onActivityStarted(activity: Activity) {
                shown++
                main.removeCallbacks(expire)
                connection.onReturn()
            }
            override fun onActivityStopped(activity: Activity) {
                if (--shown > 0) return
                connection.onLeave()
                main.postDelayed(expire, OwnKeyConnection.KEEP_MILLIS)
            }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    /** 기록을 모두 지우면 접근성 서비스에 한 동의도 처음으로 돌린다. 켜 둔 것은 앱의 파일이 아니라서 따로 꺼야 한다. */
    override fun eraseKey() = try { connection.erase() } finally { pilot.withdraw() }

    @Composable override fun ConnectScreen(links: KeyLinks) {
        Connect(connection, spec.models, links)
        BrowserConsentPanel(browser)
    }
    @Composable override fun ExamScreen() = ExamPage(exam, connection)

    override fun site(offer: CancelOffer) = browser.site(offer)
    override fun rule(host: String) = browser.rule(host)
    override val ready get() = browser.ready
    @Composable override fun ConsentScreen(done: () -> Unit) = browser.ConsentScreen(done)
    @Composable override fun BrowserScreen(offer: CancelOffer, site: CancelSite, finished: (BrowseEnd) -> Unit) = browser.BrowserScreen(offer, site, finished)
}
