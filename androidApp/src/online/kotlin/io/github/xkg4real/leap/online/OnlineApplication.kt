package io.github.xkg4real.leap.online

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.core.content.edit
import io.github.xkg4real.leap.BuildConfig
import io.github.xkg4real.leap.gate.AiGate
import io.github.xkg4real.leap.outside.DailyReview
import io.github.xkg4real.leap.outside.LoggedRouter
import io.github.xkg4real.leap.outside.OutsideAi
import io.github.xkg4real.leap.outside.SecretarySetup
import io.github.xkg4real.leap.outside.SentLog
import io.github.xkg4real.leap.outside.SetupLinks
import io.github.xkg4real.leap.secretary.EarlyReview
import io.github.xkg4real.leap.secretary.KeptConsent
import io.github.xkg4real.leap.secretary.KeptReview
import io.github.xkg4real.leap.secretary.Passes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.util.UUID

/** LEAP 서버로 나가는 길. [companies]는 서버가 쓰는 AI 회사 모두이고, [warmUp]은 정상 앱 확인을 미리 준비한다. */
internal class Way(val companies: String, val gate: AiGate, val warmUp: () -> Unit)

/** 정식 앱. 회사 키 서버로 문장 하나를 맡기고, 동의한 사람은 비서를 쓴다. 서버 주소를 넣고 빌드하지 않으면 두 기능이 모두 없는 앱과 똑같이 동작한다. */
internal open class OnlineApplication : Application(), OutsideAi {
    private val main = MainScope()
    private val calls = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** 시험이 이 컴퓨터의 서버로 바꿔 끼운다. */
    protected open fun way(): Way? {
        if (BuildConfig.LEAP_SERVER.isEmpty()) return null
        val play = PlayAttest(this, BuildConfig.LEAP_CLOUD_PROJECT)
        return Way(BuildConfig.LEAP_PROVIDER, AiGate(BuildConfig.LEAP_SERVER, vendors(BuildConfig.LEAP_PROVIDER), { installId(this) }, play::token, { since(this) }, { keepSince(this, it) }), play::prepare)
    }
    private val way by lazy(::way)
    override val sent by lazy { SentLog(this) }
    override val router by lazy { way?.let { LoggedRouter(GateRouter(it.companies, calls, it.warmUp, it.gate::route, agreement(this)), sent) } }

    private val kept by lazy { KeptReview(this) }
    val quota by lazy { Quota(this) }
    val desk by lazy {
        way?.let { way ->
            val terms = GateTerms(way.companies)
            val passes = Passes()
            // 회사가 바뀐 앱으로 바꿔 설치했을 때도 다시 묻도록, 언제나 지금 보여 주는 글과 견준다.
            SecretaryDesk(terms, way.companies, KeptConsent(this) { terms.text }, kept, passes, { calls.launch { runCatching(way.warmUp).getOrDefault(Unit) } }) { share, pass ->
                GateSecretary(GateLine(way.gate, calls, way.companies, sent, quota, passes, pass), share, SystemClock::elapsedRealtime)
            }
        }
    }
    private val review by lazy { EarlyReview(kept, main, GONE, spent = { quota.looked || quota.month }) { secretary } }
    override val secretary get() = desk?.secretary
    override val lapsed get() = desk?.lapsed == true
    override val daily: DailyReview? get() = if (desk?.agreed?.daily == true) review else null
    override val setup by lazy {
        desk?.let { desk ->
            object : SecretarySetup {
                override val notices get() = desk.terms.notices
                @Composable override fun Screen(links: SetupLinks) = SecretaryScreen(desk, links)
            }
        }
    }
    override fun erase() { desk?.erase() }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            // 알림을 받느라 앱이 켜졌을 때는 비서를 준비하지 않는다.
            override fun onActivityCreated(activity: Activity, state: Bundle?) { main.launch { desk?.restore() } }
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private companion object { const val GONE = "비서가 꺼져 있어요. 내 정보의 ‘비서’에서 다시 켜 주세요." }
}

/** 동의 글에 적힌 회사를 서버가 아는 이름으로 바꾼다. "OpenAI, Anthropic"이면 openai와 anthropic이다. 서버는 이 회사만 부른다. */
internal fun vendors(provider: String) = provider.split(", ").map(String::lowercase)

/** 저장하지 못하면 다음에 다시 묻는다. */
@SuppressLint("UseKtx")
internal fun agreement(context: Context): Agreement {
    val saved = context.getSharedPreferences("outside", Context.MODE_PRIVATE)
    return Agreement({ saved.getString("agreed", null) }, { saved.edit().putString("agreed", it).commit() })
}

/** 처음 보낼 때 만드는 무작위 번호. 기기나 계정에서 얻지 않으며 앱을 지우면 사라진다. */
@SuppressLint("UseKtx") // KTX의 edit는 저장에 실패했는지 알려 주지 않는다.
@Synchronized
internal fun installId(context: Context): String {
    val saved = context.getSharedPreferences("outside", Context.MODE_PRIVATE)
    return saved.getString("install", null) ?: UUID.randomUUID().toString().also {
        check(saved.edit().putString("install", it).commit())
    }
}

/**
 * 처음 쓴 날을 서버가 서명해 맡긴 글. 서버는 저장하지 않고 세션을 열 때 돌려받는다.
 * 설치 번호에 묶여 있어 같은 파일에 두고 함께 지워진다. 없거나 저장하지 못하면 서버가 오늘 처음 온 설치로 볼 뿐이다.
 */
internal fun since(context: Context): String? = context.getSharedPreferences("outside", Context.MODE_PRIVATE).getString("since", null)
internal fun keepSince(context: Context, text: String) = context.getSharedPreferences("outside", Context.MODE_PRIVATE).edit { putString("since", text) }
