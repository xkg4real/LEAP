package io.github.xkg4real.leap.pilot

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.concept.*
import io.github.xkg4real.leap.secretary.Alert
import io.github.xkg4real.leap.secretary.Fact

/** 동의 화면에서 제목과 단추를 뺀 글 전부. 동의하면 이대로 남기므로, 한 글자라도 고치면 다시 묻는다. */
internal object PilotTerms {
    const val opening = "지금은 해지 화면까지만 열어 드려요. 동의하면 LEAP이 정해 둔 순서대로 해지 버튼까지 눌러요. 다른 앱의 버튼을 누르려면 휴대폰의 접근성 권한이 필요해요."
    val does = listOf(
        "해지하는 앱의 화면만 읽어요" to "카드에서 ‘해지하기’를 누른 그 구독만, 해지가 끝날 때까지만 읽어요. 화면의 글에서 버튼과 구독의 이름, 할인 제안, 해지됐다는 글을 찾아요. 웹이면 공식 사이트인지 주소도 봐요. 다른 앱이 앞에 나오면 앱 이름만 확인하고 화면의 글은 읽지 않아요.",
        "정해 둔 버튼만 눌러요" to "글이 똑같은 버튼만 눌러요. 결제하거나 요금제를 바꾸거나 계정을 지우는 버튼은 누르지 않아요. AI가 버튼을 고르지 않아요. 시험 중인 순서는 마지막 버튼 앞에서 한 번 더 물어요.",
    )
    val keeps = listOf(
        "저장하거나 보내지 않아요" to "화면의 글은 휴대폰에도 남기지 않아요. LEAP AI와 외부 AI에도 보내지 않아요.",
        "비밀번호는 읽지 않아요" to "비밀번호 칸이 나오면 화면을 읽지 않고, 직접 로그인할 때까지 기다려요.",
        "끝나면 스스로 꺼요" to "해지를 마치거나 멈추면 권한을 꺼요. 켜 두고 ${IDLE_MILLIS / 60_000}분 동안 해지를 시작하지 않아도 꺼요. 다음에 해지할 때는 다시 켜야 해요.",
    )
    val care = "은행 앱이 막을 수 있어요" to "접근성 권한을 켠 앱이 있으면 은행이나 결제 앱이 위험하다고 보고 열리지 않을 수 있어요. 해지하는 동안에는 은행 앱을 쓰지 말아 주세요."
    val rest = "동의하지 않아도 괜찮아요" to "지금처럼 해지 화면을 열어 드리고 버튼은 직접 눌러요. 동의한 뒤에도 이 화면에서 거둘 수 있어요."
    val facts = does + keeps + care + rest
    val text = opening + facts.joinToString("") { (title, body) -> "\n$title: $body" }
}

/** 접근성 권한을 받기 전에 무엇을 보고 누르는지 알리고 직접 동의를 받는다. 뒤로 가거나 ‘나중에’를 누르면 아무것도 바뀌지 않는다. */
@Composable
internal fun PilotConsentScreen(pilot: Pilot, done: () -> Unit) {
    // 설정에서 켜고 돌아오면 보던 카드로 바로 이어진다. 이미 켠 채로 열었으면 그대로 둔다.
    val before = remember { pilot.ready }
    LaunchedEffect(pilot.ready) { if (pilot.ready && !before) done() }
    key(pilot.agreed, pilot.ready) {
        if (!pilot.agreed) Terms(pilot, done) else if (!pilot.ready) Access(pilot, done) else Ready(pilot, done)
        Gap(24)
    }
}

@Composable
private fun Top(title: String, opening: String) = Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
    val heading = remember { FocusRequester() }
    Gap(16)
    Heading(title, MaterialTheme.typography.headlineMedium, heading)
    LandOn(heading, null)
    Gap(10)
    Hint(opening)
    Gap(18)
}

@Composable
private fun Terms(pilot: Pilot, done: () -> Unit) {
    Top("해지 버튼까지 대신 누를까요?", PilotTerms.opening)
    Panel(top = 4, bottom = 20) { for (fact in PilotTerms.does) Fact("check", blue, fact) }
    Gap(12)
    Panel(top = 4, bottom = 20) { for (fact in PilotTerms.keeps) Fact("shield", mint, fact) }
    Gap(12)
    Panel(top = 4, bottom = 20) {
        Fact("bell", amber, PilotTerms.care)
        Fact("check", mint, PilotTerms.rest)
    }
    Buttons("동의", pilot::agree, "나중에", done)
}

/** 권한은 앱이 켤 수 없다. 휴대폰 설정에서 사용자가 켠다. */
@Composable
private fun Access(pilot: Pilot, done: () -> Unit) {
    val context = LocalContext.current
    var problem by remember { mutableStateOf<String?>(null) }
    val open = { screen: Intent, missing: String -> problem = if (runCatching { context.startActivity(screen) }.isSuccess) null else missing }
    val service = stringResource(R.string.pilot_label)
    Top("휴대폰 설정에서 켜 주세요", "동의했어요. 이제 접근성 권한만 켜면 돼요. 권한은 Android 설정에서 직접 켜야 해요.")
    Panel(bottom = 20) {
        Section("켜는 순서")
        Numbered(listOf("아래의 ‘접근성 설정 열기’를 눌러 주세요.", "‘설치된 앱’이나 ‘다운로드한 앱’에서 ‘$service’를 골라 켜 주세요.", "LEAP으로 돌아오면 이어서 할 수 있어요."))
        Gap(14)
        Hint("켤 때 Android가 화면을 보고 조작하는 권한이라고 알려요. 권한은 넓지만 LEAP은 해지하는 동안 그 앱의 화면에서만 써요.")
    }
    if (Build.VERSION.SDK_INT >= 33) {
        Gap(12)
        Panel(bottom = 20) {
            Section("‘제한된 설정’이라고 나오나요?")
            Gap(8)
            Hint("스토어 밖에서 받은 앱은 Android가 한 번 더 막아요. 직접 받아 설치한 LEAP이 맞을 때만 허용해 주세요.")
            Numbered(listOf("휴대폰 설정에서 ‘앱’을 열고 ‘${stringResource(R.string.app_name)}’을 골라 주세요.", "오른쪽 위의 메뉴를 열고 ‘제한된 설정 허용’을 눌러 주세요.", "접근성 설정으로 돌아가 다시 켜 주세요."))
            Gap(14)
            Secondary("LEAP 앱 정보 열기") {
                open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null)), "휴대폰 설정에서 ‘앱’을 열어 주세요.")
            }
            Gap(10)
            Hint("메뉴가 없으면 이 휴대폰에서는 켤 수 없어요. 휴대폰의 보안 기능은 끄지 말고, 해지 화면을 열어 직접 눌러 주세요.")
        }
    }
    Gap(4)
    Withdraw(pilot)
    Buttons("접근성 설정 열기", { open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "휴대폰 설정에서 ‘접근성’을 검색해 주세요.") }, "나중에", done, problem)
}

@Composable
private fun Ready(pilot: Pilot, done: () -> Unit) {
    Top("해지 버튼까지 누를 준비가 됐어요", "카드에서 ‘해지하기’를 누르면 시작해요. ${IDLE_MILLIS / 60_000}분 동안 시작하지 않으면 권한을 스스로 꺼요.")
    Withdraw(pilot)
    Buttons("이어서 하기", done)
}

@Composable
private fun Withdraw(pilot: Pilot) = Box(Modifier.padding(horizontal = 12.dp)) { TextAction("동의 거두기", danger = true, flush = true, onClick = pilot::withdraw) }

@Composable
private fun Numbered(steps: List<String>) = steps.forEachIndexed { index, step ->
    Gap(14)
    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("${index + 1}", color = blue, style = MaterialTheme.typography.titleMedium)
        Text(step, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Buttons(yes: String, onYes: () -> Unit, no: String? = null, onNo: () -> Unit = {}, problem: String? = null) = FixedAction {
    Column {
        if (problem != null) {
            Alert(problem)
            Gap(8)
        }
        Primary(yes, onClick = onYes)
        if (no != null) {
            Gap(8)
            Secondary(no, onClick = onNo)
        }
    }
}
