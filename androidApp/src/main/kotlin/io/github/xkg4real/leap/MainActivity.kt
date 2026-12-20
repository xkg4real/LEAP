package io.github.xkg4real.leap

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import io.github.xkg4real.leap.collect.CollectMode
import io.github.xkg4real.leap.collect.CollectRecord
import io.github.xkg4real.leap.collect.CollectStore
import io.github.xkg4real.leap.collect.RecordView
import io.github.xkg4real.leap.collect.SenderMatch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val EXPORT_FILE_NAME = "leap-records.jsonl"
private const val RECENT_LIMIT = 50

/**
 * 수집 시험 화면입니다. 알림 접근 상태를 보여 주고, 기록할 앱을 고르고, 모인 기록을 확인합니다.
 */
class MainActivity : ComponentActivity() {

    /** 화면이 다시 앞으로 올 때마다 올라갑니다. 설정에서 돌아왔을 때 허용 상태를 다시 읽기 위해서입니다. */
    private var resumeCount by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    CollectScreen(resumeCount = resumeCount)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeCount++
    }
}

@Composable
private fun CollectScreen(resumeCount: Int) {
    val context = LocalContext.current
    val store = remember { CollectStore.get(context) }

    // 기록이나 설정이 바뀔 때마다 올라가서, 이 값을 읽는 부분이 다시 그려집니다.
    var storeChanges by remember { mutableIntStateOf(0) }
    DisposableEffect(store) {
        val listener: () -> Unit = { storeChanges++ }
        store.addListener(listener)
        onDispose { store.removeListener(listener) }
    }

    val accessGranted = remember(resumeCount) {
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
    }
    var showApps by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .safeDrawingPadding()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(text = "LEAP 수집 시험", style = MaterialTheme.typography.headlineSmall)
        StatusPanel(store = store, accessGranted = accessGranted, storeChanges = storeChanges)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TabButton(label = "기록", selected = !showApps, onClick = { showApps = false })
            TabButton(label = "앱 선택", selected = showApps, onClick = { showApps = true })
        }
        if (showApps) {
            AppList(store = store, resumeCount = resumeCount, storeChanges = storeChanges)
        } else {
            RecordList(store = store, storeChanges = storeChanges)
        }
    }
}

@Composable
private fun StatusPanel(store: CollectStore, accessGranted: Boolean, storeChanges: Int) {
    val context = LocalContext.current
    val count = remember(storeChanges) { store.notificationCount() }
    val chosen = remember(storeChanges) { store.modes().size }
    val lastEvent = remember(storeChanges) { store.lastEvent() }
    var confirmClear by remember { mutableStateOf(false) }
    var confirmExport by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    // 원문 내보내기는 수집 시험용 디버그 빌드에만 둔다. 출시 빌드에는 버튼이 없다.
    val canExport = remember { isDebuggable(context) }

    val exportLauncher = rememberLauncherForActivityResult(CreateLocalDocument()) { uri ->
        if (uri != null) {
            val done = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { store.exportTo(it) } != null
            }.getOrDefault(false)
            message = if (done) "기록을 내보냈습니다." else "내보내지 못했습니다."
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(text = if (accessGranted) "알림 접근: 허용됨" else "알림 접근: 꺼져 있음")
        Text(text = "수집 서비스: " + describeService(lastEvent))
        Text(text = "기록 ${count}건 · 고른 앱 ${chosen}개")
        Button(onClick = { openNotificationAccessSettings(context) }) {
            Text(text = "알림 접근 설정 열기")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (canExport) {
                OutlinedButton(onClick = { confirmExport = true }, enabled = count > 0) {
                    Text(text = "내보내기")
                }
            }
            OutlinedButton(onClick = { confirmClear = true }, enabled = count > 0) {
                Text(text = "기록 지우기")
            }
        }
        message?.let { Text(text = it) }
    }

    if (confirmExport) {
        AlertDialog(
            onDismissRequest = { confirmExport = false },
            title = { Text(text = "결제 알림 원문을 내보냅니다") },
            text = {
                Text(
                    text = "암호화되지 않은 파일입니다. 휴대폰 안 (내 파일, 다운로드)에만 저장하고, " +
                        "클라우드나 메신저로 보내지 마세요. 대조가 끝나면 휴대폰과 컴퓨터 양쪽에서 지우세요.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmExport = false
                        exportLauncher.launch(EXPORT_FILE_NAME)
                    },
                ) {
                    Text(text = "저장 위치 고르기")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmExport = false }) {
                    Text(text = "취소")
                }
            },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(text = "기록을 모두 지울까요?") },
            text = {
                Text(text = "기기 안의 수집 기록 ${count}건이 지워지고 되돌릴 수 없습니다. 필요하면 먼저 내보내세요.")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        store.clearRecords()
                        confirmClear = false
                        message = "기록을 지웠습니다."
                    },
                ) {
                    Text(text = "지우기")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(text = "취소")
                }
            },
        )
    }
}

@Composable
private fun TabButton(label: String, selected: Boolean, onClick: () -> Unit) {
    if (selected) {
        Button(onClick = onClick) { Text(text = label) }
    } else {
        OutlinedButton(onClick = onClick) { Text(text = label) }
    }
}

@Composable
private fun RecordList(store: CollectStore, storeChanges: Int) {
    val records = remember(storeChanges) { store.recent(RECENT_LIMIT) }
    if (records.isEmpty()) {
        Text(text = "아직 기록이 없습니다. \"앱 선택\"에서 기록할 앱을 고르세요.")
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(records) { record -> RecordRow(record = record) }
    }
}

@Composable
private fun RecordRow(record: RecordView) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        if (record.kind == CollectRecord.KIND_EVENT) {
            Text(
                text = formatTime(record.atEpochMillis) + " · 수집 서비스 " + eventLabel(record.eventType),
                style = MaterialTheme.typography.labelMedium,
            )
        } else {
            Text(
                text = formatTime(record.atEpochMillis) + " · " + (record.app ?: ""),
                style = MaterialTheme.typography.labelMedium,
            )
            record.title?.let { Text(text = it, style = MaterialTheme.typography.titleSmall) }
            record.body?.let { Text(text = it) }
            if (record.amountsWon.isNotEmpty()) {
                Text(
                    text = "금액 후보: " + record.amountsWon.joinToString { "${it}원" },
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        HorizontalDivider()
    }
}

private data class AppEntry(val packageName: String, val label: String)

@Composable
private fun AppList(store: CollectStore, resumeCount: Int, storeChanges: Int) {
    // 고르는 동안 줄이 움직이지 않도록 순서는 화면에 들어올 때 한 번만 정합니다.
    val ordered = remember(resumeCount) { orderedApps(store) }
    val modes = remember(storeChanges) { store.modes() }
    val seen = remember(storeChanges) { store.seenCounts() }
    val skipped = remember(storeChanges) { store.skippedCounts() }
    var query by remember { mutableStateOf("") }

    val visible = ordered.filter {
        query.isBlank() ||
            it.label.contains(query, ignoreCase = true) ||
            it.packageName.contains(query, ignoreCase = true)
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = "보낸 곳 지정: 적어 둔 보낸 곳 (문자 발신 번호나 이름, 알림톡 채널 이름)에서 온 알림만 기록합니다. " +
                "문자 앱이나 메신저처럼 개인 대화가 섞이는 앱에 쓰세요.\n" +
                "전부: 그 앱의 알림을 모두 기록합니다. 카드사 앱, 증권 앱처럼 금융 알림만 보내는 앱에 쓰세요.\n" +
                "고르지 않은 앱의 알림은 내용을 읽지 않고 건수만 셉니다. 목록에는 알림을 보낸 적이 있는 앱만 나옵니다.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (ordered.isEmpty()) {
            Text(text = "아직 알림을 보낸 앱이 없습니다. 알림 접근을 허용한 뒤 알림이 오면 여기에 나타납니다.")
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(text = "앱 이름 검색") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        LazyColumn {
            items(visible, key = { it.packageName }) { entry ->
                AppRow(
                    entry = entry,
                    mode = modes[entry.packageName],
                    senders = remember(storeChanges) { store.sendersOf(entry.packageName) },
                    seen = seen[entry.packageName] ?: 0,
                    skipped = skipped[entry.packageName] ?: 0,
                    onModeChange = { store.setMode(entry.packageName, it) },
                    onSendersChange = { store.setSenders(entry.packageName, it) },
                )
            }
        }
    }
}

@Composable
private fun AppRow(
    entry: AppEntry,
    mode: CollectMode?,
    senders: Set<String>,
    seen: Int,
    skipped: Int,
    onModeChange: (CollectMode?) -> Unit,
    onSendersChange: (Set<String>) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Text(text = entry.label, style = MaterialTheme.typography.titleSmall)
        Text(
            text = "${entry.packageName} · 알림 ${seen}건 · 건너뜀 ${skipped}건",
            style = MaterialTheme.typography.labelSmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            ModeOption(label = "기록 안 함", selected = mode == null, onClick = { onModeChange(null) })
            ModeOption(
                label = "보낸 곳 지정",
                selected = mode == CollectMode.SENDERS,
                onClick = { onModeChange(CollectMode.SENDERS) },
            )
            ModeOption(label = "전부", selected = mode == CollectMode.ALL, onClick = { onModeChange(CollectMode.ALL) })
        }
        if (mode == CollectMode.SENDERS) {
            SenderEditor(senders = senders, onSave = onSendersChange)
        }
        HorizontalDivider()
    }
}

/** 보낸 곳 목록을 쉼표나 줄바꿈으로 나눠 적습니다. 알림 제목과 똑같은 것만 기록합니다. */
@Composable
private fun SenderEditor(senders: Set<String>, onSave: (Set<String>) -> Unit) {
    var text by remember(senders) { mutableStateOf(senders.joinToString(", ")) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text(text = "보낸 곳 (쉼표로 구분)") },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { onSave(SenderMatch.parseList(text)) }) {
                Text(text = "저장")
            }
            Text(
                text = if (senders.isEmpty()) "지정한 곳이 없어 아무것도 기록하지 않습니다." else "지정 ${senders.size}곳",
                style = MaterialTheme.typography.labelSmall,
            )
        }
    }
}

@Composable
private fun ModeOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected = selected, onClick = onClick)
        Text(text = label)
    }
}

/**
 * 알림을 보낸 적이 있는 앱과 이미 고른 앱을, 고른 앱과 알림이 많은 앱부터 늘어놓습니다.
 * 설치된 앱 목록은 조회하지 않습니다. 이름을 모르는 앱은 패키지 이름으로 보입니다.
 */
private fun orderedApps(store: CollectStore): List<AppEntry> {
    val modes = store.modes()
    val seen = store.seenCounts()
    val labels = store.labels()
    return (seen.keys + modes.keys)
        .map { AppEntry(it, labels[it] ?: it) }
        .sortedWith(
            compareByDescending<AppEntry> { it.packageName in modes }
                .thenByDescending { seen[it.packageName] ?: 0 }
                .thenBy { it.label },
        )
}

/** 디버그 빌드인지. 수집 시험 빌드만 원문 내보내기를 허용합니다. */
private fun isDebuggable(context: Context): Boolean =
    (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

/**
 * 파일 저장 위치를 고르는 화면을 엽니다. 기기 안 저장소만 보이도록 요청합니다.
 * 이 요청을 따르는지는 저장 화면을 만든 쪽에 달려 있어, 기기에서 클라우드가 숨는지 확인해야 합니다.
 */
private class CreateLocalDocument : ActivityResultContracts.CreateDocument("application/octet-stream") {
    override fun createIntent(context: Context, input: String): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

private fun openNotificationAccessSettings(context: Context) {
    context.startActivity(
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

private fun describeService(lastEvent: RecordView?): String =
    if (lastEvent == null) {
        "아직 연결된 적 없음"
    } else {
        eventLabel(lastEvent.eventType) + " (" + formatTime(lastEvent.atEpochMillis) + ")"
    }

private fun eventLabel(type: String?): String = when (type) {
    CollectStore.EVENT_CONNECTED -> "연결됨"
    CollectStore.EVENT_DISCONNECTED -> "끊김"
    CollectStore.EVENT_SWEEP_FAILED -> "다시 훑기 실패"
    else -> type ?: "알 수 없음"
}

private fun formatTime(epochMillis: Long): String =
    SimpleDateFormat("MM-dd HH:mm:ss", Locale.KOREA).format(Date(epochMillis))
