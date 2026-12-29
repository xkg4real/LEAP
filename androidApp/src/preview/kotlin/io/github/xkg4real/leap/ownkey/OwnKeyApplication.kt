package io.github.xkg4real.leap.ownkey

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.Composable
import io.github.xkg4real.leap.outside.KeyLinks
import io.github.xkg4real.leap.outside.LoggedRouter
import io.github.xkg4real.leap.outside.OwnKeyAi
import io.github.xkg4real.leap.outside.SentLog
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/** 체험판. 본인 API 키를 넣으면 LEAP이 못 알아들었거나 잘못 읽은 말을 실제 AI에 한 문장씩 맡길 수 있다. */
internal class OwnKeyApplication : Application(), OwnKeyAi {
    private val spec by lazy { RequestSpec(assets.open("requests.json").bufferedReader().use { it.readText() }) }
    private val real by lazy { VendorClient(spec) }
    /** Tests replace the network and nothing else. It is looked up for every request, so none can slip past. */
    var fake: VendorClient? = null
    val connection by lazy { OwnKeyConnection({ spec.models }, { fake ?: real }, KeptKey(this), SystemClock::elapsedRealtime) { LoggedRouter(it, sent) } }
    val exam by lazy { Exam(connection, spec.questions, spec.sentences) }
    override val sent by lazy { SentLog(this) }
    override val router get() = connection.router

    override fun onCreate() {
        super.onCreate()
        val scope = MainScope()
        val main = Handler(Looper.getMainLooper())
        // 결제 알림을 읽는 동안에는 화면이 없어도 앱이 살아 있다. 돌아올 때까지 기다리지 않고 시간이 되면 키를 잊는다.
        val expire = Runnable { connection.expire() }
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            // 알림을 받느라 앱이 켜졌을 때는 보관한 키를 꺼내지 않는다.
            override fun onActivityCreated(activity: Activity, state: Bundle?) { scope.launch { connection.restore() } }
            override fun onActivityStarted(activity: Activity) {
                main.removeCallbacks(expire)
                connection.onReturn()
            }
            override fun onActivityStopped(activity: Activity) {
                connection.onLeave()
                main.postDelayed(expire, OwnKeyConnection.KEEP_MILLIS)
            }
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    override fun eraseKey() = connection.erase()

    @Composable override fun ConnectScreen(links: KeyLinks) = Connect(connection, spec.models, links)
    @Composable override fun ExamScreen() = ExamPage(exam, connection)
}
