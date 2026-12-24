package io.github.xkg4real.leap.concept

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.followup.Backup
import io.github.xkg4real.leap.followup.BackupFile
import io.github.xkg4real.leap.outside.OutsideAi
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val madeOn = DateTimeFormatter.ofPattern("yyyy년 M월 d일")

@Composable
internal fun DataScreen(c: Concept) {
    val s = c.state
    val journal = c.vm.journal
    var erasing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { c.vm.backup.reset() }
    Gap(24)
    Title("데이터 관리")
    Gap(12)
    Note("기록은 이 휴대폰에만 암호화해 저장해요. 앱을 지우거나 휴대폰을 바꾸면 함께 사라져요.")
    Gap(24)
    Section("저장한 내용")
    Gap(8)
    val saved = listOf(
        "구독과 고정비" to s.expenses.size, "입출금 일정" to s.bankPlans.size, "자산" to s.holdings.size, "목표" to s.goals.size,
        "점검 일정" to s.tasks.size, "맞춤 공간" to s.spaces.size, "해지 신청 기록" to s.records.size,
        "감지한 결제와 입출금" to journal.payments.size + journal.bankEvents.size,
    ).filter { it.second > 0 }
    if (saved.isEmpty()) Note("아직 저장한 기록이 없어요.")
    for ((name, count) in saved) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), color = ink, style = MaterialTheme.typography.bodyLarge)
            Text("${count}건", color = ink, style = MaterialTheme.typography.titleMedium)
        }
    }
    Gap(24)
    Section("백업")
    Gap(8)
    Note("비밀번호로 잠근 파일 하나에 기록을 담아요. 자동으로 백업하지 않고, 저장할 위치도 직접 골라요.")
    Gap(8)
    LineItem("백업 파일 만들기", "휴대폰을 바꾸기 전에", icon = "shield") { c.open(Page.BACKUP) }
    LineItem("백업에서 되살리기", "만들어 둔 파일 열기", icon = "history") { c.open(Page.RESTORE) }
    Gap(24)
    Section("모두 지우기")
    Gap(8)
    Note("저장한 기록과 감지 내역, 설정을 모두 지우고 처음 상태로 돌려요. 다른 곳에 저장한 백업 파일은 남아요.")
    Gap(4)
    TextAction("모든 기록 지우기", danger = true) { erasing = true }
    Problem(c.vm.backup.problem)
    if (erasing) EraseDialog(c.vm, saved.isNotEmpty()) { erasing = false }
    Gap(24)
}

@Composable
private fun EraseDialog(vm: ConceptModel, advise: Boolean, close: () -> Unit) {
    val outside = LocalContext.current.applicationContext is OutsideAi
    AlertDialog(onDismissRequest = close,
        title = { Text("모든 기록을 지울까요?") },
        text = {
            Text((if (outside) "외부 AI에 보낸 문장 목록도 함께 지워요. " else "") + "지우면 되돌릴 수 없고 앱이 바로 닫혀요." +
                if (advise) " 남겨 둘 기록이 있다면 먼저 백업 파일을 만드세요." else "")
        },
        confirmButton = { TextButton(onClick = { close(); vm.backup.eraseEverything() }) { Text("모두 지우기", color = danger) } },
        dismissButton = { TextButton(onClick = close) { Text("취소") } })
}

@Composable
private fun Problem(text: String?) {
    if (text == null) return
    Gap(12)
    Note(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, danger)
}

@Composable
private fun PasswordField(label: String, tag: String, value: String, shown: Boolean, problem: String? = null, last: Boolean = true, change: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(value, { if (it.length <= 100 && it.none(Char::isISOControl)) change(it) }, label = { Text(label) }, singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium, shape = RoundedCornerShape(16.dp),
        visualTransformation = if (shown) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false, imeAction = if (last) ImeAction.Done else ImeAction.Next),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }), isError = problem != null,
        modifier = Modifier.fillMaxWidth().testTag(tag).semantics { if (problem != null) error(problem) })
    if (problem != null) {
        Gap(6)
        Note(problem, color = danger)
    }
}

@Composable
internal fun BackupForm(c: Concept) {
    val backup = c.vm.backup
    val journal = c.vm.journal
    val found = journal.payments.size + journal.bankEvents.size
    var password by remember { mutableStateOf("") }
    var again by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    var detected by remember { mutableStateOf(false) }
    val place = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri == null) backup.reset()
        else backup.save(uri) {
            c.back()
            c.feedback("백업 파일을 저장했어요")
        }
    }
    val focus = LocalFocusManager.current
    Gap(24)
    Title("백업 만들기")
    Gap(12)
    Note("이 파일을 열 비밀번호를 정해 주세요. 잊으면 아무도 되찾아 줄 수 없으니 따로 적어 두세요.")
    Gap(20)
    PasswordField("비밀번호 (${BackupFile.MIN_PASSWORD}자 이상)", "backupPassword", password, shown, last = false) { password = it }
    Gap(12)
    PasswordField("비밀번호 확인", "backupAgain", again, shown,
        if (again.isNotEmpty() && !password.startsWith(again)) "위에 적은 비밀번호와 달라요." else null) { again = it }
    Gap(4)
    ToggleRow("비밀번호 보기", null, shown) { shown = it }
    if (found > 0) {
        Rule()
        ToggleRow("감지한 내역도 담기", "최근 90일의 결제처, 금액과 입출금 ${found}건", detected) { detected = it }
    }
    Gap(12)
    Note("LEAP은 이 파일을 어디에도 보내지 않아요. 드라이브 같은 클라우드 위치를 고르면 잠긴 파일이 그 서비스에 올라가요.")
    Problem(backup.problem)
    Gap(16)
    FixedAction {
        Primary(if (backup.busy) "잠그는 중이에요" else "저장할 위치 고르기", enabled = !backup.busy && password.length >= BackupFile.MIN_PASSWORD && password == again) {
            focus.clearFocus()
            backup.prepare(password, detected) {
                runCatching { place.launch("LEAP-${LocalDate.now()}.leapbackup") }
                    .onFailure { backup.problem = "파일을 저장할 앱을 열지 못했어요." }
            }
        }
    }
}

@Composable
internal fun RestoreScreen(c: Concept) {
    val s = c.state
    val current = s.expenses.size + s.bankPlans.size + s.holdings.size + s.goals.size + s.tasks.size + s.spaces.size + s.records.size
    LaunchedEffect(Unit) { c.vm.backup.reset() }
    Gap(24)
    Title("백업에서 되살리기")
    Gap(12)
    RestoreSteps(c.vm, if (current == 0) null else "지금 저장된 기록 ${current}건은 백업의 내용으로 바뀌어요.") { c.restore(it) }
    Gap(24)
}

/** 파일 고르기, 비밀번호, 내용 확인의 세 단계. 기록을 열지 못한 첫 화면에서도 쓴다. */
@Composable
private fun RestoreSteps(vm: ConceptModel, warning: String?, restore: (Backup) -> Unit) {
    val backup = vm.backup
    var password by remember(backup.file) { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    val open = rememberLauncherForActivityResult(OpenDocument()) { uri: Uri? -> if (uri != null) backup.pick(uri) }
    val focus = LocalFocusManager.current
    // 확장자를 모르는 파일 앱이 많아 모든 파일을 보여 주고, 고른 뒤에 LEAP 백업인지 확인한다.
    val pick = { runCatching { open.launch(arrayOf("*/*")) }.onFailure { backup.problem = "파일을 고를 앱을 열지 못했어요." }; Unit }
    val opened = backup.opened
    when {
        opened != null -> {
            val ledger = opened.ledger
            Section("${madeOn.format(Instant.ofEpochMilli(opened.madeAt).atZone(ZoneId.systemDefault()))}에 만든 백업")
            Gap(8)
            Note(listOf("구독과 고정비" to ledger.expenses.size, "입출금 일정" to ledger.bankPlans.size, "자산" to ledger.holdings.size, "목표" to ledger.goals.size,
                "점검 일정" to ledger.tasks.size, "맞춤 공간" to ledger.spaces.size, "해지 신청 기록" to ledger.records.size,
                "감지한 내역" to (opened.detected?.let { it.payments.size + it.bankEvents.size } ?: 0),
            ).filter { it.second > 0 }.joinToString(" · ") { "${it.first} ${it.second}건" }.ifEmpty { "담긴 기록이 없어요." })
            Gap(16)
            if (warning != null) {
                Note(warning, color = danger)
                Gap(8)
            }
            if (opened.detected != null) Note("감지한 내역은 이 휴대폰에 있는 내역과 합쳐요. 90일이 지난 내역은 되살리지 않아요.")
            Problem(backup.problem)
            Gap(20)
            Primary("이 백업으로 되살리기") { restore(opened) }
            Gap(8)
            Secondary("다른 파일 고르기") { backup.reset(); pick() }
        }
        backup.file != null -> {
            Note("백업을 만들 때 정한 비밀번호를 입력해 주세요.")
            Gap(16)
            CompositionLocalProvider(LocalSaveableStateRegistry provides null) {
                PasswordField("비밀번호", "restorePassword", password, shown) { password = it }
            }
            ToggleRow("비밀번호 보기", null, shown) { shown = it }
            Problem(backup.problem)
            Gap(16)
            Primary(if (backup.busy) "여는 중이에요" else "백업 열기", enabled = !backup.busy && password.isNotEmpty()) {
                focus.clearFocus()
                backup.unlock(password)
            }
            Gap(8)
            Secondary("다른 파일 고르기", enabled = !backup.busy) { pick() }
        }
        else -> {
            Note("LEAP에서 만든 .leapbackup 파일을 골라 주세요. 내용을 먼저 보여 드리고, 확인하기 전에는 아무것도 바꾸지 않아요.")
            Problem(backup.problem)
            Gap(20)
            Primary("백업 파일 고르기", enabled = !backup.busy) { pick() }
        }
    }
}

@Composable
internal fun LoadFailure(vm: ConceptModel) {
    var restoring by remember { mutableStateOf(false) }
    var erasing by remember { mutableStateOf(false) }
    val synthetic = LocalContext.current.applicationContext is SyntheticDemo
    vm.error?.let { message ->
        AlertDialog(onDismissRequest = { vm.error = null }, title = { Text("기록 확인") }, text = { Text(message) },
            confirmButton = { TextButton(onClick = { vm.error = null }) { Text("확인") } })
    }
    if (restoring) {
        Title("백업에서 되살리기")
        Gap(12)
        RestoreSteps(vm, "열 수 없는 지금 기록은 백업의 내용으로 바뀌어요.") { vm.restore(it) { } }
        Gap(8)
        TextAction("돌아가기") {
            vm.backup.reset()
            restoring = false
        }
        return
    }
    Title("기록을 열 수 없어요")
    Gap(12)
    Note("파일을 그대로 보존했어요. 기기 잠금과 저장 공간을 확인한 뒤 다시 시도하세요.")
    Gap(20)
    Primary("다시 시도") { vm.load() }
    Gap(8)
    if (!synthetic) Secondary("백업에서 되살리기") {
        vm.backup.reset()
        restoring = true
    }
    Gap(8)
    TextAction("모두 지우고 새로 시작", danger = true) { erasing = true }
    Problem(vm.backup.problem)
    if (erasing) EraseDialog(vm, advise = false) { erasing = false }
}
