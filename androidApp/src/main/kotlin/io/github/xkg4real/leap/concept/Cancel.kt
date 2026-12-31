package io.github.xkg4real.leap.concept

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import io.github.xkg4real.leap.assistant.ui.CancelTracking
import androidx.core.net.toUri
import io.github.xkg4real.leap.assistant.ui.CancelHands
import io.github.xkg4real.leap.assistant.ui.CancelHost
import io.github.xkg4real.leap.browse.BrowseEnd
import io.github.xkg4real.leap.cancel.CancelOffer
import io.github.xkg4real.leap.cancel.CancelWay
import io.github.xkg4real.leap.outside.CancelBrowser
import io.github.xkg4real.leap.outside.CancelPilot
import io.github.xkg4real.leap.outside.CancelPilotHost
import io.github.xkg4real.leap.outside.PilotState
import io.github.xkg4real.leap.outside.SiteRule

internal val cancelPilot: CancelPilot? @Composable get() = (LocalContext.current.applicationContext as? CancelPilotHost)?.pilot
internal val cancelBrowser: CancelBrowser? @Composable get() = LocalContext.current.applicationContext as? CancelBrowser

/** 대화의 해지 카드에 넘기는 것. 비서가 켜져 있고 약관이 막지 않는 곳이면 LEAP 브라우저로, 아니면 정해 둔 순서로 버튼까지 누른다. */
@Composable
internal fun Concept.cancelHost(): CancelHost {
    val context = LocalContext.current
    val view = LocalView.current
    val pilot = cancelPilot
    val browser = cancelBrowser
    val helped = outsideAi?.secretary != null
    val example = state.demo
    return CancelHost(open = context::openCancel, ask = { offer, until, saved -> open(Page.FORM, checkNotNull(offer.serviceId), offer.channel) {
            chat = saved
            due = until?.toEpochDay()?.takeIf { it > state.today }
        } },
        record = vm::record, hands = { offer ->
            // 예시의 구독을 실제 계정에서 해지하지 않는다.
            if (example) null else browser?.takeIf { helped || nav.browses(offer) }?.hands(nav, offer) { open(Page.BROWSER_CONSENT) } ?: pilot?.hands(offer) { open(Page.CANCEL_CONSENT) }
        }, caution = { offer ->
            when (offer.site?.let { browser?.rule(it) }) {
                SiteRule.ALLOWED -> when {
                    browser?.site(offer) == null -> "이 휴대폰의 웹 엔진에서는 비서가 맡을 수 없어요. 화면만 열고 버튼은 직접 눌러 주세요."
                    helped || example -> null
                    else -> "비서를 켜면 이 사이트에서 해지까지 맡길 수 있어요. 지금은 화면을 열어 드려요."
                }
                SiteRule.BANNED -> "이 사이트의 약관은 자동으로 누르는 것을 금지해요. 화면만 열고 버튼은 직접 눌러 주세요."
                SiteRule.UNKNOWN -> "약관을 확인하지 못한 사이트예요. 화면만 열고 버튼은 직접 눌러 주세요."
                null -> null
            }
        }, example = example, busy = { pilot?.state is PilotState.Running || nav.browsing != null },
        tracking = if (example) null else CancelTracking({ offer, ready, failed ->
            vm.prepareCancellation(offer, { task ->
                if (showing && view.isAttachedToWindow && view.hasWindowFocus() && !vm.state.demo) ready(task)
                else failed("화면을 떠나 해지를 시작하지 않았어요. 점검 일정을 확인해 주세요.")
            }, failed)
        }, vm::resolveCancellation, vm::dismissCancellation))
}

/** 그 구독의 브라우저가 열려 있거나 방금 닫혔는지. 그사이 연결이 끊겨도 결과를 카드에 알린다. */
private fun Navigation.browses(offer: CancelOffer) = browsing?.first == offer || browsed?.first == offer

/** 이미 해지돼 있었다는 것은 다른 구독의 글을 읽은 것일 수 있어, 바로 기록하지 않고 마쳤는지 묻는다. */
internal fun CancelBrowser.hands(nav: Navigation, offer: CancelOffer, consent: () -> Unit): CancelHands? {
    val site = site(offer) ?: return null
    val end = nav.browsed?.takeIf { it.first == offer }?.second
    return CancelHands(listOf("비서가 ${site.domain}에서 해지하는 화면을 찾아요.", "로그인은 직접 해요. 그동안 비서는 화면을 보지 않아요.", "해지로 이어지는 단추를 누르기 전에 한 번 더 물어요."),
        ready, "LEAP 브라우저에서 해지하고 있어요".takeIf { nav.browsing?.first == offer }, end is BrowseEnd.Cancelled,
        when (end) {
            is BrowseEnd.Already -> "이미 해지된 것으로 보여요. 화면에 ‘${end.seen}’라고 나왔어요."
            is BrowseEnd.Stopped -> end.reason
            is BrowseEnd.Cancelled, BrowseEnd.Declined, null -> null
        },
        // 카드가 읽지 못한 지난 결과를 이번 것으로 보지 않는다.
        start = { nav.browsed = null; nav.browsing = offer to site; true }, stop = { nav.browsing = null }, clear = { nav.browsed = null }, consent = consent,
        promise = "비서가 LEAP 안에서 해지까지 진행해요. 로그인은 직접 하고, 마지막에 한 번 더 물어봐요.", sends = true, until = (end as? BrowseEnd.Cancelled)?.until, declined = end == BrowseEnd.Declined)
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
