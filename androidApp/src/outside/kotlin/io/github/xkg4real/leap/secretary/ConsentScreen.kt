package io.github.xkg4real.leap.secretary

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.assistant.ui.PressPlate

internal const val NOT_AGREED = "동의한 내용을 저장하지 못해 비서를 켜지 못했어요. 다시 눌러 주세요."
internal const val NOT_CHANGED = "고른 것을 저장하지 못해 비서를 껐어요. 다시 켜 주세요."

/**
 * 비서를 켜기 전에 무엇이 어디로 가는지 알리고 직접 동의를 받는다. 뒤로 가면 아무것도 바뀌지 않는다.
 * [again]은 이미 켠 사람이 다시 연 것이다. 그만두어도 전에 한 동의는 남는다. [back]이 참이면 뒤로 가기가 [refuse]와 같다.
 * 나이는 처음에 고르지 않은 상태이고, 고르기 전에는 켤 수 없다. 이미 켠 사람은 켤 때 골랐다.
 * [lapsed]는 전에 한 동의가 글이 바뀌어 없는 것이 됐다는 뜻이다. [policy]는 처리방침을 연다. LEAP이 기록을 받는 앱에만 있고, 문의처도 거기에 있다.
 */
@Composable
internal fun ConsentPage(terms: SecretaryTerms, chosen: AiConsent, again: Boolean, busy: Boolean, problem: String?, back: Boolean, lapsed: Boolean,
    policy: (() -> Unit)? = null, change: (AiConsent) -> Unit, agree: () -> Unit, refuse: () -> Unit) {
    val heading = remember { FocusRequester() }
    var adult by rememberSaveable { mutableStateOf(again) }
    BackHandler(back && !busy, refuse)
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Gap(16)
        Heading(if (again) "비서에게 맡길 것을 바꿀까요?" else "내 돈을 챙기는 비서를 켤까요?", MaterialTheme.typography.headlineMedium, heading)
        LandOn(heading, null)
        Gap(10)
        Hint(terms.opening)
        if (lapsed) {
            Gap(10)
            Alert(LAPSED)
        }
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
        if (terms.notices) {
            ExtraLine(terms.shops, chosen.shops) { if (!busy) change(chosen.copy(shops = it)) }
            Rule()
        }
        ExtraLine(terms.daily, chosen.daily) { if (!busy) change(chosen.copy(daily = it)) }
    }
    Gap(12)
    Panel(top = 4, bottom = 20) { for (fact in terms.receiver) Fact("check", mint, fact) }
    Gap(12)
    Panel(top = 4, bottom = 20) { for (fact in terms.rest) Fact("check", mint, fact) }
    policy?.let {
        Gap(12)
        Column(Modifier.padding(horizontal = 12.dp)) { TextAction("개인정보 처리방침 보기", flush = true, onClick = it) }
    }
    Gap(12)
    Panel(top = 4, bottom = 4) { AgeLine(terms.adult, adult) { if (!busy) adult = it } }
    Gap(12)
    FixedAction {
        Column {
            problem?.let {
                Alert(it)
                Gap(8)
            }
            if (!adult) Hint("맨 아래에서 나이를 확인해 주세요.", Modifier.fillMaxWidth().padding(bottom = 8.dp).wrapContentWidth())
            Primary(if (again) "동의하고 바꾸기" else "동의하고 비서 켜기", enabled = !busy && adult, onClick = agree)
            Gap(8)
            Secondary(if (again) "바꾸지 않기" else "동의하지 않기", enabled = !busy, onClick = refuse)
        }
    }
}

/** 동의한 자리는 화면 아래쪽이다. 켜졌다는 말이 바로 보이게 위로 올린다. */
@Composable
internal fun PageTop() {
    val top = remember { BringIntoViewRequester() }
    LaunchedEffect(Unit) { top.bringIntoView() }
    Spacer(Modifier.fillMaxWidth().height(8.dp).bringIntoViewRequester(top))
}

/**
 * 더 맡기는 일 하나. 얻는 것을 먼저 말하고, 켜면 나가는 것과 알아 둘 점은 상자에 나눠 담는다.
 * 고르는 사람이 회색 글 한 덩어리에서 무엇이 나가는지 찾게 하지 않는다. 어디를 눌러도 켜고 끈다.
 */
@Composable
private fun ExtraLine(extra: Extra, checked: Boolean, onChange: (Boolean) -> Unit) = Column(
    Modifier.fillMaxWidth().toggleable(checked, null, PressPlate(), role = Role.Switch, onValueChange = onChange).padding(vertical = 14.dp)) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(extra.title, color = ink, style = MaterialTheme.typography.titleMedium.phrased())
            Gap(2)
            Hint(extra.gain, color = ink)
        }
        Gap(12)
        Switch(checked, onCheckedChange = null)
    }
    Gap(12)
    Column(Modifier.fillMaxWidth().background(wash, RoundedCornerShape(20.dp)).padding(14.dp)) {
        Point("external", blue, WHEN_ON, extra.sends, MaterialTheme.typography.titleSmall)
        Gap(12)
        Point("bell", amber, KNOW, extra.caution, MaterialTheme.typography.labelMedium)
    }
}

/** 나이를 스스로 밝히는 한 줄. 켜고 끄는 설정이 아니라 고른 것이라 오른쪽에 체크를 둔다. */
@Composable
private fun AgeLine(said: Pair<String, String>, checked: Boolean, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(checked, null, PressPlate(), role = Role.Checkbox, onValueChange = onChange).heightIn(min = 64.dp).padding(vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(said.first, color = ink, style = MaterialTheme.typography.titleMedium.phrased())
        Gap(2)
        Hint(said.second, color = ink)
    }
    Gap(12)
    CheckMark(checked)
}

@Composable
private fun Point(icon: String, tone: Color, label: String, text: String, style: TextStyle) = Row(Modifier.fillMaxWidth()) {
    Symbol(icon, 20, tone)
    Gap(10)
    Column(Modifier.weight(1f)) {
        Hint(label)
        Gap(2)
        Text(text, color = ink, style = style.phrased())
    }
}

/** 비서를 켠 뒤에 선택 항목을 바꾸는 두 줄. 보내는 것을 줄이는 일은 바로 하고([change]), 늘리는 일은 동의 화면에서 다시 묻는다([ask]). */
@Composable
internal fun ConsentSwitches(terms: SecretaryTerms, given: AiConsent, busy: Boolean, ask: (AiConsent) -> Unit, change: (AiConsent) -> Unit) {
    if (terms.notices) {
        ExtraLine(terms.shops, given.shops) {
            if (!busy) if (it) ask(given.copy(shops = true)) else change(given.copy(shops = false))
        }
        Rule()
    }
    ExtraLine(terms.daily, given.daily) {
        if (!busy) if (it) ask(given.copy(daily = true)) else change(given.copy(daily = false))
    }
}

/** 비서가 켜져 있을 때 나가는 것. [to]는 받는 곳과 지나가는 길이다. */
@Composable
internal fun SendingPanel(shops: Boolean, to: Pair<String, String>, notices: Boolean = true) = Panel(bottom = 20) {
    Section("비서는 이런 것을 보내요")
    Fact("check", mint, "질문과 비서가 찾아본 기록이 나가요" to "기록의 이름과 금액, 날짜를 보내요. 앞의 대화도 함께 보내요. ${if (notices) HISTORY_SENT else RELAY_HISTORY} $CHECK_SENT 기록 전체를 한꺼번에 보내지는 않아요. $SAVED_IS_MINE")
    if (!notices) Fact("shield", mint, "알림에서 읽은 결제는 보내지 않아요" to "합계도 보내지 않아요. 가게마다 쓴 돈을 물으면 앱이 계산해 답 아래에 보여 줘요.")
    else if (shops) Fact("check", mint, "결제한 곳의 이름도 나가요" to "알림에서 읽은 결제와 입출금을 한 건씩, 금액과 날짜까지 보내요.")
    else Fact("shield", mint, "결제한 곳의 이름은 보내지 않아요" to "알림에서 읽은 결제는 종류, 업종, 달마다 더한 금액과 건수를 보내요. 알림에서 찾은 신호는 종류와 건수를 보내요.")
    Fact("shield", mint, "알림 원문은 보내지 않아요" to "계좌번호, 카드번호, 비밀번호와 인증번호도 보내지 않아요.")
    Fact("external", blue, to)
}

@Composable
internal fun Fact(icon: String, tone: Color, said: Pair<String, String>) {
    val (title, text) = said
    Gap(16)
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        Symbol(icon, 22, tone)
        Gap(12)
        Column(Modifier.weight(1f)) {
            Text(title, color = ink, style = MaterialTheme.typography.titleSmall)
            Gap(2)
            Hint(text)
        }
    }
}

@Composable
internal fun Alert(text: String) = Note(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, danger)
