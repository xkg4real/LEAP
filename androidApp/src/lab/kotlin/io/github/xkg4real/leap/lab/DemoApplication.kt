package io.github.xkg4real.leap.lab

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.github.xkg4real.leap.automation.payeeMark
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.outside.LoggedRouter
import io.github.xkg4real.leap.outside.OutsideAi
import io.github.xkg4real.leap.outside.SentLog
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class DemoApplication : Application(), SyntheticDemo, OutsideAi {
    private val spec by lazy { LabSpec(assets.open("lab.json").bufferedReader().use { it.readText() }) }
    private val real by lazy { VendorClient(spec) }
    /** Tests replace the network and nothing else. It is looked up for every request, so none can slip past. */
    var fake: VendorClient? = null
    val ai by lazy { LabAi({ fake ?: real }, spec.questions, spec.sentences, SystemClock::elapsedRealtime) { LoggedRouter(it, sent) } }
    override val sent by lazy { SentLog(this) }
    override val router get() = ai.router

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) = ai.onReturn()
            override fun onActivityStopped(activity: Activity) = ai.onLeave()
            override fun onActivityCreated(activity: Activity, state: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    @Composable override fun DemoScreen(onAsk: () -> Unit) {
        // Exclude even the text field's internal editor state from navigation and Activity bundles.
        CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
            var old by remember { mutableStateOf(false) }
            if (old) Trial(remember { DemoClient() }) else RouteTrial(ai, spec.models, onAsk) { old = true }
        }
    }
}

// These values mirror server/fixture.py. The demo cannot accept a live ledger or free-form text.
private const val SALARY = 3_000_000L
private const val NETFLIX = 13_500L
private const val PHONE = 29_000L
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
    DemoFailure.BILLING -> "Mistral 결제 상태 또는 API 잔액을 확인하세요."
    DemoFailure.AUTH -> "Mistral 인증 실패 · 시험 키 또는 모델 접근 권한을 확인하세요."
    DemoFailure.MODEL -> "Mistral이 요청을 거절했어요. 모델 지원 여부를 확인하세요."
    DemoFailure.NETWORK -> "Mistral 연결 실패 · 네트워크와 서버 상태를 확인하세요."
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
    val mobile: Boolean = false,
)

private enum class Mode { LOCAL, MOBILE, PC }

@Composable
internal fun Trial(client: DemoClient, mobile: MobileMistral = remember { MobileMistral() }) {
    // A reset or a mode change disposes the entire session, including the coroutine and pairing.
    var mode by remember { mutableStateOf(Mode.LOCAL) }
    val online = mode == Mode.PC
    val direct = mode == Mode.MOBILE
    var session by remember { mutableIntStateOf(0) }
    key(mode, session) {
        val scope = rememberCoroutineScope()
        val focus = LocalFocusManager.current
        val scroll = rememberScrollState()
        var model by remember { mutableStateOf(MobileModel.FLASH) }
        var testKey by remember { mutableStateOf("") }
        var pairing by remember { mutableStateOf("") }
        var job by remember { mutableStateOf<Job?>(null) }
        val messages = remember { mutableStateListOf<Exchange>() }
        var streaming by remember { mutableStateOf<Exchange?>(null) }
        val busy = streaming != null
        val lifecycle = LocalLifecycleOwner.current.lifecycle

        val ready = when (mode) {
            Mode.MOBILE -> validTestKey(testKey)
            Mode.PC -> pairing.length == 8
            Mode.LOCAL -> true
        }
        if (direct) SecureWindow()

        fun clear() {
            job?.cancel()
            pairing = ""
            testKey = ""
            streaming = null
            messages.clear()
            session++
        }

        DisposableEffect(lifecycle) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP) {
                    clear()
                    mode = Mode.LOCAL
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }

        fun ask(topic: DemoTopic) {
            if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) ||
                busy || streaming != null || !ready) return
            focus.clearFocus()
            if (messages.size >= 12) messages.removeAt(0)
            if (mode == Mode.LOCAL) {
                messages.add(Exchange(topic, localAnswer(topic)))
                return
            }
            val token = testKey
            testKey = ""
            var reply = Exchange(topic, mobile = direct)
            streaming = reply
            job = scope.launch {
                try {
                    if (direct) {
                        val tip = mobile.select(token, model, topic)
                        reply = reply.copy(source = model.source, body = localAnswer(topic) + "\n\n" + tip)
                    } else client.stream(pairing, topic, onStart = {
                        reply = reply.copy(source = it)
                        streaming = reply
                    }, onDelta = {
                        // A later frame can invalidate the whole answer. Publish only on clean completion.
                        reply = reply.copy(body = reply.body + it)
                    })
                    messages.add(reply)
                } catch (e: DemoException) {
                    // Never retain a partial result or retry a potentially billable request.
                    if (e.reason == DemoFailure.PAIRING) pairing = ""
                    messages.add(Exchange(topic, localAnswer(topic), failure = e.reason, mobile = direct))
                } finally {
                    streaming = null
                }
            }
        }

        LaunchedEffect(messages.size, busy, scroll.maxValue) {
            if ((messages.isNotEmpty() || busy) && scroll.maxValue != Int.MAX_VALUE) {
                scroll.scrollTo(scroll.maxValue)
            }
        }

        Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Symbol("shield", 18, mint)
                Gap(6)
                Note("가상 내역만 사용해요", Modifier.weight(1f), mint)
                if (messages.isNotEmpty() || busy || pairing.isNotEmpty() || testKey.isNotEmpty()) {
                    TextAction("초기화") { clear() }
                } else Gap(48)
            }
            Column(Modifier.weight(1f).verticalScroll(scroll),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (messages.isEmpty() && !busy) {
                    ScenarioCard()
                }
                Panel(top = 4, bottom = if (online || direct) 14 else 4) {
                    if (!online) ToggleRow("Mistral 직접 시험", "휴대폰·태블릿에서 HTTPS로 연결 · PC 불필요", direct) {
                        clear()
                        mode = if (it) Mode.MOBILE else Mode.LOCAL
                    }
                    if (!direct) ToggleRow("PC 서버로 질문하기", if (online) "개발자용 USB 연결" else "지금은 기기에서 계산해요",
                        online) { clear(); mode = if (it) Mode.PC else Mode.LOCAL }
                    if (direct) {
                        Note("질문 하나를 누르면 시험 키로 Mistral에 고정된 주제와 선택지만 전송해요. API 비용이 발생할 수 있어요. 금액은 기기에서 계산해요.")
                        MobileModel.entries.forEach { item ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = item == model, enabled = !busy, onClick = { model = item },
                                    modifier = Modifier.semantics { contentDescription = item.label })
                                Text(item.label, color = ink)
                            }
                        }
                        OutlinedTextField(
                            value = testKey, onValueChange = { if (it.length <= 256) testKey = it.trim() },
                            modifier = Modifier.fillMaxWidth().testTag("mobile-key"),
                            label = { Text("본인 시험용 API 키 · 1회") },
                            enabled = !busy, singleLine = true, shape = RoundedCornerShape(16.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password,
                                autoCorrectEnabled = false, imeAction = ImeAction.Done),
                            visualTransformation = PasswordVisualTransformation(),
                        )
                        Gap(8)
                        Note("운영 키는 입력하지 마세요. 앱은 키를 저장하지 않고 요청할 때 입력란을 비워요.")
                        if (testKey.isNotEmpty() && !ready) Note("시험 키 형식을 확인하세요.", color = danger)
                    }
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
                        Note("PC에 표시된 연결 코드를 입력하세요. PC에는 코드와 선택한 질문의 종류만 보내요. 내 기록과 이전 질문은 보내지 않아요.")
                        Gap(6)
                        Note("PC에서 실제 모델을 켜면 Mistral이 예시에 맞는 안내를 고르고 API 비용이 들 수 있어요. 금액은 PC가 계산해요.")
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
                            TextButton(onClick = { ask(topic) }, enabled = ready,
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
        LineItem("넷플릭스", value = won(NETFLIX), icon = payeeMark("넷플릭스"))
        LineItem("통신비", value = won(PHONE), icon = payeeMark("통신비"))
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
                pending -> "응답 확인 중…"
                turn.source == null -> "기기에서 계산한 예시"
                turn.mobile -> "Mistral 직접 응답 확인 · " + turn.source.label
                else -> turn.source.label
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
