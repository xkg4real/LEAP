package io.github.xkg4real.leap.automation

import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.followup.subscriptionServices
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** End-to-end synthetic matrix. No live messages, identifiers or issuer-specific format assumptions. */
class SyntheticPaymentsTest {
    @Test fun eachMerchantAcrossEverySupportedMonthlyInterval() {
        val merchants = subscriptionServices.associate { it.name to it.id } + mapOf(
            "전기요금" to "power", "통신비" to "mobile", "보험료" to "insurance",
        )
        val today = 20_000L
        for ((name, id) in merchants) for (gap in 27..34) {
            fun receipt(day: Long, minute: Int, amount: Int, status: String = "승인"): Payment {
                val raw = RawNotification(
                    Platform.ANDROID, "synthetic.card", day * 86_400_000 + minute * 60_000,
                    text = "$name ${amount}원 $status\n누적 100,000원",
                )
                return requireNotNull(PaymentParser.parse(raw, "$id-$day-$minute", day))
                    .also { assertEquals(id, it.merchantId) }
            }
            val last = receipt(today - gap, 10, 12_000)
            val current = receipt(today, 10, 13_000)
            val mirror = receipt(today, 11, 13_000)
            val second = receipt(today, 20, 13_000)
            val reversal = receipt(today, 30, 13_000, "승인 취소")
            fun detect(vararg events: Payment) = PaymentDetector.detect(events.toList(), emptyList(), today)
            val raised = detect(current, mirror, last, current).single()
            // 사용량 요금은 금액이 늘어도 인상으로 부르지 않는다. 차이는 그대로 남긴다.
            assertEquals(if (id == "power") SignalKind.RECURRING else SignalKind.INCREASE, raised.kind)
            assertEquals(1_000, raised.payment.amount - requireNotNull(raised.previousAmount))
            assertEquals(SignalKind.RECURRING, detect(last, receipt(today, 10, 12_000)).single().kind)
            assertEquals(SignalKind.DUPLICATE, detect(current, mirror, second).single().kind)
            assertTrue(detect(current, last, reversal).isEmpty())
            assertTrue(detect(current, second, reversal).isEmpty())
        }
    }
}
