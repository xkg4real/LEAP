package io.github.xkg4real.leap.concept

import androidx.compose.runtime.*
import io.github.xkg4real.leap.assistant.DetectionAccess
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.PaymentListener
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.attention

@Composable
internal fun AttentionPanel(c: Concept) {
    val vm = c.vm
    if (vm.watch?.rules?.attention != true || c.state.demo) return
    val ready = detectionAccess(c) == DetectionAccess.READY && !vm.detection.busy && !DetectionStore.pauseRequested
    val missed by PaymentListener.missed.collectAsState()
    val state = c.state
    val journal = vm.journal
    val result = remember(ready, journal, state, missed) {
        if (ready) state.attention(journal, missed, System.currentTimeMillis()) else null
    }
    Panel {
        Section("환불과 평소보다 큰 결제")
        Gap(8)
        if (result == null) {
            Note("선택한 앱의 결제 알림을 읽을 수 있을 때 점검해요.")
            TextAction("감지 설정 보기", flush = true) { c.open(Page.DETECTION_SETTINGS) }
        } else {
            if (result.incomplete) Note("읽지 못한 알림이 있는 앱은 비교에서 뺐어요.")
            for ((record, evidence) in result.refunds) {
                LineItem(record.service.name, "${fullDate(evidence.latestDay)} · 환불 후보", "명세서 대조", record.service.mark, true) {
                    c.open(Page.REVIEW, record.id)
                }
            }
            val spending = result.spending
            for (item in spending.unusual) {
                val payment = item.payment
                LineItem(payment.displayMerchant, "${fullDate(payment.day)} · ${payment.price}\n" +
                    "이전 ${item.days}일간 ${item.samples}건의 중앙값 ${payment.currency.format(item.median)}", "내역", payment.mark, true) {
                    c.open(Page.RECEIPT, payment.id)
                }
            }
            if (spending.unusual.isNotEmpty()) Note("평소보다 큰 금액이에요. 본인이 결제했는지 카드 앱에서 확인하세요.")
            else if (spending.comparable) Note("비교할 수 있는 결제 중 평소보다 큰 금액은 없어요.")
            else Note("같은 앱·결제처·통화·결제 경로에서 28일 이상에 걸쳐 서로 다른 5일의 결제가 필요해요.")
            Gap(6)
            Note("최근 90일 내역에서 오늘과 어제의 결제 중 과거 중앙값의 3배 이상이고 이전 최고액보다 큰 건만 보여요.")
        }
    }
}
