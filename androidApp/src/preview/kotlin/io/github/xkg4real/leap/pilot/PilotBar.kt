package io.github.xkg4real.leap.pilot

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.xkg4real.leap.assistant.ui.PressIcon
import io.github.xkg4real.leap.cancel.CancelMove
import io.github.xkg4real.leap.cancel.CancelRun
import io.github.xkg4real.leap.concept.*

/** 다른 앱 위에서 하고 있는 일을 알리고 멈추게 하는 막대. 접근성 서비스의 창이라 ‘다른 앱 위에 표시’ 권한을 받지 않는다. */
internal class PilotBar(
    private val service: PilotService, private val stop: () -> Unit,
    /** 마지막 버튼을 LEAP이 누르지 않는다. */
    private val mine: () -> Unit, private val yes: () -> Unit,
    private val home: () -> Unit, private val close: () -> Unit,
) : SavedStateRegistryOwner {
    override val lifecycle = LifecycleRegistry(this)
    private val saved = SavedStateRegistryController.create(this).apply { performRestore(null) }
    override val savedStateRegistry get() = saved.savedStateRegistry
    private val windows = service.getSystemService(WindowManager::class.java)
    private var top by mutableStateOf(false)
    private var step by mutableStateOf("")
    var title by mutableStateOf("")
        private set
    var move by mutableStateOf<CancelMove>(CancelMove.Wait)
        private set

    private val view = ComposeView(service).also {
        it.setViewTreeLifecycleOwner(this)
        it.setViewTreeSavedStateRegistryOwner(this)
        it.setContent { ConceptTheme(DisplayMode.saved(service)) { Bar() } }
    }
    // 앞의 앱이 그대로 글자를 받고 눌리도록 포커스를 가져오지 않는다.
    private val place = LayoutParams(width(), LayoutParams.WRAP_CONTENT, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
        gravity = Gravity.BOTTOM
        setTitle("LEAP 해지 도우미")
    }

    init {
        windows.addView(view, place)
        lifecycle.currentState = Lifecycle.State.RESUMED
    }

    fun show(run: CancelRun, move: CancelMove) {
        step = "LEAP · ${run.count}단계 중 ${run.number}단계"
        title = when (move) {
            CancelMove.SignIn -> "로그인해 주세요"
            is CancelMove.Yours -> move.what
            is CancelMove.Ask -> "LEAP이 누를까요?"
            is CancelMove.Stop -> "여기서 멈췄어요"
            else -> run.doing
        }
        this.move = move
    }

    fun place(top: Boolean) {
        this.top = top
        place.gravity = if (top) Gravity.TOP else Gravity.BOTTOM
        fit()
    }

    /** 가로 화면에서는 옆이 비어 앞의 앱을 누를 수 있게 폭을 줄인다. */
    fun fit() {
        place.width = width()
        windows.updateViewLayout(view, place)
    }

    private fun width() = service.resources.displayMetrics.run { minOf(widthPixels, (560 * density).toInt()) }

    fun close() {
        lifecycle.currentState = Lifecycle.State.DESTROYED
        windows.removeViewImmediate(view)
    }

    @Composable
    private fun Bar() {
        val move = move
        val note = when (move) {
            CancelMove.SignIn -> "로그인하면 이어서 할게요. 비밀번호는 읽지 않아요."
            is CancelMove.Yours -> "하고 나면 이어서 할게요."
            is CancelMove.Ask -> "‘${move.label}’ 버튼을 누르면 바로 해지될 수 있어요."
            is CancelMove.Stop -> move.reason
            else -> null
        }
        val shape = RoundedCornerShape(24.dp)
        // 아래에 다른 앱이 비치면 글이 읽히지 않아 유리 대신 카드의 바탕을 채운다.
        Column(Modifier.fillMaxWidth().padding(10.dp).shadow(7.dp, shape).background(paper, shape).border(1.dp, line, shape)
            .heightIn(max = (LocalConfiguration.current.screenHeightDp * .8f).dp).verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Note(if (move is CancelMove.Stop) "LEAP 해지 도우미" else step, Modifier.weight(1f))
                PressIcon({ place(!top) }, Modifier.semantics { contentDescription = if (top) "아래로 옮기기" else "위로 옮기기" }) {
                    Box(Modifier.rotate(if (top) 0f else 180f)) { Symbol("down", 20, muted) }
                }
                if (move !is CancelMove.Ask && move !is CancelMove.Stop) TextAction("멈추기", danger = true, onClick = stop)
            }
            Column(Modifier.fillMaxWidth().padding(end = 12.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
                Text(title, color = ink, style = MaterialTheme.typography.titleMedium.phrased())
                if (note != null) {
                    Gap(2)
                    Hint(note)
                }
            }
            if (move is CancelMove.Ask) Choice("제가 할게요", mine, "누르기", yes)
            if (move is CancelMove.Stop) Choice("닫기", close, "LEAP으로 가기", home)
            Gap(8)
        }
    }

    /** 두 단추의 크기를 같게 둔다. 글자가 크면 위아래로 놓는다. */
    @Composable
    private fun Choice(no: String, onNo: () -> Unit, yes: String, onYes: () -> Unit) {
        Gap(12)
        if (roomy) Row(Modifier.padding(end = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Secondary(no, onClick = onNo) }
            Box(Modifier.weight(1f)) { Primary(yes, onClick = onYes) }
        } else Column(Modifier.padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Primary(yes, onClick = onYes)
            Secondary(no, onClick = onNo)
        }
    }
}
