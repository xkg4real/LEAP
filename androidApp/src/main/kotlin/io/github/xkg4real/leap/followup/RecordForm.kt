package io.github.xkg4real.leap.followup

import android.Manifest
import android.app.DatePickerDialog
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.util.UUID

@Composable
internal fun RecordForm(
    service: SubscriptionService,
    channel: BillingChannel,
    record: FollowUp?,
    today: Long,
    resumeCount: Int,
    tracker: Tracker,
) {
    var requested by rememberSaveable { mutableLongStateOf(record?.requestedDay ?: today) }
    var due by rememberSaveable { mutableStateOf(record?.dueDay) }
    var remind by rememberSaveable { mutableStateOf(record?.remind ?: false) }
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(Reminders.allowed(context)) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        allowed = Reminders.allowed(context)
    }
    LaunchedEffect(resumeCount) { allowed = Reminders.allowed(context) }

    ServiceTitle(service, channel.label)
    Panel {
        DayButton("해지 신청일", requested, today) { requested = it }
        HorizontalDivider(color = Line)
        DayButton("다음 결제 예정일", due, today) { due = it }
        Text("해지하지 않았다면 다음에 요금이 청구될 날짜를 입력하세요. 이미 지난 날짜도 선택할 수 있어요.", style = Caption)
        if (requested > today) Text("신청일은 오늘까지 선택할 수 있어요.", color = Alert)
        if ((due ?: requested) < requested) Text("예정일은 신청일과 같거나 이후여야 해요.", color = Alert)
    }
    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("결제일 알림", style = Label)
                Text("오전 9시 무렵에 한 번 알려드려요.", style = Caption)
            }
            Switch(checked = remind, modifier = Modifier.semantics { contentDescription = "결제일 알림" }, onCheckedChange = {
                remind = it
                if (it && !allowed && Build.VERSION.SDK_INT >= 33) {
                    permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
            })
        }
        if (remind && !allowed) {
            Text("알림이 차단되어 있어요. 허용하지 않아도 기록은 저장할 수 있어요.", color = Alert, style = Body)
            NotificationSettings()
        } else if (remind) {
            Text("기기 상태에 따라 늦어질 수 있어요. 확인 시각이 지났다면 저장 후 알려드려요.", style = Caption)
        }
    }
    Text("구독을 해지한 곳에서 신청이 접수됐는지 확인한 뒤 저장하세요. 기록은 이 기기에 암호화해 보관해요.", style = Body)
    Action(if (record == null) "기록 저장" else "수정 저장",
        enabled = !tracker.saving && requested <= today && due?.let { it >= requested } == true) {
        tracker.save(FollowUp(record?.id ?: UUID.randomUUID().toString(), service.id, channel,
            requested, requireNotNull(due), remind))
    }
}

@Composable
private fun DayButton(label: String, day: Long?, today: Long, onSelect: (Long) -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { open = true }.heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(label, style = Caption)
            Text(day?.let(::dateText) ?: "날짜 선택", style = Label, color = Blue)
        }
        Glyph(Symbol.RECORDS, Blue)
    }
    if (open) {
        DisposableEffect(context) {
            val initial = LocalDate.ofEpochDay(day ?: today)
            val dialog = DatePickerDialog(context, { _, year, month, date ->
                onSelect(LocalDate.of(year, month + 1, date).toEpochDay())
            }, initial.year, initial.monthValue - 1, initial.dayOfMonth)
            dialog.setOnDismissListener { open = false }
            dialog.show()
            onDispose { dialog.dismiss() }
        }
    }
}
