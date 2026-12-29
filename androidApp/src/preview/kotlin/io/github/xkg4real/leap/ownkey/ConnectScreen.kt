package io.github.xkg4real.leap.ownkey

import android.content.ClipboardManager
import android.content.Intent
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentDataType
import androidx.compose.ui.autofill.FillableData
import androidx.compose.ui.autofill.createFromText
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.github.xkg4real.leap.assistant.ui.still
import io.github.xkg4real.leap.assistant.routedQuestion
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.outside.KeyLinks
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

/** 가린 문장이 어떤 모습인지 보여 주는 예. 실제로 가리는 규칙의 결과와 같은지 시험으로 확인한다. */
internal const val EXAMPLE = "월급 300만원 매달 25일"
internal const val EXAMPLE_MASKED = "월급 [금액1] 매달 [날짜1]"

/** 카드 화면의 아래 단추는 여백이 좁다. 하나씩 묻는 동안에는 위의 글과 맞춘다. */
private val EDGE = Modifier.padding(horizontal = 8.dp)

private const val NOT_KEPT = "키를 보관하지 못했어요. 지금은 쓸 수 있지만 앱을 떠난 지 10분 뒤에 지워요."

/** Keep a key field out of screenshots and screen sharing while it is on screen. */
@Composable
internal fun SecureWindow() {
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        val restore = window != null && window.attributes.flags and flag == 0
        if (restore) window.addFlags(flag)
        onDispose { if (restore) window.clearFlags(flag) }
    }
}

internal fun seconds(millis: Long) = String.format(Locale.KOREA, "%.1f초", millis / 1000.0)
internal fun dollars(cost: Double) = String.format(Locale.US, "$%.4f", cost)

/** 무엇이 나가고 무엇이 나가지 않는지 먼저 알리고 키를 받는다. */
@Composable
internal fun Connect(connection: OwnKeyConnection, models: List<VendorModel>, links: KeyLinks) {
    // 보관한 키를 확인하는 동안에는 키를 넣으라고 하지 않는다.
    if (!connection.ready) return
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun run(work: suspend () -> String?) {
        if (job != null) return
        problem = null
        job = scope.launch {
            problem = try {
                work()
            } catch (e: VendorException) {
                e.message
            } finally {
                job = null
            }
        }
    }
    val keep: (Boolean) -> Unit = { on ->
        run { if (connection.setKeeps(on)) null else if (on) NOT_KEPT else "보관한 키를 지우지 못했어요. 다시 꺼 주세요." }
    }
    val model = connection.model
    val asking = connection.asking
    // 다른 입력 화면과 왼쪽 끝을 맞춘다. 연결한 뒤의 화면은 카드 화면이라 여백이 좁다.
    if (model == null) Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) { KeyForm(connection, models, busy = job != null, problem, keep, links, ::run) }
    else if (asking != null) AiConsentScreen(connection, model, asking, busy = job != null, problem, links.showing, ::run) else {
        // 키를 넣던 자리는 화면 아래쪽이다. 연결됐다는 말이 바로 보이게 위로 올린다.
        val top = remember { BringIntoViewRequester() }
        LaunchedEffect(Unit) { top.bringIntoView() }
        Spacer(Modifier.fillMaxWidth().height(8.dp).bringIntoViewRequester(top))
        Connected(connection, model, busy = job != null, problem, keep, links, ::run)
        if (!connection.keeps) StuckKey(connection, busy = job != null, ::run)
        Gap(12)
        connection.agreed?.let { AgentPromise(model.company, it) } ?: Promise(model.company)
    }
    Gap(24)
}

/** 나가는 것과 나가지 않는 것. 키를 넣기 전에도, 연결한 뒤에도 볼 수 있다. */
@Composable
private fun Promise(company: String) = Panel(bottom = 20) {
    Section("한 문장씩, 가려서 보내요")
    Gap(14)
    Column(Modifier.fillMaxWidth().background(wash, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 14.dp).semantics(mergeDescendants = true) {}) {
        Note("내가 한 말")
        Text(EXAMPLE, color = ink, style = MaterialTheme.typography.titleMedium)
        Gap(10)
        Note("밖으로 나가는 말")
        Text(EXAMPLE_MASKED, color = blue, style = MaterialTheme.typography.titleMedium)
    }
    Fact("check", mint, "보내기를 누른 문장 하나만 나가요" to "금액과 날짜, 직접 지은 이름은 번호로 바꿔요. 넷플릭스 같은 서비스 이름은 그대로 나가요.")
    Fact("shield", mint, "결제 알림과 저장한 기록은 보내지 않아요" to "앞의 대화도 보내지 않아요. 연결한 뒤에 비서를 켜면 기록도 나가요. 켜기 전에 따로 물어요.")
    Straight(company)
}

/** 비서가 켜져 있을 때 나가는 것. */
@Composable
private fun AgentPromise(company: String, given: AiConsent) = Panel(bottom = 20) {
    Section("비서는 이런 것을 보내요")
    Fact("check", mint, "질문과 비서가 찾아본 기록이 나가요" to "기록의 이름과 금액, 날짜를 보내요. 비서와 나눈 앞의 말도 함께 보내요. 기록 전체를 한꺼번에 보내지는 않아요.")
    if (given.shops) Fact("check", mint, "결제한 곳의 이름도 나가요" to "알림에서 읽은 결제와 입출금을 한 건씩, 금액과 날짜까지 보내요.")
    else Fact("shield", mint, "결제한 곳의 이름은 보내지 않아요" to "알림에서 읽은 결제는 종류, 업종, 달마다 더한 금액만 보내요.")
    Fact("shield", mint, "알림 원문은 보내지 않아요" to "계좌번호, 카드번호, 비밀번호와 인증번호도 보내지 않아요.")
    Straight(company)
}

@Composable
private fun Straight(company: String) = Fact("external", blue, "${company}에 바로 보내요" to "미국 회사예요. LEAP 서버는 거치지 않아요.")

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

@Composable
private fun KeyForm(
    connection: OwnKeyConnection, models: List<VendorModel>, busy: Boolean, problem: String?, keep: (Boolean) -> Unit,
    links: KeyLinks, run: (suspend () -> String?) -> Unit,
) {
    SecureWindow()
    val model = connection.choice
    val step = if (model == null && connection.step == KeyStep.KEY) KeyStep.PICK else connection.step
    val still = LocalContext.current.still
    val first = remember { step }
    BackHandler(links.showing() && !busy && step != KeyStep.ABOUT) { connection.step = KeyStep.entries[step.ordinal - 1] }
    Gap(4)
    Progress(step.ordinal, KeyStep.entries.size, still)
    key(step) {
        // 다른 앱에서 키를 복사해 돌아왔을 때는 보던 자리가 그대로 있다.
        val lively = !still && step != first
        val heading = remember { FocusRequester() }
        Gap(24)
        if (connection.expired) {
            Panel(top = 14, bottom = 14) { Note("앱을 떠난 지 10분이 지나 키를 지웠어요. 다시 넣어 주세요.", color = ink) }
            Gap(16)
        }
        Heading(when (step) {
            KeyStep.ABOUT -> if (connection.agreed == null) "보내기를 누른 말만 실제 AI에게 맡겨요" else "키를 다시 넣으면 비서가 켜져요"
            KeyStep.PICK -> "어떤 AI를 쓸까요?"
            KeyStep.KEY -> "${model!!.company} API 키를 넣어 주세요"
        }, MaterialTheme.typography.headlineMedium, heading, Modifier.popIn(lively))
        LandOn(heading, null)
        Column(Modifier.fillMaxWidth().popIn(lively)) {
            when (step) {
                KeyStep.ABOUT -> About(connection, models, busy, links, run)
                KeyStep.PICK -> Pick(connection, models, lively)
                KeyStep.KEY -> Key(connection, model!!, busy, problem, keep, run)
            }
        }
    }
}

@Composable
private fun About(connection: OwnKeyConnection, models: List<VendorModel>, busy: Boolean, links: KeyLinks, run: (suspend () -> String?) -> Unit) {
    val given = connection.agreed
    Gap(10)
    Hint(if (given == null) "LEAP은 휴대폰 안에서 답해요. 못 알아들었거나 잘못 읽은 말을, 보내기를 누를 때만 본인 API 키로 맡겨요."
        else "전에 한 비서 동의가 남아 있어요. ${given.company} 키를 넣으면 다시 묻지 않고 켜요. 다른 회사를 고르면 새로 물어요.")
    Gap(18)
    if (given == null) Promise(models.joinToString("나 ") { it.company } + " 중 고른 곳") else {
        AgentPromise(given.company, given)
        Withdraw(connection, busy, run)
    }
    StuckKey(connection, busy, run)
    if (connection.requests > 0) {
        Gap(12)
        Panel { Usage(connection, links) }
    }
    FixedAction { Box(EDGE) { Primary("AI 고르기") { connection.step = KeyStep.PICK } } }
}

@Composable
private fun Pick(connection: OwnKeyConnection, models: List<VendorModel>, lively: Boolean) {
    Gap(10)
    Hint("AI를 만든 회사에서 받은 키가 있어야 해요. 이미 가입한 곳이 있으면 그 회사를 고르세요.")
    Gap(22)
    ChoiceTiles(models.map { Choice(it, it.name, note = it.company) }, connection.choice,
        Asking(enabled = true, answered = connection.choice != null, editing = false, lively, remember { FocusRequester() }) { connection.step = KeyStep.KEY }) {
        // 다른 회사의 키를 넣은 채로 넘어가지 않는다.
        if (it != connection.choice) connection.draft = ""
        connection.choice = it
    }
}

/** 키를 만드는 화면. 가입하지 않았으면 회사가 가입부터 안내한다. */
private val VendorModel.keyPage get() = if (company == "OpenAI") "https://platform.openai.com/api-keys" else "https://platform.claude.com/settings/keys"

@Composable
private fun Key(
    connection: OwnKeyConnection, model: VendorModel, busy: Boolean, problem: String?, keep: (Boolean) -> Unit, run: (suspend () -> String?) -> Unit,
) {
    var mistake by remember { mutableStateOf<String?>(null) }
    val focus = LocalFocusManager.current
    val keys = LocalSoftwareKeyboardController.current
    val context = LocalContext.current
    fun connect() {
        val key = cleanKey(connection.draft)
        if (key.isEmpty() || busy) return
        focus.clearFocus()
        keys?.hide() // 자리만 비우면 글자판이 남아 다음에 뜨는 동의 화면을 가리는 휴대폰이 있다.
        mistake = keyProblem(model, key)
        if (mistake == null) run {
            val wanted = connection.keeps
            connection.connect(model, key)
            if (wanted && !connection.keeps) NOT_KEPT else null
        }
    }
    Gap(10)
    Hint("AI를 쓸 때 내는 비밀번호 같은 글자예요. ${if (model.company == "OpenAI") "ChatGPT" else "Claude"} 구독과는 별도이고, 충전한 돈에서 쓴 만큼 빠져요.")
    Gap(20)
    Panel(bottom = 16) {
        val write: (String) -> Unit = {
            connection.draft = it.take(4_096)
            mistake = null
        }
        KeyField(connection.draft, model, enabled = !busy, mistake, onDone = ::connect, write) {
            val copied = context.getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.text
            if (copied.isNullOrBlank()) mistake = "복사한 글이 없어요. ${model.company} 사이트에서 키를 복사해 주세요."
            else write(copied.toString())
        }
        (mistake ?: problem)?.let {
            Gap(8)
            Alert(it)
        }
        Gap(12)
        Secondary("${model.company} 키 만드는 곳 열기", enabled = !busy) {
            val page = Intent(Intent.ACTION_VIEW, model.keyPage.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)
            if (runCatching { context.startActivity(page) }.isFailure) mistake = "링크를 열 수 없어요. 인터넷 앱에서 ${model.keyPage.removePrefix("https://")}를 열어 주세요."
        }
        Gap(8)
        Hint("키를 만들고 복사한 뒤 돌아와 붙여넣으세요. 한 달에 쓸 돈의 한도를 작게 정해 두면 안전해요.")
        Gap(8)
        Rule()
        KeepRow(connection, enabled = !busy, keep)
        StuckKey(connection, busy, run)
    }
    Gap(12)
    Hint("연결할 때 앱이 정한 문장 하나를 보내 확인해요. $0.001보다 적게 들어요." +
        if (connection.agreed?.company == model.company) " 연결하면 전에 동의한 비서도 다시 켜져요." else "")
    FixedAction {
        Box(EDGE) { Primary(if (busy) "키를 확인하고 있어요" else "연결하기", enabled = !busy && connection.draft.isNotBlank()) { connect() } }
    }
}

@Composable
private fun KeyField(value: String, model: VendorModel, enabled: Boolean, mistake: String?, onDone: () -> Unit, change: (String) -> Unit, paste: () -> Unit) = TextField(
    value = value, onValueChange = change, enabled = enabled, singleLine = true, isError = mistake != null,
    modifier = Modifier.fillMaxWidth().testTag("vendor-key").semantics {
        contentDescription = "${model.company} API 키"
        // 자동 완성은 FLAG_SECURE로 막히지 않는다. 그대로 두면 키가 비밀번호로 넘어가 다른 앱이 저장하겠다고 물을 수 있다.
        contentDataType = ContentDataType.None
        FillableData.createFromText("")?.let { fillableData = it }
        if (mistake != null) error(mistake)
    },
    placeholder = { Text("${model.prefix}로 시작하는 키") },
    // 키는 길고 뜻이 없는 글자라 손으로 적는 사람이 거의 없다.
    trailingIcon = if (value.isEmpty()) ({ Box(Modifier.padding(end = 4.dp)) { TextAction("붙여넣기", accessibilityLabel = "복사한 키 붙여넣기") { paste() } } }) else null,
    textStyle = MaterialTheme.typography.titleMedium, shape = RoundedCornerShape(16.dp),
    colors = TextFieldDefaults.colors(
        focusedContainerColor = wash, unfocusedContainerColor = wash, disabledContainerColor = wash, errorContainerColor = wash,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent, disabledIndicatorColor = Color.Transparent, errorIndicatorColor = Color.Transparent,
    ),
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = ImeAction.Done),
    keyboardActions = KeyboardActions(onDone = { onDone() }),
    visualTransformation = PasswordVisualTransformation(),
)

@Composable
private fun KeepRow(connection: OwnKeyConnection, enabled: Boolean, keep: (Boolean) -> Unit) =
    ToggleRow("이 휴대폰에 키 보관", if (!connection.keeps) "꺼 두면 앱을 떠난 지 10분 뒤에 키를 지워요."
        else "암호화해 두고, 앱을 다시 켜도 연결돼요. 백업에는 담지 않아요." + if (connection.agreed?.daily == true) " 끄면 매일 먼저 살펴보기도 꺼져요." else "",
        connection.keeps) { if (enabled) keep(it) }

/** 열 수 없는 키는 없는 것으로 보고, 지울 길만 남긴다. */
@Composable
private fun StuckKey(connection: OwnKeyConnection, busy: Boolean, run: (suspend () -> String?) -> Unit) {
    if (!connection.stuck) return
    Gap(8)
    Alert("전에 보관한 키를 열거나 지우지 못했어요. 지운 뒤 새 키를 넣어 주세요.")
    TextAction("보관한 키 지우기", danger = true, flush = true) {
        if (!busy) run { if (connection.wipe()) null else "키를 지우지 못했어요. 데이터 관리의 ‘모든 기록 지우기’로는 지울 수 있어요." }
    }
}

@Composable
private fun Usage(connection: OwnKeyConnection, links: KeyLinks) {
    val unknown = if (connection.unpriced > 0) " · ${connection.unpriced}번은 요금을 알 수 없음" else ""
    LineItem("지금까지 쓴 요금", "앱을 켠 뒤 ${connection.requests}번 · 정가로 계산한 값$unknown", value = "약 ${dollars(connection.cost)}")
    LineItem(SENT_TITLE, "언제, 어디로 보냈는지 확인") { links.sent() }
}

@Composable
private fun Connected(
    connection: OwnKeyConnection, model: VendorModel, busy: Boolean, problem: String?, keep: (Boolean) -> Unit, links: KeyLinks,
    run: (suspend () -> String?) -> Unit,
) {
    val given = connection.agreed
    Panel(bottom = 8) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Symbol("done", 24, mint)
            Gap(8)
            Section("${model.name} 연결됨", Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        Gap(8)
        Note(if (given == null) "LEAP이 못 알아들은 말에는 보낼 문장과 ‘이 문장 보내기’가 함께 나와요. 잘못 읽었으면 답 아래의 ‘외부 AI로 읽기’를 눌러 주세요. 보내기를 누르지 않으면 나가지 않아요."
            else "LEAP AI에서 물으면 비서가 기록을 찾아보고 답해요. 물을 때마다 찾아본 기록을 ${model.company}에 보내요.")
        connection.check?.let { check ->
            Gap(8)
            Note("시험 삼아 보낸 “$CHECK_QUESTION”를 " + (check.value?.let(::routedQuestion)?.let { "“$it”로 ${seconds(check.millis)} 만에 알아들었어요." } ?: "알아듣지 못했어요."))
        }
        Gap(8)
        Rule()
        Usage(connection, links)
        Rule()
        KeepRow(connection, enabled = !busy, keep)
        problem?.let { Alert(it) }
        TextAction("연결 끊기", danger = true, flush = true) {
            if (!busy) run { if (connection.disconnect()) null else "연결은 끊었지만 보관한 키를 지우지 못했어요. 아래에서 다시 지워 주세요." }
        }
    }
    Gap(12)
    SecretaryPanel(connection, model, busy, run)
    Gap(12)
    Panel {
        LineItem("예시 내역으로 연습하기", "내 기록 대신 가상 내역으로 대화해요") { links.example() }
        LineItem("시험 문제로 채점하기", "AI가 얼마나 잘 알아듣는지 점수를 봐요") { links.exam() }
    }
    FixedAction { Primary("내 기록으로 대화하기", enabled = !busy) { links.ask() } }
}
