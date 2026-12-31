package io.github.xkg4real.leap.automation

import kotlin.test.*

class PersonalSpendingTest {
    private val day = 22_000L
    private val now = 5_000_000_000L
    private val item = Payment("new", SHOP, 30_000, day, now, source = "카드", shop = "합성마트")
    private val past = listOf(1, 8, 15, 22, 29).map { ago ->
        item.copy(id = "old$ago", amount = 10_000, day = day - ago, atMillis = now - ago * 86_400_000L)
    }
    private fun run(
        last: Payment = item, history: List<Payment> = past, others: List<Payment> = emptyList(),
        sources: Set<String> = setOf("카드"), include: Boolean = true, hidden: Set<String> = emptySet(),
    ) = personalSpending(history + last + others, sources, include, hidden, day, now)

    @Test fun needsStableHistoryAcrossSeparateDaysAndShowsItsBaseline() {
        assertTrue(run().comparable)
        assertEquals(UnusualPayment(item, 10_000, 5, 28), run().unusual.single())
        assertFalse(run(history = past.take(4)).comparable)
        assertFalse(run(history = past.dropLast(1) + past.last().copy(day = day - 28)).comparable)
        assertFalse(run(history = past.take(4) + past.first().copy(id = "same-day")).comparable)
        assertTrue(run(item.copy(amount = 29_999)).unusual.isEmpty())
        assertTrue(run(history = past.dropLast(1) + past.last().copy(amount = 30_000)).unusual.isEmpty())
        assertTrue(run(item.copy(atMillis = now + 1)).unusual.isEmpty())
        assertTrue(run(item.copy(day = day - 3)).unusual.isEmpty())
    }

    @Test fun comparesOnlySameMerchantAppCurrencyAndPaymentChannel() {
        assertFalse(run(item.copy(shop = "다른마트")).comparable)
        assertTrue(run(item.copy(shop = "다른마트")).unusual.isEmpty())
        assertTrue(run(item.copy(currency = Currency.USD)).unusual.isEmpty())
        assertTrue(run(item.copy(channel = PaymentChannel.PLAY)).unusual.isEmpty())
        assertTrue(run(item.copy(source = "지갑"), sources = setOf("카드", "지갑")).unusual.isEmpty())
        assertTrue(run(item.copy(source = null)).unusual.isEmpty())
        assertTrue(run(include = false).unusual.isEmpty())
        assertTrue(run(sources = emptySet()).unusual.isEmpty())
        assertTrue(run(hidden = setOf("RECHARGE:new:review")).unusual.isEmpty())
    }

    @Test fun reversedPartialAndDuplicateAmountsDoNotTriggerAlerts() {
        val cancel = item.copy(id = "cancel", cancelled = true)
        assertTrue(run(others = listOf(cancel)).unusual.isEmpty())
        assertTrue(run(item.copy(amount = 90_000), others = listOf(cancel.copy(partial = true))).unusual.isEmpty())
        assertTrue(run(others = listOf(item.copy(id = "copy"))).unusual.isEmpty())
        assertTrue(run(others = listOf(item.copy(id = "mirror", source = "지갑")), sources = setOf("카드", "지갑")).unusual.isEmpty())
        val oldCancel = past.last().copy(id = "earlier", cancelled = true)
        assertFalse(run(others = listOf(oldCancel)).comparable)
    }
}
