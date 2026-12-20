package io.github.xkg4real.leap.followup

import android.content.Intent
import androidx.core.net.toUri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun Home(
    items: List<FollowUp>,
    today: Long,
    onRecords: () -> Unit,
    onChoose: (SubscriptionService) -> Unit,
) {
    val next = items.forReview(today).firstOrNull { it.outcome == Outcome.WAITING || it.outcome == Outcome.CHARGED }
    val isDue = next?.stage(today) == Stage.DUE
    val banner = when {
        next == null -> "해지 후 결제,\n한 번 더 확인해요"
        isDue -> "명세서를 확인할\n때가 됐어요"
        next.outcome == Outcome.CHARGED -> "추가 결제 내역을\n확인해 보세요"
        else -> shortDate(next.dueDay) + "\n다음 결제 확인일"
    }
    Row(
        Modifier.fillMaxWidth().clip(Shape)
            .background(Brush.linearGradient(listOf(Color(0xFF142F78), Color(0xFF2954D0))))
            .then(if (next == null) Modifier else Modifier.clickable(onClick = onRecords))
            .padding(horizontal = 20.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                next?.service?.name ?: "구독 관리",
                color = Color(0xFF93F4D8), fontSize = 14.sp, fontWeight = FontWeight.Bold,
            )
            Text(banner, color = Color.White, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold)
            Text(if (next == null) "결제일 알림을 설정할 수 있어요" else "내 기록 보기  →",
                color = Color(0xFFDCE6FF), style = Caption)
        }
        CalendarArt(Modifier.fillMaxWidth(0.32f))
    }
    Text("어떤 구독을 해지하나요?", style = Heading, modifier = Modifier.padding(top = 10.dp))
    Column(Modifier.clip(Shape).background(Color.White)) {
        subscriptionServices.forEachIndexed { index, service ->
            if (index != 0) HorizontalDivider(Modifier.padding(start = 70.dp, end = 16.dp), color = Line)
            Row(
                Modifier.fillMaxWidth().clickable(role = Role.Button) { onChoose(service) }
                    .padding(horizontal = 16.dp, vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Monogram(service)
                Text(service.name, style = Label, modifier = Modifier.weight(1f))
                Glyph(Symbol.NEXT, Slate, 18.dp)
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(Symbol.LOCK, Slate, 16.dp)
        Text("금융 계정 연결 없이 이 기기에서만 관리해요", style = Caption)
    }
}

@Composable
internal fun ServiceTitle(service: SubscriptionService, caption: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Monogram(service)
        Column {
            Text(service.name, style = Heading)
            Text(caption, style = Body)
        }
    }
}

@Composable
internal fun Guide(
    service: SubscriptionService,
    channel: BillingChannel?,
    onChoose: (BillingChannel) -> Unit,
    canAdd: Boolean,
    onRecord: () -> Unit,
) {
    val context = LocalContext.current
    ServiceTitle(service, "처음 구독을 결제한 곳을 선택하세요.")
    FlowRow(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (item in service.routes) {
            val active = channel == item.channel
            Box(
                Modifier.clip(RoundedCornerShape(14.dp)).background(if (active) Blue else Color.White)
                    .selectable(active, role = Role.RadioButton) { onChoose(item.channel) }
                    .heightIn(min = 48.dp).padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(item.channel.label, style = Body, color = if (active) Color.White else Ink,
                    fontWeight = FontWeight.SemiBold)
            }
        }
    }
    val route = service.routes.find { it.channel == channel }
    if (route == null) {
        Text("다른 기기에서 가입했다면 현재 기기와 결제처가 다를 수 있어요. 영수증의 청구 업체를 확인해 보세요.", style = Body)
        return
    }
    Panel {
        Text(if (channel == BillingChannel.UNKNOWN) "결제처 찾기" else "해지 순서", style = Label)
        route.steps.forEachIndexed { index, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(24.dp).background(Tint, CircleShape), contentAlignment = Alignment.Center) {
                    Text("${index + 1}", color = Blue, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Text(step, style = Body, color = Ink)
            }
        }
        route.url?.let { url ->
            HorizontalDivider(color = Line)
            TextButton(onClick = {
                context.openExternal(Intent(Intent.ACTION_VIEW, url.toUri()))
            }, modifier = Modifier.fillMaxWidth()) {
                Text(route.linkLabel, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                Glyph(Symbol.EXTERNAL, Blue, 17.dp)
            }
        }
    }
    if (canAdd && channel != BillingChannel.UNKNOWN) {
        Text("해지는 결제처에서 직접 진행하세요. 신청을 마치면 여기에서 다음 결제일을 기록할 수 있어요.", style = Body)
        Action("해지 신청 기록하기", onClick = onRecord)
    }
}
