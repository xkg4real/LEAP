package io.github.xkg4real.leap.browser

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.secretary.Alert
import io.github.xkg4real.leap.secretary.Fact
import kotlinx.coroutines.launch

/** 비서 동의와 따로, 해지 화면의 글을 보내도 되는지 묻는다. 어느 단추를 눌러도 [done]으로 끝난다. 단추는 다 읽은 자리에 둔다. */
@Composable
internal fun BrowserConsentScreen(browser: LeapBrowser, company: String?, done: () -> Unit) {
    if (company == null) {
        LaunchedEffect(Unit) { done() }
        return
    }
    val terms = remember(company) { BrowserTerms(company) }
    val heading = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Gap(16)
        Heading("비서에게 해지까지 맡길까요?", MaterialTheme.typography.headlineMedium, heading)
        LandOn(heading, null)
        Gap(10)
        Hint(terms.opening)
    }
    Gap(18)
    Panel(top = 4, bottom = 20) {
        val (sends, hides, stays) = terms.sends
        Fact("external", blue, sends)
        Fact("shield", mint, hides)
        Fact("shield", mint, stays)
    }
    Gap(12)
    Panel(top = 4, bottom = 20) { for (fact in terms.login) Fact("check", mint, fact) }
    Gap(12)
    Panel(top = 4, bottom = 20) { for (fact in terms.risks) Fact("bell", amber, fact) }
    Gap(12)
    Panel(top = 4, bottom = 20) { for (fact in terms.receiver) Fact("check", mint, fact) }
    Gap(12)
    Panel(top = 4, bottom = 20) { for (fact in terms.rest) Fact("check", mint, fact) }
    Gap(20)
    problem?.let {
        Alert(it)
        Gap(8)
    }
    Primary("동의하고 맡기기", enabled = !busy) {
        busy = true
        scope.launch {
            val agreed = browser.agree()
            busy = false
            if (agreed) done() else problem = "동의한 내용을 저장하지 못했어요. 다시 눌러 주세요."
        }
    }
    Gap(8)
    Secondary("동의하지 않기", enabled = !busy, onClick = done)
    Gap(24)
}

/** 연결 화면의 맨 아래에서 이 동의만 거두는 자리. 동의한 동안에만 있다. */
@Composable
internal fun BrowserConsentPanel(browser: LeapBrowser) {
    val given = browser.agreed ?: return
    val scope = rememberCoroutineScope()
    Panel(bottom = 8) {
        Section("비서에게 해지까지 맡겼어요")
        Gap(8)
        Hint("‘해지하기’를 고르면 해지할 구독의 이름과 해지하는 사이트의 화면에 보이는 글, 단추 이름을 ${given.company}에 보내요. 비밀번호와 적은 값은 보내지 않아요.")
        TextAction("해지 화면 동의 거두기", danger = true, flush = true) { scope.launch { browser.withdraw() } }
    }
    Gap(24)
}
