package io.github.xkg4real.leap.concept

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import io.github.xkg4real.leap.assistant.ui.CancelHands
import io.github.xkg4real.leap.assistant.ui.CancelHost
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.CancelWay
import io.github.xkg4real.leap.outside.CancelPilot
import io.github.xkg4real.leap.outside.PilotState

/** 대화의 해지 카드에 넘기는 것. [consent]는 버튼까지 맡기는 데 동의를 받는 화면을 연다. */
@Composable
internal fun Concept.cancelHost(consent: () -> Unit): CancelHost {
    val context = LocalContext.current
    val pilot = context.applicationContext as? CancelPilot
    return CancelHost(open = context::openCancel, ask = { offer, saved -> open(Page.FORM, checkNotNull(offer.serviceId), offer.channel) { chat = saved } },
        record = vm::record, hands = { pilot?.hands(it, consent) })
}

internal fun CancelPilot.hands(offer: CancelOffer, consent: () -> Unit): CancelHands? = plan(offer)?.let { steps ->
    val now = state
    CancelHands(steps, ready, (now as? PilotState.Running)?.what, now is PilotState.Done, (now as? PilotState.Stopped)?.reason,
        { start(offer) }, ::stop, ::clear, consent)
}

/** 앱에 든 고정 주소와 메일만 연다. 주소에는 사용자 정보를 붙이지 않고, 메일은 사용자가 보내기를 눌러야 나간다. */
internal fun Context.openCancel(way: CancelWay): Boolean {
    val intent = when (way) {
        is CancelWay.Open -> Intent(Intent.ACTION_VIEW, way.url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
        is CancelWay.Mail -> Intent(Intent.ACTION_SENDTO, "mailto:${way.to}?subject=${Uri.encode(way.subject)}&body=${Uri.encode(way.body)}".toUri())
        is CancelWay.Guide -> return false
    }
    return try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }
}
