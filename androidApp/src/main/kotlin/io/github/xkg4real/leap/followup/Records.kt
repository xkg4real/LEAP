package io.github.xkg4real.leap.followup

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun Records(
    records: List<FollowUp>,
    today: Long,
    remindersUnavailable: Boolean,
    onHome: () -> Unit,
    onOpen: (FollowUp) -> Unit,
) {
    LazyColumn(
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 22.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text("내 기록", style = Heading) }
        if (records.isEmpty()) {
            item {
                Panel {
                    Text("아직 해지 기록이 없어요", style = Label)
                    Text("해지한 서비스와 다음 결제일을 등록해 보세요. 명세서를 확인한 결과를 여기에 남길 수 있어요.", style = Body)
                    Action("서비스 선택", onClick = onHome)
                }
            }
        }
        if (remindersUnavailable) {
            item {
                Panel {
                    Text("알림을 예약할 수 없어요. 기기 설정을 확인해 주세요.", style = Body, color = Alert)
                    NotificationSettings()
                }
            }
        }
        items(records.forReview(today), key = { it.id }) { record ->
            Row(Modifier.fillMaxWidth().clip(Shape).background(Color.White)
                .clickable(role = Role.Button) { onOpen(record) }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Monogram(record.service)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(record.service.name, style = Label)
                    Text(dateText(record.dueDay) + " · " + record.channel.label, style = Caption)
                    Status(record.stage(today))
                }
                Glyph(Symbol.NEXT)
            }
        }
    }
}

@Composable
private fun Status(stage: Stage) {
    val (label, color) = when (stage) {
        Stage.DUE -> "명세서 확인 필요" to Alert
        Stage.UPCOMING -> "확인 예정" to Blue
        Stage.CHARGED -> "추가 결제 확인" to Alert
        Stage.NO_CHARGE -> "결제 내역 없음" to Green
        Stage.RESOLVED -> "문의 해결" to Green
    }
    Text(label, Modifier.background(color.copy(alpha = 0.09f), RoundedCornerShape(7.dp))
        .padding(horizontal = 9.dp, vertical = 4.dp), style = Caption, fontWeight = FontWeight.Bold, color = color)
}

@Composable
internal fun Detail(
    item: FollowUp,
    today: Long,
    tracker: Tracker,
    onEdit: () -> Unit,
    onGuide: () -> Unit,
) {
    val stage = item.stage(today)
    var deleting by rememberSaveable { mutableStateOf(false) }
    val enabled = !tracker.saving && today >= item.requestedDay
    fun update(result: Outcome) = tracker.save(item.recordResult(result, today))
    ServiceTitle(item.service, item.channel.label)
    Panel {
        Status(stage)
        Info("해지 신청일", dateText(item.requestedDay))
        Info("결제 예정일", dateText(item.dueDay))
        val checked = item.checkedDay
        if (checked != null) {
            Info("직접 확인한 날", dateText(checked))
        } else {
            Info("결제일 알림", when {
                !item.remind -> "꺼짐"
                tracker.remindersUnavailable -> "설정 확인 필요"
                else -> "오전 9시 무렵"
            })
            if (item.remind && tracker.remindersUnavailable) NotificationSettings()
        }
    }
    when (stage) {
        Stage.UPCOMING, Stage.DUE -> {
            Panel {
                Text(if (stage == Stage.UPCOMING) "결제 예정일에 확인하세요" else "추가로 결제된 내역이 있나요?", style = Label)
                Text("앱 알림만으로 해지 여부를 알 수 없어요. 명세서에서 결제처와 이용 기간을 직접 확인하세요.", style = Body)
                if (stage == Stage.DUE) {
                    Action("결제 내역이 없어요", enabled) { update(Outcome.NO_CHARGE) }
                }
                OutlinedButton(onClick = { update(Outcome.CHARGED) }, enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("결제 내역이 있어요") }
            }
            TextButton(onClick = onEdit, enabled = enabled) { Text("날짜 및 알림 수정") }
        }
        Stage.CHARGED -> {
            Panel {
                Text("문의 초안", style = Label)
                Text("같은 결제처의 다른 구독이나 승인 취소 건인지 살펴보세요. 아래 글을 길게 눌러 필요한 부분을 복사하고 직접 보내세요.", style = Body)
                SelectionContainer {
                    Text(item.inquiry(::dateText), Modifier.background(Pale, RoundedCornerShape(12.dp)).padding(15.dp),
                        style = Body, color = Ink)
                }
                Text("LEAP은 문의를 대신 보내거나 환불을 처리하지 않아요.", style = Caption)
            }
            Action("문의가 해결됐어요", enabled) { update(Outcome.RESOLVED) }
        }
        Stage.NO_CHARGE, Stage.RESOLVED -> {
            Text("확인한 날의 명세서를 기준으로 기록했어요. 나중에 결제가 보이면 다시 확인할 수 있어요.", style = Body)
            Action("추가 결제가 있었어요", enabled) { update(Outcome.CHARGED) }
        }
    }
    if (!enabled && !tracker.saving) Text("기기 날짜가 신청일보다 빨라요. 날짜 설정을 확인하세요.", color = Alert)
    if (item.checkedDay != null) {
        TextButton(onClick = { update(Outcome.WAITING) }, enabled = enabled) { Text("확인 전으로 되돌리기") }
    }
    HorizontalDivider(color = Line)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = onGuide, enabled = !tracker.saving) { Text("해지 방법 보기") }
        TextButton(onClick = { deleting = true }, enabled = !tracker.saving) { Text("기록 삭제", color = Alert) }
    }
    if (deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text("기록을 삭제할까요?") },
            text = { Text("${item.service.name}의 이 기록과 확인 알림이 지워져요. 삭제한 기록은 되돌릴 수 없어요. 실제 구독에는 영향이 없어요.") },
            confirmButton = {
                TextButton(onClick = { deleting = false; tracker.delete(item.id) }) { Text("삭제", color = Alert) }
            },
            dismissButton = { TextButton(onClick = { deleting = false }) { Text("취소") } },
        )
    }
}

@Composable
private fun Info(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, style = Body, modifier = Modifier.weight(1f))
        Text(value, style = Body, color = Ink, fontWeight = FontWeight.SemiBold)
    }
}
