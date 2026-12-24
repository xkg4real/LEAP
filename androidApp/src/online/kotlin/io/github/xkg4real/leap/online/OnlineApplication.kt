package io.github.xkg4real.leap.online

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import io.github.xkg4real.leap.BuildConfig
import io.github.xkg4real.leap.gate.AiGate
import io.github.xkg4real.leap.outside.LoggedRouter
import io.github.xkg4real.leap.outside.OutsideAi
import io.github.xkg4real.leap.outside.SentLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.util.UUID

/** 서버 주소를 넣고 빌드하지 않으면 보내기 기능이 없는 앱과 똑같이 동작한다. */
internal class OnlineApplication : Application(), OutsideAi {
    override val sent by lazy { SentLog(this) }
    override val router by lazy {
        if (BuildConfig.LEAP_SERVER.isEmpty()) return@lazy null
        val play = PlayAttest(this, BuildConfig.LEAP_CLOUD_PROJECT)
        val gate = AiGate(BuildConfig.LEAP_SERVER, { installId(this) }, play::token)
        LoggedRouter(GateRouter(BuildConfig.LEAP_PROVIDER, CoroutineScope(SupervisorJob() + Dispatchers.IO), play::prepare, gate::route, agreement(this)), sent)
    }
}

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
