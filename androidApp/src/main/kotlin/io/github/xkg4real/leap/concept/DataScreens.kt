package io.github.xkg4real.leap.concept

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.ui.PressText
import io.github.xkg4real.leap.followup.Backup
import io.github.xkg4real.leap.followup.BackupFile
import io.github.xkg4real.leap.followup.RecordCount
import io.github.xkg4real.leap.followup.counts
import io.github.xkg4real.leap.outside.OutsideAi
import io.github.xkg4real.leap.outside.OwnKeyAi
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
    Title("저장한 기록을 관리해요")
    Gap(12)
    Note("기록은 이 휴대폰에만 암호화해 저장해요. 앱을 지우거나 휴대폰을 바꾸면 함께 사라져요." +
        outsideAi?.secretary?.let { " 비서가 찾아본 기록은 ${it.company}에 보내요." }.orEmpty())
    Gap(24)
    Section("저장한 내용")
    Gap(8)
    val saved = s.counts(RecordCount("감지한 결제와 입출금", journal.payments.size + journal.bankEvents.size))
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
    LineItem("백업 파일 만들기", "휴대폰을 바꾸기 전에", icon = "lock") { c.open(Page.BACKUP) }
    LineItem("백업에서 되살리기", "만들어 둔 파일 열기", icon = "history") { c.open(Page.RESTORE) }
    Gap(24)
    Section("모두 지우기")
    Gap(8)
    Note("저장한 기록과 감지 내역, 설정을 모두 지우고 처음 상태로 돌려요. 다른 곳에 저장한 백업 파일은 남아요.")
    Gap(4)
    TextAction("모든 기록 지우기", danger = true, flush = true) { erasing = true }
    Problem(c.vm.backup.problem)
    if (erasing) EraseDialog(c.vm, saved.isNotEmpty()) { erasing = false }
    Gap(24)
}

@Composable
private fun EraseDialog(vm: ConceptModel, advise: Boolean, close: () -> Unit) {
    val app = LocalContext.current.applicationContext
    AlertDialog(onDismissRequest = close, containerColor = paper,
        title = { Section("모든 기록을 지울까요?") },
        text = {
            Note((if (app is OwnKeyAi) "외부 AI에 보낸 내역과 보관한 키${if (app.secretary == null) "" else ", 비서 동의"}도 함께 지워요. "
                else if (app is OutsideAi) "외부 AI에 보낸 내역${if (app.secretary == null) "" else "과 비서 동의"}도 함께 지워요. " else "") + "지우면 되돌릴 수 없고 앱이 바로 닫혀요." +
                if (advise) " 남겨 둘 기록이 있다면 먼저 백업 파일을 만드세요." else "")
        },
        confirmButton = { TextAction("모두 지우기", danger = true) { close(); vm.backup.eraseEverything() } },
        dismissButton = { TextAction("취소", onClick = close) })
}

@Composable
private fun Problem(text: String?) {
    if (text == null) return
    Gap(12)
    Note(text, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, danger)
}

/** 백업 파일의 비밀번호와 담을 내용을 하나씩 묻고, 마지막에 저장할 위치를 고른다. */
@Composable
internal fun BackupForm(c: Concept) {
    val backup = c.vm.backup
    val journal = c.vm.journal
    val found = journal.payments.size + journal.bankEvents.size
    val d = remember(c.route) { c.route.draft.backup ?: BackupDraft().also { c.route.draft.backup = it } }
    val place = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri: Uri? ->
        if (uri == null) backup.reset()
        else backup.save(uri) {
            c.back()
            c.done("백업 파일을 저장했어요")
        }
    }
    val long = { d.password.value.length >= BackupFile.MIN_PASSWORD }
    val same = { long() && d.password.value == d.again.value }
    StepFlow(c, d.steps, {
        listOfNotNull(
            Question("password", "파일을 열 비밀번호를 정해 주세요", "비밀번호", "정했어요".takeIf { long() }, ready = long,
                action = "다음", typing = true, holds = listOf(d.password)) { asking ->
                SecretField(d.password.value, { d.password.value = it }, "비밀번호", "${BackupFile.MIN_PASSWORD}자 이상", "backupPassword", asking, null,
                    "${BackupFile.MIN_PASSWORD}자 이상이에요. 잊으면 아무도 되찾아 줄 수 없으니 따로 적어 두세요.")
            },
            // 맞는지 확인만 하는 질문이라 답한 줄로 남기지 않는다. 비밀번호를 고치면 다시 묻는다.
            Question("again", "비밀번호를\n한 번 더 적어 주세요", "한 번 더", null, ready = same,
                action = "다음", typing = true, holds = listOf(d.again), listed = false) { asking ->
                SecretField(d.again.value, { d.again.value = it }, "비밀번호 한 번 더", "같은 비밀번호", "backupAgain", asking,
                    if (d.password.value.startsWith(d.again.value)) null else "앞에 적은 비밀번호와 달라요.", "잘못 적은 채로 잠그지 않게 확인해요.")
            },
            if (found == 0) null else Question("detected", "무엇을 담을까요?", "담을 내용", if (d.detected.value) "감지한 내역까지" else "직접 적은 기록만",
                holds = listOf(d.detected)) { asking ->
                ChoiceTiles(listOf(Choice(false, "직접 적은 기록만", "receipt", "정기지출, 자산, 목표 등"),
                    Choice(true, "감지한 내역까지", "detect", "최근 90일의 결제처, 금액과 입출금 ${found}건")), d.detected.value, asking) { d.detected.value = it }
            },
        )
    }, Saving(if (backup.busy) "잠그는 중이에요" else "저장할 위치 고르기", { !backup.busy && same() }) {
        backup.prepare(d.password.value, d.detected.value) {
            runCatching { place.launch("LEAP-${LocalDate.now()}.leapbackup") }
                .onFailure { backup.problem = "파일을 저장할 앱을 열지 못했어요." }
        }
    }, "이대로 백업할까요?", "lock", "LEAP 백업 파일", "비밀번호로 잠근 파일 하나예요") {
        Gap(14)
        Hint("LEAP은 이 파일을 어디에도 보내지 않아요. 드라이브 같은 클라우드 위치를 고르면 잠긴 파일이 그 서비스에 올라가요.")
        Problem(backup.problem)
    }
}

@Composable
internal fun RestoreScreen(c: Concept) {
    val s = c.state
    val current = s.expenses.size + s.bankPlans.size + s.holdings.size + s.goals.size + s.tasks.size + s.spaces.size + s.records.size
    LaunchedEffect(Unit) { c.vm.backup.reset() }
    Gap(24)
    Title("어떤 백업으로 되살릴까요?")
    Gap(12)
    RestoreSteps(c.vm, if (current == 0) null else "지금 저장된 기록 ${current}건은 백업의 내용으로 바뀌어요.") { c.restore(it) }
    Gap(24)
}

/** 파일 고르기, 비밀번호, 내용 확인의 세 단계. 기록을 열지 못한 첫 화면에서도 쓴다. */
@Composable
private fun RestoreSteps(vm: ConceptModel, warning: String?, restore: (Backup) -> Unit) {
    val backup = vm.backup
    var password by remember(backup.file) { mutableStateOf("") }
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
            Note(ledger.counts(RecordCount("감지한 내역", opened.detected?.let { it.payments.size + it.bankEvents.size } ?: 0))
                .joinToString(" · ") { "${it.name} ${it.count}건" }.ifEmpty { "담긴 기록이 없어요." })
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
            Gap(20)
            val asking = remember { Asking(true, true, true, false, FocusRequester()) { focus.clearFocus() } }
            SecretField(password, { password = it }, "비밀번호", "비밀번호", "restorePassword", asking, null, null)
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
    vm.error?.let { message ->
        AlertDialog(onDismissRequest = { vm.error = null }, title = { Text("기록 확인") }, text = { Text(message) },
            confirmButton = { PressText({ vm.error = null }) { Text("확인") } })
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
    Secondary("백업에서 되살리기") {
        vm.backup.reset()
        restoring = true
    }
    Gap(8)
    TextAction("모두 지우고 새로 시작", danger = true) { erasing = true }
    Problem(vm.backup.problem)
    if (erasing) EraseDialog(vm, advise = false) { erasing = false }
}
