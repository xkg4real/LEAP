package io.github.xkg4real.leap.pilot

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import android.view.accessibility.AccessibilityNodeInfo
import io.github.xkg4real.leap.cancel.CancelMove
import io.github.xkg4real.leap.cancel.CancelRun
import io.github.xkg4real.leap.cancel.Screen
import io.github.xkg4real.leap.cancel.ScreenNode
import io.github.xkg4real.leap.cancel.addressBars
import io.github.xkg4real.leap.outside.CancelPilotHost
import io.github.xkg4real.leap.outside.PilotState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val LOOK_MILLIS = 500L
/** 켜 두고 해지를 시작하지 않으면 스스로 끈다. 동의 화면에 같은 시간을 적는다. */
internal const val IDLE_MILLIS = 600_000L
/** 멈춘 까닭을 읽을 시간. */
internal const val READ_MILLIS = 30_000
private const val MOST_NODES = 3_000

/**
 * 카드에서 ‘해지하기’를 눌러 만든 일감 하나를 순서대로 누른다. 일감이 없으면 화면을 보지 않는다.
 * 누르는 방법은 ACTION_CLICK뿐이다. 화면의 글은 판단하는 동안만 메모리에 있고 로그, 파일, 비서, 네트워크 어디에도 넘기지 않는다.
 */
internal class PilotService : AccessibilityService() {
    private val pilot get() = (application as CancelPilotHost).pilot as Pilot
    private val scope = MainScope()
    private var work: Job? = null
    private var bar: PilotBar? = null
    /** 화면이 크면 읽는 데 시간이 걸려 화면을 그리는 곳에서 읽지 않는다. 시험이 바꾼다. */
    internal var reading: CoroutineDispatcher = Dispatchers.Default

    override fun onServiceConnected() {
        if (!pilot.connected(this)) return disableSelf()
        work = scope.launch {
            delay(IDLE_MILLIS)
            off()
        }
    }

    /** 앞 화면의 사본이 낡지 않게 알림을 받기만 한다. 읽는 때는 [go]가 정한다. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit
    override fun onConfigurationChanged(newConfig: Configuration) { bar?.fit() }

    override fun onDestroy() {
        close()
        scope.cancel()
        super.onDestroy()
    }

    /** 일감을 받는다. 한 번에 하나이고, 끝나면 서비스도 꺼지므로 다시 쓸 수 없다. */
    fun take(run: CancelRun, app: String) {
        work?.cancel()
        narrow(app)
        work = scope.launch {
            try {
                go(run)
            } catch (e: CancellationException) {
                throw e
            } catch (_: RuntimeException) {
                // 멈추기를 누를 막대를 띄우지 못했을 때도 여기로 온다. 보이지 않는 채로 누르지 않는다.
                stop("화면을 읽지 못해 멈췄어요.")
            }
        }
    }

    fun stop(reason: String) {
        pilot.report(PilotState.Stopped(reason))
        off()
    }

    fun off() {
        close()
        disableSelf()
    }

    private fun close() {
        work?.cancel()
        bar?.close()
        bar = null
        pilot.gone(this)
    }

    private fun narrow(app: String) = serviceInfo?.let {
        it.packageNames = arrayOf(app)
        serviceInfo = it
    }

    private suspend fun go(run: CancelRun) {
        var allowed = false
        val bar = PilotBar(this, stop = pilot::stop, mine = { stop("마지막 버튼은 직접 누르기로 했어요.") }, yes = { allowed = this.bar?.move is CancelMove.Ask },
            home = { home(); off() }, close = ::off).also { bar = it }
        bar.show(run, CancelMove.Wait)
        val numbers = HashMap<AccessibilityNodeInfo, Int>()
        while (true) {
            delay(LOOK_MILLIS)
            val seen = withContext(reading) { look(run, numbers) }
            val now = SystemClock.elapsedRealtime()
            if (allowed) run.allow(now)
            allowed = false
            val move = run.next(seen.screen, now)
            when (move) {
                is CancelMove.Press -> if (seen.press(move.button)) run.pressed(move.button, seen.screen, now)
                CancelMove.Scroll -> seen.scroll()
                is CancelMove.Done -> {
                    pilot.report(PilotState.Done(move.seen))
                    home()
                    return off()
                }
                is CancelMove.Stop -> {
                    // 여기부터는 화면을 보지도 새 일감을 받지도 않는다. 왜 멈췄는지 읽을 동안만 막대를 남긴다.
                    pilot.report(PilotState.Stopped(move.reason))
                    pilot.gone(this)
                    narrow(packageName)
                    bar.show(run, move)
                    delay(readingTime())
                    return off()
                }
                // 누를지 묻는 버튼을 막대가 가리지 않게 반대쪽에 둔다. 로그인할 때는 아래에 자판이 올라온다.
                is CancelMove.Ask -> if (bar.move != move) bar.place(top = seen.isLow(move.button))
                CancelMove.SignIn -> if (bar.move != move) bar.place(top = true)
                else -> Unit
            }
            // 화면 읽기로 막대를 만지는 동안에는 막대가 앞 화면으로 잡힌다. 그때 글을 바꾸면 손가락 아래의 단추가 사라진다.
            if (move != CancelMove.Wait || seen.screen.app != packageName) bar.show(run, move)
            pilot.report(PilotState.Running(bar.title))
        }
    }

    private fun readingTime(): Long {
        val manager = getSystemService(AccessibilityManager::class.java)
        return (if (Build.VERSION.SDK_INT < 29) READ_MILLIS else manager.getRecommendedTimeoutMillis(READ_MILLIS,
            AccessibilityManager.FLAG_CONTENT_TEXT or AccessibilityManager.FLAG_CONTENT_CONTROLS)).toLong()
    }

    private fun home() {
        packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** [sources]는 사본의 글마다 그 글이 있던 자리다. */
    private inner class Seen(
        val screen: Screen, private val sources: List<AccessibilityNodeInfo> = emptyList(),
        private val taps: Map<Int, AccessibilityNodeInfo> = emptyMap(), private val list: AccessibilityNodeInfo? = null,
    ) {
        /** 읽는 사이에 사라졌거나 글이 바뀌었거나 휴대폰이 받아 주지 않으면 거짓이다. */
        fun press(button: Int) = taps[button]?.let { tap ->
            screen.nodes.zip(sources).all { (copy, node) -> copy.button != button || node.refresh() && node.text?.toString() == copy.text && node.contentDescription?.toString() == copy.description } &&
                tap.refresh() && tap.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        } == true
        fun scroll() { list?.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD) }
        fun isLow(button: Int) = taps[button]?.let { it.bounds().centerY() * 2 > resources.displayMetrics.heightPixels } == true
    }

    /** 앞에 있는 화면의 사본. 순서에 적은 앱과 공식 사이트가 아니면 앱 이름과 주소만 확인하고 글은 읽지 않는다. */
    private fun look(run: CancelRun, numbers: HashMap<AccessibilityNodeInfo, Int>): Seen {
        val root = rootInActiveWindow ?: return Seen(Screen(""))
        // 지난 화면의 글이 남아 있으면 이미 바뀐 단추를 누를 수 있다.
        if (Build.VERSION.SDK_INT >= 33) clearCachedSubtree(root)
        val app = root.packageName?.toString().orEmpty()
        // 웹 페이지가 같은 이름을 붙인 가짜 주소창은 여기서 찾아지지 않는다. 사용자가 고치고 있는 주소는 열린 곳의 주소가 아니다.
        val address = if (run.script.host == null) null else addressBars[app]?.let { root.findAccessibilityNodeInfosByViewId(it).singleOrNull() }
            ?.takeUnless { it.isFocused }?.text?.toString()
        if (!run.reads(app, address)) return Seen(Screen(app, address))

        val nodes = mutableListOf<Pair<AccessibilityNodeInfo, AccessibilityNodeInfo?>>()
        fun walk(node: AccessibilityNodeInfo, above: AccessibilityNodeInfo?) {
            if (nodes.size >= MOST_NODES || node.packageName?.toString() != app) return
            val tap = if (node.isClickable) node else above
            nodes += node to tap
            for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it, tap) }
        }
        walk(root, null)
        // 다 보지 못한 화면에는 비밀번호 칸이나 할인 제안이 남아 있을 수 있다.
        if (nodes.size >= MOST_NODES) return Seen(Screen(app, address))
        // 비밀번호 칸이 하나라도 있으면 다른 글도 읽지 않는다.
        if (nodes.any { (node) -> node.isPassword }) return Seen(Screen(app, address, listOf(ScreenNode(null, password = true))))

        val height = root.bounds().height()
        val taps = mutableMapOf<Int, AccessibilityNodeInfo>()
        val shown = nodes.filter { (node) -> node.isVisibleToUser }
        val copies = shown.mapNotNull { (node, tap) ->
            // 사용자가 적은 글은 판단에 쓰지 않는다.
            if (node.isEditable || node.text == null && node.contentDescription == null && !node.isCheckable) return@mapNotNull null
            val button = tap?.let { numbers.getOrPut(it) { numbers.size }.also { number -> taps[number] = tap } }
            @Suppress("DEPRECATION") val picked = if (node.isCheckable) node.isChecked else null
            ScreenNode(node.text?.toString(), node.contentDescription?.toString(), button, node.isEnabled && tap?.isEnabled != false, picked = picked) to node
        }
        // 사용자가 인증번호를 적고 있으면 그 자리를 움직이지 않는다.
        val typing = shown.any { (node) -> node.isEditable && node.isFocused }
        // 화면의 절반보다 낮은 목록은 옆으로 미는 줄일 때가 많다.
        val list = shown.map { it.first }.lastOrNull { node ->
            node.actionList.any { it.id == AccessibilityNodeInfo.ACTION_SCROLL_FORWARD } && node.bounds().height() * 2 > height
        }
        return Seen(Screen(app, address, copies.map { it.first }, more = list != null && !typing), copies.map { it.second }, taps, list)
    }
}

private fun AccessibilityNodeInfo.bounds() = Rect().also(::getBoundsInScreen)
