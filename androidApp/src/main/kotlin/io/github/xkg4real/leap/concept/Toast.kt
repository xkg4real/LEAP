package io.github.xkg4real.leap.concept

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.ui.Feel
import io.github.xkg4real.leap.assistant.ui.still
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** 아래에 알릴 말. [done]은 부탁한 것을 저장하거나 마쳤을 때만 참이다. */
internal class Told(override val message: String, val undo: (() -> Unit)?, val done: Boolean) : SnackbarVisuals {
    override val actionLabel = if (undo == null) null else "되돌리기"
    override val withDismissAction = false
    override val duration = SnackbarDuration.Short
}

/** 알림을 보이는 동안. 화면 읽기처럼 시간이 더 필요한 설정이면 휴대폰이 정한 만큼 늘어난다. */
private const val TOAST_MILLIS = 4_000L

/** 아래에서 떠올라 화면 위에 잠깐 떠 있는 알림. 놓을 자리는 부르는 쪽이 정하고, 드나드는 동안에도 자리의 크기는 그대로다. */
@Composable
internal fun Toast(host: SnackbarHostState) {
    val now = host.currentSnackbarData
    val still = LocalContext.current.still
    var last by remember { mutableStateOf<SnackbarData?>(null) }
    val up = remember { Animatable(0f) }
    LaunchedEffect(now) {
        if (now != null) {
            last = now
            // 저장하고 돌아온 화면이 아래에 고정된 단추를 놓은 다음에 그 위로 떠오른다.
            if (still) up.snapTo(1f) else repeat(3) { withFrameNanos {} }
            up.animateTo(1f, Feel.quick())
        } else {
            up.animateTo(0f, Feel.rapid())
            last = null
        }
    }
    val reading = LocalAccessibilityManager.current
    LaunchedEffect(now) {
        if (now == null) return@LaunchedEffect
        delay(reading?.calculateRecommendedTimeoutMillis(TOAST_MILLIS, containsIcons = true, containsText = true,
            containsControls = now.visuals.actionLabel != null) ?: TOAST_MILLIS)
        now.dismiss()
    }
    Box {
        val shown = now ?: last
        if (shown != null) key(shown) { Pill(shown, leaving = now == null, still) { up.value } }
    }
}

/** 알약 하나. 짙은 바탕이라 유리 카드 위에서도 글자가 또렷하다. 아래로 밀면 치워진다. */
@Composable
private fun Pill(data: SnackbarData, leaving: Boolean, still: Boolean, up: () -> Float) {
    val shape = RoundedCornerShape(26.dp)
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var pulled by remember { mutableFloatStateOf(0f) }
    val returning = remember { arrayOfNulls<Job>(1) }
    // 제자리로 돌아가는 중에 다시 잡으면 돌아가기를 그만두고 손가락을 따른다.
    val pulling = rememberDraggableState {
        returning[0]?.cancel()
        pulled = (pulled + it).coerceAtLeast(0f)
    }
    val told = if (leaving) passing else Modifier.testTag("toast").semantics {
        paneTitle = "알림"
        liveRegion = LiveRegionMode.Polite
        dismiss { data.dismiss(); true }
    }
    // 여백까지 한 장으로 옅어져야 그림자가 잘리지 않고, 옅은 알약 속으로 비치지도 않는다.
    val body = Modifier.graphicsLayer {
        // 절반쯤 올라왔을 때 이미 또렷해서, 떠오르는 것이 보인다.
        alpha = (up() * 2).coerceIn(0f, 1f)
        translationY = (1 - up()) * 48.dp.toPx() + pulled
    }.padding(horizontal = 12.dp, vertical = 8.dp).then(told).draggable(pulling, Orientation.Vertical, onDragStopped = { speed ->
        if (with(density) { pulled > 20.dp.toPx() || speed > 600.dp.toPx() }) data.dismiss()
        else returning[0] = scope.launch { animate(pulled, 0f, speed, Feel.quick()) { value, _ -> pulled = value.coerceAtLeast(0f) } }
    }).shadow(6.dp, shape).background(ink, shape)
    val words = @Composable { modifier: Modifier ->
        Row(modifier.padding(vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            if ((data.visuals as? Told)?.done == true) {
                DoneMark(still, up)
                Gap(10)
            }
            Text(data.visuals.message, color = paper, style = MaterialTheme.typography.bodyMedium)
        }
    }
    val undo = data.visuals.actionLabel?.let { label ->
        @Composable {
            TextButton(onClick = data::performAction, modifier = Modifier.heightIn(min = 48.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = paper)) {
                Text(label, style = MaterialTheme.typography.titleSmall)
            }
        }
    }
    // 글자를 크게 키우면 단추를 아래 줄로 내린다. 나란히 두면 말이 한 줄에 서너 글자씩 접힌다.
    if (undo != null && compact) Column(body.padding(start = 20.dp, end = 8.dp, bottom = 4.dp), horizontalAlignment = Alignment.End) {
        words(Modifier.align(Alignment.Start).padding(end = 12.dp))
        undo()
    } else Row(body.heightIn(min = 52.dp).padding(start = 20.dp, end = if (undo != null) 8.dp else 20.dp), verticalAlignment = Alignment.CenterVertically) {
        words(Modifier.weight(1f, fill = false))
        undo?.invoke()
    }
}

/** 네 화면 모드의 알약 위에서 모두 3:1을 넘는 초록. */
private val doneGreen = Color(0xFF00917A)

/** 잘 끝난 일에만 붙는다. 알약이 또렷해지면 초록 원이 튀어나오고, 조금 뒤에 체크가 그려진다. */
@Composable
private fun DoneMark(still: Boolean, up: () -> Float) {
    val pop = remember { Animatable(if (still) 1f else 0f) }
    val drawn = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        snapshotFlow { up() }.first { it > .5f }
        launch { pop.animateTo(1f, Feel.bounce()) }
        drawn.animateTo(1f, tween(180, delayMillis = 80, easing = settle))
    }
    Canvas(Modifier.testTag("done-mark").size(22.dp).graphicsLayer {
        scaleX = pop.value
        scaleY = pop.value
    }) {
        drawCircle(doneGreen)
        checkStroke(Color.White, drawn.value)
    }
}
