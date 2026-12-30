package io.github.xkg4real.leap.online

import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import io.github.xkg4real.leap.agent.Spent
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.outside.SetupLinks
import io.github.xkg4real.leap.secretary.AiConsent
import io.github.xkg4real.leap.secretary.Alert
import io.github.xkg4real.leap.secretary.ConsentPage
import io.github.xkg4real.leap.secretary.ConsentSwitches
import io.github.xkg4real.leap.secretary.LAPSED
import io.github.xkg4real.leap.secretary.NOT_AGREED
import io.github.xkg4real.leap.secretary.NOT_CHANGED
import io.github.xkg4real.leap.secretary.PageTop
import io.github.xkg4real.leap.secretary.SendingPanel
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 비서를 켜고, 맡길 것을 바꾸고, 거두는 화면. 켜지 않은 사람에게는 동의할 글부터 보여 준다. */
@Composable
internal fun SecretaryScreen(desk: SecretaryDesk, links: SetupLinks) {
    // 적어 둔 동의를 읽는 동안에는 켜라고 하지 않는다.
    if (!desk.ready) return
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val given = desk.agreed
    // 고르던 것은 화면을 돌려도 남고, 이 화면을 떠나면 사라진다.
    var asking by rememberSaveable { mutableStateOf(given == null) }
    var shops by rememberSaveable { mutableStateOf(given?.shops == true) }
    var daily by rememberSaveable { mutableStateOf(given?.daily == true) }
    fun ask(next: AiConsent) {
        shops = next.shops
        daily = next.daily
        problem = null
        asking = true
    }
    fun run(work: suspend () -> String?) {
        if (job != null) return
        problem = null
        job = scope.launch {
            try {
                problem = work()
            } finally {
                job = null
            }
        }
    }
    val busy = job != null
    if (asking) {
        val chosen = desk.blank().copy(shops = shops, daily = daily)
        ConsentPage(desk.terms, chosen, again = given != null, busy, problem, back = links.showing() && given != null, lapsed = desk.lapsed, policy = links.policy, change = ::ask, agree = {
            run {
                if (desk.agree(chosen.copy(at = System.currentTimeMillis()))) {
                    asking = false
                    null
                } else NOT_AGREED
            }
        }, refuse = { if (given == null) links.leave() else asking = false })
        return
    }
    // 거둔 뒤에 뜨는 말도 위에 있다.
    key(given == null) { PageTop() }
    if (given == null) {
        Panel(bottom = 20) {
            Section("비서가 꺼져 있어요", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            Gap(8)
            // 하나만 끄려던 사람이 전부 끈 줄 알지 않게 까닭부터 말한다.
            problem?.let {
                Alert(it)
                Gap(8)
            }
            if (desk.lapsed) {
                Alert(LAPSED)
                Gap(8)
            }
            Hint("이제 기록을 보내지 않아요. 이미 보낸 것은 되돌릴 수 없어요. 켜면 묻는 말에 계산해서 답하고, 계획을 세우고, 기록 정리와 구독 해지를 도와요.")
            Gap(12)
            Secondary("비서 켜기") { ask(desk.blank()) }
        }
        Gap(24)
        return
    }
    Panel(bottom = 8) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Symbol("done", 24, mint)
            Gap(8)
            Section("비서가 켜져 있어요", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Gap(8)
        Hint(when (desk.secretary?.spent) {
            Spent.DAY -> "오늘은 더 물을 수 없고, 한국 시각으로 자정이 지나면 다시 물을 수 있어요."
            Spent.MONTH -> "이번 달에 LEAP이 준비한 비서의 사용량을 모두 써서, 다음 달에 다시 물을 수 있어요."
            null -> "LEAP AI에서 묻거나 일을 맡겨 보세요." + desk.secretary?.left?.let { " 오늘은 ${it}번 더 물을 수 있어요." }.orEmpty()
        })
        Gap(4)
        ConsentSwitches(desk.terms, given, busy, ask = ::ask, change = { next -> run { if (desk.agree(next)) null else NOT_CHANGED } })
        Rule()
        LineItem(SENT_TITLE, "언제, 어디로 보냈는지 확인") { links.sent() }
        problem?.let { Alert(it) }
        TextAction("동의한 내용 보기", flush = true) { if (!busy) ask(given) }
        TextAction("비서 동의 거두기", danger = true, flush = true) {
            if (!busy) run {
                desk.withdraw()
                null
            }
        }
    }
    Gap(12)
    SendingPanel(given.shops, "LEAP 서버를 거쳐 ${desk.companies}에 보내요" to "LEAP 서버는 서울에, AI 회사는 미국에 있어요. LEAP 서버는 질문과 기록, 답을 저장하지 않아요.", desk.terms.notices)
    Gap(24)
    FixedAction { Primary(if (desk.secretary?.spent == null) "내 비서 사용하기" else "LEAP AI로 가기", enabled = !busy) { links.ask() } }
}
