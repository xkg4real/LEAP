package io.github.xkg4real.leap.ownkey

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.concept.*

private const val NOT_AGREED = "동의한 내용을 저장하지 못해 비서를 켜지 못했어요. 다시 눌러 주세요."
private const val NOT_DAILY = "비서는 켰어요. 키를 보관하지 못해 매일 먼저 살펴보기는 켜지 못했어요."

/** 비서를 켜기 전에 무엇이 어디로 가는지 알리고 직접 동의를 받는다. 뒤로 가면 아무것도 바뀌지 않는다. */
@Composable
internal fun AiConsentScreen(
    connection: OwnKeyConnection, model: VendorModel, chosen: AiConsent, busy: Boolean, problem: String?, showing: () -> Boolean,
    run: (suspend () -> String?) -> Unit,
) {
    val terms = remember(model) { ConsentTerms(model.company) }
    // 이미 켠 사람이 다시 열었으면 그만두어도 전에 한 동의는 남는다.
    val again = connection.agreed != null
    val heading = remember { FocusRequester() }
    BackHandler(showing() && !busy) { connection.asking = null }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Gap(16)
        Heading(if (again) "비서에게 맡길 것을 바꿀까요?" else "기록을 보고 답하는 비서를 켤까요?", MaterialTheme.typography.headlineMedium, heading)
        LandOn(heading, null)
        Gap(10)
        Hint(terms.opening)
    }
    Gap(18)
    Panel(bottom = 20) { terms.change.let { (title, text) -> Section(title); Gap(8); Hint(text, color = ink) } }
    Gap(12)
    Panel(top = 4, bottom = 20) {
        val (sends, names, stays) = terms.sends
        Fact("external", blue, sends)
        Fact("external", blue, names)
        Fact("shield", mint, stays)
    }
    Gap(12)
    Panel(bottom = 8) {
        Section(terms.more.first)
        Gap(4)
        Hint(terms.more.second)
        Gap(4)
        SwitchLine(terms.shops.first, terms.shops.second, chosen.shops) { if (!busy) connection.asking = chosen.copy(shops = it) }
        Rule()
        SwitchLine(terms.daily.first, terms.daily.second, chosen.daily) { if (!busy) connection.asking = chosen.copy(daily = it) }
    }
    Gap(12)
    Panel(top = 4, bottom = 20) { for (fact in terms.receiver) Fact("check", mint, fact) }
    Gap(12)
    Panel(top = 4, bottom = 20) { for (fact in terms.rest) Fact("check", mint, fact) }
    FixedAction {
        Column {
            problem?.let {
                Alert(it)
                Gap(8)
            }
            Primary(if (again) "동의하고 바꾸기" else "동의하고 비서 켜기", enabled = !busy) {
                run {
                    when {
                        !connection.agree(chosen.copy(at = System.currentTimeMillis())) -> NOT_AGREED
                        chosen.daily && connection.agreed?.daily == false -> NOT_DAILY
                        else -> null
                    }
                }
            }
            Gap(8)
            Secondary(if (again) "바꾸지 않기" else "동의하지 않기", enabled = !busy) { connection.asking = null }
        }
    }
}

/** 연결된 화면에서 비서를 켜고 끄는 자리. 보내는 것을 줄이는 일은 바로 하고, 늘리는 일은 동의 화면에서 다시 묻는다. */
@Composable
internal fun SecretaryPanel(connection: OwnKeyConnection, model: VendorModel, busy: Boolean, run: (suspend () -> String?) -> Unit) = Panel(bottom = 8) {
    val given = connection.agreed
    if (given == null) {
        Section("기록을 보고 답하는 비서")
        Gap(8)
        Hint("지금은 꺼져 있어요. 켜면 내 기록을 찾아보고 계산해서 답하고, 기록 정리도 도와요. 무엇을 보내는지 먼저 보여 드려요.")
        Gap(12)
        Secondary("비서 켜기", enabled = !busy) { connection.asking = AiConsent(model.company) }
        Gap(12)
        return@Panel
    }
    fun change(next: AiConsent) = run { if (connection.agree(next)) null else "고른 것을 저장하지 못해 비서를 껐어요. 다시 켜 주세요." }
    Section("비서가 켜져 있어요")
    Gap(8)
    Hint("모델을 고르면 바로 바뀌어요. 꼼꼼하게는 더 깊이 생각하는 대신 요금이 약 ${model.agents[1].times(model.agents[0])}배 들어요.")
    Gap(12)
    ChoiceTiles(listOf(Choice(false, "기본", note = model.agents[0].name), Choice(true, "꼼꼼하게", note = model.agents[1].name)), given.careful,
        Asking(enabled = !busy, answered = true, editing = true, lively = false, remember { FocusRequester() }) {}) {
        if (it != given.careful) change(given.copy(careful = it))
    }
    Gap(8)
    SwitchLine(SHOPS, if (given.shops) "가게 이름과 결제 한 건의 금액, 날짜까지 보내요." else "알림에서 읽은 결제는 합계만 보내요.", given.shops) {
        if (!busy) if (it) connection.asking = given.copy(shops = true) else change(given.copy(shops = false))
    }
    Rule()
    SwitchLine(DAILY, if (given.daily) "하루 한 번, 앱을 처음 열 때 기록을 보내고 요금이 나가요." else "물을 때만 보내요.", given.daily) {
        if (!busy) if (it) connection.asking = given.copy(daily = true) else change(given.copy(daily = false))
    }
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
