package io.github.xkg4real.leap.concept

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.assistant.SpendKind
import io.github.xkg4real.leap.assistant.SpendPeriod
import io.github.xkg4real.leap.assistant.SpendingReport
import io.github.xkg4real.leap.assistant.changeText
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.text
import io.github.xkg4real.leap.date.LocalDate

/** 이번 달과 지난달의 같은 기간을 비교한다. 결제 알림만 더하고, 등록한 예정 금액은 섞지 않는다. */
@Composable
internal fun Compare(c: Concept) {
    val today = LocalDate.ofEpochDay(c.state.today)
    val payments = c.vm.payments
    val report = remember(payments, c.state.expenses, today) {
        SpendingReport(payments, c.state.expenses.map { it.charge(today) }, today)
    }
    val now = report.current
    val same = report.same
    Gap(6)
    val access = detectionAccess(c)
    if (access == DetectionAccess.LOADING) return
    if (access == DetectionAccess.FAILED) {
        // An unreadable c.vm.journal is not an empty one.
        Panel(bottom = 20) {
            Section("감지 기록을 확인하지 못했어요")
            Gap(8)
            Note("저장된 결제가 있을 수 있어 비교하지 않았어요. 감지 설정에서 다시 시도해 주세요.")
            Gap(16)
            Secondary("감지 설정 열기") { c.open(Page.DETECTION_SETTINGS) }
        }
        Gap(20)
        return
    }
    if (now.count == 0 && report.previous.count == 0) {
        Panel(bottom = 20) {
            Section("비교할 결제 알림이 없어요")
            Gap(8)
            Note("결제 자동 감지를 켜면 알림이 쌓이는 대로 이번 달과 지난달을 비교해요.")
            Gap(16)
            Secondary("결제 자동 감지 보기") { c.open(Page.INSIGHTS) }
        }
        Gap(20)
        return
    }
    Panel(bottom = 20) {
        if (report.comparable) {
            Title("지난달 같은 기간보다\n${changeText(now.sums, same.sums)}".replace("보다\n같아요", "과\n같아요"))
        } else Title(if (report.previous.count == 0) "지난달 기록이 쌓이면\n비교할 수 있어요" else "지난달 같은 기간의\n기록이 없어요")
        Gap(16)
        PeriodBars(now, same)
        Gap(12)
        if (report.previous.count > 0) Note("${report.previous.from.monthValue}월 한 달 전체는 ${report.previous.sums.text()}이에요.")
        if (report.partial) {
            Gap(6)
            Note("저장된 알림은 ${date(report.since!!.toEpochDay(), c.state.today)}부터 있어요. 그 전 결제는 빠져 있을 수 있어요.", color = amber)
        }
    }
    Gap(12)
    Panel(bottom = 20) {
        Section("분류별 비교")
        Gap(6)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Key(blue, "이번 달")
            Gap(14)
            Key(lastMonth, "지난달 같은 기간")
        }
        val kinds = SpendKind.entries.filter { it != SpendKind.SHOP || c.vm.journal.includeShops || now.of(it).count + same.of(it).count > 0 }
        for (kind in kinds) {
            Gap(18)
            KindBars(kind, now.of(kind), same.of(kind), report.comparable, maxOf(now.won, same.won))
        }
        if (SpendKind.SHOP !in kinds) {
            Gap(16)
            Note("일반 결제는 기록하지 않고 있어요. 감지 설정에서 ‘일반 결제처도 기록’을 켜면 함께 비교해요.")
        }
    }
    val places = now.places().take(5)
    if (places.isNotEmpty()) {
        Gap(12)
        Panel {
            Section("이번 달 많이 쓴 곳")
            Gap(6)
            for (place in places) LineItem(place.name, "${place.kind.label} · ${place.count}건", place.currency.format(place.amount), place.icon)
        }
    }
    Gap(14)
    val missed = c.vm.journal.missSummary(c.state.today)?.total ?: 0
    Note("저장한 결제 알림에서 취소를 빼고 더했어요. 알림이 오지 않은 결제${if (missed > 0) "와 읽지 못한 ${missed}건은" else "는"} 들어 있지 않아요. 실제 청구액은 명세서에서 확인해 주세요.",
        Modifier.padding(horizontal = 12.dp))
    Gap(24)
}

internal val lastMonth: Color @Composable get() = muted.copy(alpha = .5f)

@Composable
private fun Key(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(10.dp).background(color, CircleShape))
        Gap(6)
        Note(label)
    }
}

/** 색을 구분하기 어려워도 기간과 금액을 글로 읽을 수 있다. */
@Composable
private fun PeriodBars(now: SpendPeriod, same: SpendPeriod) {
    val scale = maxOf(now.won, same.won, 1L)
    for ((index, entry) in listOf(now to blue, same to lastMonth).withIndex()) {
        if (index > 0) Gap(14)
        val (period, color) = entry
        Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Note(period.label, Modifier.padding(end = 12.dp))
                Text(period.sums.text(), color = ink, style = MaterialTheme.typography.titleMedium)
            }
            Gap(6)
            Bar(period.won, scale, color)
        }
    }
}

@Composable
private fun KindBars(kind: SpendKind, now: SpendPeriod, same: SpendPeriod, comparable: Boolean, scale: Long) {
    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(kind.label, color = ink, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(end = 12.dp))
            Text(now.sums.text(), color = ink, style = MaterialTheme.typography.titleMedium)
        }
        if (comparable) Note("지난달 ${same.sums.text()} · ${changeText(now.sums, same.sums)}")
        // 두 기간 모두 쓰지 않은 분류에 빈 막대만 두 줄 남기지 않는다.
        if (now.won == 0L && same.won == 0L) return@Column
        Gap(6)
        Bar(now.won, scale, blue)
        Gap(4)
        Bar(same.won, scale, lastMonth)
    }
}

@Composable
private fun Bar(amount: Long, scale: Long, color: Color) {
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.fillMaxWidth().height(8.dp).background(wash, shape)) {
        if (amount > 0) Box(Modifier.fillMaxWidth((amount.toFloat() / scale.coerceAtLeast(1)).coerceIn(.01f, 1f))
            .fillMaxHeight().background(color, shape))
    }
}
