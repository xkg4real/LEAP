package io.github.xkg4real.leap.lab

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.concept.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class DemoApplication : Application(), SyntheticDemo {
    @Composable override fun DemoScreen() {
        Trial(remember { DemoClient() })
    }
}

// These values mirror server/fixture.py. The demo cannot accept a live ledger or free-form text.
private const val SALARY = 3_000_000
private const val NETFLIX = 13_500
private const val PHONE = 29_000
private const val EXPENSES = NETFLIX + PHONE

private val DemoTopic.question get() = when (this) {
    DemoTopic.BUDGET -> "월급에서 정기지출을 빼면 얼마 남아?"
    DemoTopic.CANCEL -> "넷플릭스를 해지하면 얼마나 아껴?"
    DemoTopic.PRIORITY -> "지출을 줄이려면 뭘 먼저 확인할까?"
}

private fun localAnswer(topic: DemoTopic) = when (topic) {
    DemoTopic.BUDGET -> "월급 ${won(SALARY)}에서 정기지출 ${won(EXPENSES)}을 빼면 ${won(SALARY - EXPENSES)}이 남아요. 적금과 CMA 이체, 생활비는 제외했어요."
    DemoTopic.CANCEL -> "월 ${won(NETFLIX)}씩 12번의 결제를 모두 피하면 ${won(NETFLIX * 12)}을 아낄 수 있어요. 위약금과 환불은 제외했어요. 실제 해지를 신청하지 않았어요."
    DemoTopic.PRIORITY -> "먼저 통신비 ${won(PHONE)}의 할인 조건과 데이터 사용량을 확인하세요. 다음으로 넷플릭스의 최근 이용 빈도를 살펴보세요."
}

private val DemoFailure.message get() = when (this) {
    DemoFailure.PAIRING -> "PC에 표시된 연결 코드를 다시 확인해 주세요."
    DemoFailure.LIMIT -> "요청이 많아요. 잠시 후 다시 시도해 주세요."
    DemoFailure.INVALID -> "서버 답변을 확인할 수 없어 기기에서 다시 계산했어요."
    DemoFailure.UNAVAILABLE -> "서버 응답을 받지 못했어요. PC 서버와 USB 연결을 확인해 주세요."
}

private data class Exchange(
    val topic: DemoTopic,
    val body: String = "",
    val source: DemoSource? = null,
    val failure: DemoFailure? = null,
)

@Composable
internal fun Trial(client: DemoClient) {
    // A reset or a mode change disposes the entire session, including the coroutine and pairing.
    var online by remember { mutableStateOf(false) }
    var session by remember { mutableIntStateOf(0) }
    key(online, session) {
        val scope = rememberCoroutineScope()
        val focus = LocalFocusManager.current
        val scroll = rememberScrollState()
        var pairing by remember { mutableStateOf("") }
        var job by remember { mutableStateOf<Job?>(null) }
        val messages = remember { mutableStateListOf<Exchange>() }
        var streaming by remember { mutableStateOf<Exchange?>(null) }
        val busy = streaming != null

        fun ask(topic: DemoTopic) {
            if (busy || streaming != null || (online && pairing.length != 8)) return
            focus.clearFocus()
            if (messages.size >= 12) messages.removeAt(0)
            if (!online) {
                messages.add(Exchange(topic, localAnswer(topic)))
                return
            }
            val history = messages.filter { it.source != null }.takeLast(3).map { it.topic }
            var reply = Exchange(topic)
            streaming = reply
            job = scope.launch {
                try {
                    client.stream(pairing, topic, history, onStart = {
                        reply = reply.copy(source = it)
                        streaming = reply
                    }, onDelta = {
                        reply = reply.copy(body = reply.body + it)
                        streaming = reply
                    })
                    messages.add(reply)
                } catch (e: DemoException) {
                    // Never retain a partial result or retry a potentially billable request.
                    if (e.reason == DemoFailure.PAIRING) pairing = ""
                    messages.add(Exchange(topic, localAnswer(topic), failure = e.reason))
                } finally {
                    streaming = null
                }
            }
        }

        LaunchedEffect(messages.size, streaming?.body, busy, scroll.maxValue) {
            if ((messages.isNotEmpty() || busy) && scroll.maxValue != Int.MAX_VALUE) {
                scroll.scrollTo(scroll.maxValue)
            }
        }

        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Symbol("shield", 18, mint)
                Gap(6)
                Note("가상 내역만 사용해요", Modifier.weight(1f), mint)
                if (messages.isNotEmpty() || busy || pairing.isNotEmpty()) {
                    TextAction("초기화") { session++ }
                } else Gap(48)
            }
            Column(Modifier.weight(1f).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (messages.isEmpty() && !busy) {
                    ScenarioCard()
                }
                Panel(top = 4, bottom = if (online) 14 else 4) {
                    ToggleRow("PC 서버로 질문하기", if (online) "선택한 질문 종류만 전송해요" else "지금은 기기에서 계산해요",
                        online) { online = it }
                    if (online) {
                        OutlinedTextField(
                            value = pairing,
                            onValueChange = { value ->
                                if (value.length <= 8 && value.all { it in '0'..'9' }) pairing = value
                            },
                            modifier = Modifier.fillMaxWidth().testTag("demo-code"),
                            label = { Text("PC 연결 코드 8자리") },
                            enabled = !busy, singleLine = true, shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        Gap(8)
                        Note("PC에 표시된 코드를 넣고 질문을 선택하세요. 최근 질문 종류 최대 3개를 함께 보내요. 실제 API 모드에서는 Mistral이 예시를 처리하고 비용이 발생해요.")
                    }
                }
                messages.forEach { ExchangeCard(it, pending = false) }
                streaming?.let { ExchangeCard(it, pending = true) }
                if (busy) {
                    Secondary("답변 중지") { job?.cancel() }
                } else {
                    Panel(top = 8, bottom = 8) {
                        DemoTopic.entries.forEachIndexed { index, topic ->
                            if (index > 0) Rule()
                            TextButton(onClick = { ask(topic) }, enabled = !online || pairing.length == 8,
                                modifier = Modifier.fillMaxWidth().heightIn(min = 53.dp).testTag("ask-${topic.name}")) {
                                Text(topic.question, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                                Gap(8)
                                Symbol("next", 15, LocalContentColor.current)
                            }
                        }
                    }
                }
                Gap(4)
            }
        }
    }
}

@Composable
private fun ScenarioCard() {
    Panel(top = 18, bottom = 16) {
        Note("이번 달 가상 월급")
        HeroAmount(SALARY)
        Gap(10)
        Rule()
        LineItem("넷플릭스", value = won(NETFLIX), icon = "netflix")
        LineItem("통신비", value = won(PHONE), icon = "mobile")
        Note("적금 30만 원과 CMA 이체 20만 원은 정기지출에서 제외해요.")
    }
}

@Composable
private fun ExchangeCard(turn: Exchange, pending: Boolean) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(turn.topic.question, Modifier.align(Alignment.End)
            .background(sky, RoundedCornerShape(20.dp, 20.dp, 6.dp, 20.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp), color = blue, style = MaterialTheme.typography.bodyMedium)
        Panel(top = 14, bottom = 16) {
            val source = when {
                turn.source == DemoSource.MISTRAL -> "Mistral 5 Flash · 서버 계산 포함"
                turn.source == DemoSource.MOCK -> "PC 서버 · 모의 응답"
                pending -> "서버에 연결하는 중…"
                else -> "기기에서 계산한 예시"
            }
            Note(source, color = mint)
            turn.failure?.let {
                Gap(6)
                Note(it.message, color = danger)
            }
            if (turn.body.isNotEmpty()) {
                Gap(8)
                Text(turn.body, color = ink, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics { if (!pending) liveRegion = LiveRegionMode.Polite })
            }
            if (pending) {
                Gap(10)
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}
