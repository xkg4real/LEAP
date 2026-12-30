package io.github.xkg4real.leap.ownkey

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.secretary.AiConsent
import io.github.xkg4real.leap.secretary.Alert
import io.github.xkg4real.leap.secretary.ConsentPage
import io.github.xkg4real.leap.secretary.ConsentSwitches
import io.github.xkg4real.leap.secretary.LAPSED
import io.github.xkg4real.leap.secretary.NOT_AGREED
import io.github.xkg4real.leap.secretary.NOT_CHANGED

private const val NOT_DAILY = "비서는 켰어요. 키를 보관하지 못해 매일 먼저 살펴보기는 켜지 못했어요."

@Composable
internal fun AiConsentScreen(
    connection: OwnKeyConnection, model: VendorModel, chosen: AiConsent, busy: Boolean, problem: String?, showing: () -> Boolean,
    run: (suspend () -> String?) -> Unit,
) = ConsentPage(remember(model) { ConsentTerms(model.company) }, chosen, again = connection.agreed != null, busy, problem, back = showing(), lapsed = connection.lapsed, change = { connection.asking = it }, agree = {
    run {
        when {
            !connection.agree(chosen.copy(at = System.currentTimeMillis())) -> NOT_AGREED
            chosen.daily && connection.agreed?.daily == false -> NOT_DAILY
            else -> null
        }
    }
}, refuse = { connection.asking = null })

/** 연결된 화면에서 비서를 켜고 끄는 자리. 보내는 것을 줄이는 일은 바로 하고, 늘리는 일은 동의 화면에서 다시 묻는다. */
@Composable
internal fun SecretaryPanel(connection: OwnKeyConnection, model: VendorModel, busy: Boolean, run: (suspend () -> String?) -> Unit) = Panel(bottom = 8) {
    val given = connection.agreed
    if (given == null) {
        Section("내 돈을 챙기는 비서")
        Gap(8)
        if (connection.lapsed) {
            Alert(LAPSED)
            Gap(8)
        }
        Hint("지금은 꺼져 있어요. 켜면 묻는 말에 계산해서 답하고, 계획을 세우고, 기록 정리와 구독 해지를 도와요. 무엇을 보내는지 먼저 보여 드려요.")
        Gap(12)
        Secondary("비서 켜기", enabled = !busy) { connection.asking = AiConsent(model.company) }
        Gap(12)
        return@Panel
    }
    fun change(next: AiConsent) = run { if (connection.agree(next)) null else NOT_CHANGED }
    Section("비서가 켜져 있어요")
    Gap(8)
    Hint("모델을 고르면 바로 바뀌어요. 꼼꼼하게는 더 깊이 생각하는 대신 요금이 약 ${model.agents[1].times(model.agents[0])}배 들어요.")
    Gap(12)
    ChoiceTiles(listOf(Choice(false, "기본", note = model.agents[0].name), Choice(true, "꼼꼼하게", note = model.agents[1].name)), given.careful,
        Asking(enabled = !busy, answered = true, editing = true, lively = false, remember { FocusRequester() }) {}) {
        if (it != given.careful) change(given.copy(careful = it))
    }
    Gap(8)
    ConsentSwitches(remember(model) { ConsentTerms(model.company) }, given, busy, ask = { connection.asking = it }, change = ::change)
    TextAction("동의한 내용 보기", flush = true) { if (!busy) connection.asking = given }
    Withdraw(connection, busy, run)
}

/** 동의는 키보다 오래 남으므로 연결돼 있지 않아도 거둘 수 있어야 한다. */
@Composable
internal fun Withdraw(connection: OwnKeyConnection, busy: Boolean, run: (suspend () -> String?) -> Unit) = TextAction("비서 동의 거두기", danger = true, flush = true) {
    if (!busy) run {
        connection.withdraw()
        null
    }
}
