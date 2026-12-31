package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.fullDate
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.recording
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StopDateTest {
    private val today = LocalDate.of(2026, 12, 26)
    private val now = today.toEpochDay()
    private val ledger = Ledger(emptyList(), listOf(Expense("netflix", "넷플릭스", 17_000, 28)))
    private val chat = LedgerAssistant(ledger, today)

    @Test fun theCardFormAndRecordShareTheRequestedDay() {
        for ((said, day) in listOf("어제" to now - 1, "그저께" to now - 2, "12월 20일에" to now - 6, "2026년 12월 10일에" to now - 16)) {
            val answer = chat.ask("넷플릭스 $said 해지 신청했어", null)
            val rows = answer.reply.cards.single().rows.toMap()
            assertEquals(fullDate(day), rows["해지 신청일"], said)
            assertEquals(fullDate(now + 2), rows["확인할 날"], said)
            val changed = chat.ask("App Store에서 결제했어", answer.topic)
            val entry = Entry.Stop("netflix", BillingChannel.APPLE, day, now + 2)
            assertEquals(entry, changed.editable, said)
            val saved = ledger.recording(listOf(changed.reply.cards.single().entry), now, false) { "test" }
            assertEquals(day, saved.records.single().requestedDay, said)
        }
    }

    @Test fun askingForTheNextPaymentDoesNotReplaceTheRequestDate() {
        val empty = LedgerAssistant(Ledger(emptyList(), emptyList()), today)
        val question = empty.ask("어제 넷플릭스 해지했어", null)
        assertTrue(question.reply.cards.isEmpty())
        val answer = empty.ask("1월 5일", question.topic)
        val due = LocalDate.of(2027, 1, 5).toEpochDay()
        assertEquals(Entry.Stop("netflix", BillingChannel.UNKNOWN, now - 1, due), answer.editable)
    }

    @Test fun aMonthAndDayWithoutAYearCanCrossNewYear() {
        val january = LocalDate.of(2027, 1, 2)
        val answer = LedgerAssistant(ledger, january).ask("넷플릭스 12월 26일에 해지했어", null)
        assertEquals(now, (answer.editable as Entry.Stop).requested)
    }

    @Test fun aPaymentChannelBeforeTheDateDoesNotHideTheRequestDate() {
        val answer = chat.ask("App Store에서 결제한 넷플릭스 어제 해지했어", null)
        assertEquals(now - 1, (answer.editable as Entry.Stop).requested)
    }

    @Test fun aPaymentDateOrAnAmbiguousDateIsNotTheRequestDate() {
        for (said in listOf("넷플릭스 결제일이 어제였는데", "어제 결제한 넷플릭스", "넷플릭스 내일",
            "넷플릭스 어제랑 그저께 중에", "넷플릭스 지난달 31일에")) {
            val answer = chat.ask("$said 해지했어", null)
            assertEquals("오늘", answer.reply.cards.single().rows.toMap()["해지 신청일"], said)
        }
    }
}
