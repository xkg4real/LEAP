package io.github.xkg4real.leap.pilot

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.core.net.toUri
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.CancelScript
import io.github.xkg4real.leap.cancel.cancelRun
import io.github.xkg4real.leap.outside.CancelPilot
import io.github.xkg4real.leap.outside.PilotState

/** 카드에서 고른 해지 하나를 접근성 서비스에 맡긴다. 동의와 권한이 모두 있을 때만 시작한다. */
internal class Pilot(private val context: Context) : CancelPilot {
    private val kept = context.getSharedPreferences("pilot", Context.MODE_PRIVATE)
    private val component = ComponentName(context, PilotService::class.java)

    /** 지금의 글에 동의했다. 글이 바뀌면 다시 묻는다. */
    var agreed by mutableStateOf(kept.getString(AGREED, null) == PilotTerms.text)
        private set
    /** 사용자가 휴대폰 설정에서 켜서 시스템이 연결한 서비스. */
    private var service by mutableStateOf<PilotService?>(null)
    override var state by mutableStateOf<PilotState?>(null)
        private set
    override val ready get() = agreed && service != null

    init { if (!agreed) appear(false) }

    override fun plan(offer: CancelOffer) = cancelRun(offer, 0)?.takeIf { opening(it.script) != null }?.plan

    override fun start(offer: CancelOffer): Boolean {
        val service = service?.takeIf { agreed && state !is PilotState.Running } ?: return false
        val run = cancelRun(offer, SystemClock.elapsedRealtime()) ?: return false
        val (app, page) = opening(run.script) ?: return false
        if (runCatching { context.startActivity(page) }.isFailure) return false
        state = PilotState.Running(run.doing)
        service.take(run, app)
        return true
    }

    override fun stop() { service?.takeIf { state is PilotState.Running }?.stop("멈추기를 눌러 멈췄어요.") }
    override fun clear() { if (state !is PilotState.Running) state = null }

    /** 동의한 글을 남기고, 그때부터 휴대폰의 접근성 설정에 나타나게 한다. */
    fun agree() {
        kept.edit { putString(AGREED, PilotTerms.text).putLong("at", System.currentTimeMillis()) }
        appear(true)
        agreed = true
    }

    fun withdraw() {
        stop()
        service?.off()
        kept.edit { clear() }
        appear(false)
        agreed = false
    }

    /** 동의한 동안에만 연결을 받는다. */
    fun connected(by: PilotService) = agreed.also { if (it) service = by }

    fun gone(from: PilotService) {
        if (service !== from) return
        service = null
        if (state is PilotState.Running) state = PilotState.Stopped("접근성 권한이 꺼져 멈췄어요.")
    }

    fun report(now: PilotState) { state = now }

    @Composable override fun ConsentScreen(done: () -> Unit) = PilotConsentScreen(this, done)

    private fun appear(on: Boolean) = context.packageManager.setComponentEnabledSetting(component,
        if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)

    /** 이 휴대폰에 있는 앱으로 해지 화면을 여는 길. 다른 앱이 주소를 가로채지 않게 앱을 정해서 연다. */
    private fun opening(script: CancelScript): Pair<String, Intent>? {
        val packages = context.packageManager
        // 기본 브라우저에 로그인해 두었을 때가 많다.
        val usual = packages.resolveActivity(Intent(Intent.ACTION_VIEW, "https://example.com".toUri()), PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
        val app = script.apps.sortedByDescending { it == usual }.find { runCatching { packages.getPackageInfo(it, 0) }.isSuccess } ?: return null
        val page = script.url?.let { Intent(Intent.ACTION_VIEW, it.toUri()).addCategory(Intent.CATEGORY_BROWSABLE).setPackage(app) }
            // 순서는 앱의 첫 화면에서 시작한다.
            ?: packages.getLaunchIntentForPackage(app)?.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK) ?: return null
        return app to page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private companion object { const val AGREED = "agreed" }
}
