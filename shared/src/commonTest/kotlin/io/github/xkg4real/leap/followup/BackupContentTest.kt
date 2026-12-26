package io.github.xkg4real.leap.followup

import io.github.xkg4real.leap.concept.Examples
import io.github.xkg4real.leap.concept.Scenario
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class BackupContentTest {
    private val ledger = Examples.ledger(Scenario.TRIP)

    @Test
    fun everyRecordComesBack() {
        for (scenario in Scenario.entries) {
            // 지난달 금액과 자동이체 은행은 예시에만 있고 저장하지 않는다.
            val ledger = Examples.ledger(scenario).let { book -> book.copy(expenses = book.expenses.map { it.copy(previous = it.amount, autoDebit = null) }) }
            val content = BackupContent.decode(BackupContent(1_797_000_000_123, ledger).encode())
            assertEquals(1_797_000_000_123 to ledger, content.madeAt to content.ledger)
            assertNull(content.detected)
        }
    }

    @Test
    fun detectedPaymentsAreCarriedAsTheyAre() {
        val detected = """{"version":1,"payments":[{"id":"가"}],"enabled":true}"""
        assertEquals(detected, BackupContent.decode(BackupContent(1, ledger, detected).encode()).detected)
    }

    @Test
    fun unknownFormatsAreRefused() {
        val good = BackupContent(1, ledger).encode()
        for (raw in listOf("", "[]", "{}", good.replaceFirst("\"version\":1", "\"version\":2"), good.dropLast(1))) {
            assertFailsWith<Exception>(raw.take(30)) { BackupContent.decode(raw) }
        }
    }
}
