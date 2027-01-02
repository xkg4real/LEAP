package io.github.xkg4real.leap.assistant

import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.reviewKey
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.LedgerProblem
import io.github.xkg4real.leap.followup.recording
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 안드로이드 LiveLadderTest의 요청을 아이폰의 기기 내 대화에 그대로 보낸다. */
class LedgerBundleTest {
    private val today = LocalDate.of(2026, 12, 17)
    private val month = YearMonth.from(today)
    private val trip = BankPlan("synthetic-trip", BankKind.SAVINGS, "여행 적금", 500_000, 14)
    private val plans = listOf(
        trip,
        BankPlan("reserve", BankKind.CMA, "비상금", 200_000, 8),
        BankPlan("house", BankKind.SAVINGS, "주택 적금", 300_000, 17),
        BankPlan("rent", BankKind.TRANSFER, "월세", 600_000, 11),
        BankPlan("learn", BankKind.SAVINGS, "교육 적금", 100_000, 21),
        BankPlan("family", BankKind.TRANSFER, "가족 용돈", 150_000, 24),
    )
    private val changed = listOf(70, 25, 35, 65, 12, 18).mapIndexed { i, amount -> plans[i].copy(amount = amount * 10_000L) }
    private val salary = BankPlan("salary", BankKind.SALARY, "월급", 3_100_000, 25)
    private val bill = Expense("payphone", "통신비", 55_000, 19, fixed = true, service = CUSTOM_SERVICE)
    private val initial = Ledger(emptyList(), listOf(bill), (plans + salary).sortedBy { it.day },
        goals = listOf(Goal("trip", "여행", GoalKind.COMBINED, 2_400_000, month, month.plusMonths(6))))

    private fun request(targets: List<BankPlan>): String {
        val names = targets.joinToString(", ") { "${it.label} ${it.amount / 10_000}만 원" }
        val n = targets.size
        return "LEAP의 기존 일정 금액만 다음과 같이 바꿔 줘. $names. 날짜는 유지하고 각 일정에 연결된 다음 예정일 입출금 확인 점검을 일정마다 한 번씩 추가해 줘. " +
            "금액 변경 ${n}건과 연결 점검 ${n}건, 모두 ${n * 2}건을 한 번에 검토할게."
    }

    private fun Ledger.ask(text: String) = LedgerAssistant(this, today).ask(text, null)
    private fun Ledger.save(answer: LedgerAnswer): Ledger {
        var id = 0
        return recording(answer.reply.cards.map { it.entry }, today.toEpochDay(), false) { "new-${++id}" }
    }

    /** 승인 전에 본 금액, 점검 대상과 원장에 반영된 값을 각각 검증한다. */
    private fun checkBundle(answer: LedgerAnswer, targets: List<BankPlan>, mixed: Boolean = false) {
        val cards = answer.reply.cards
        val count = targets.size * 2 + if (mixed) 2 else 0
        assertEquals(count, cards.size, answer.reply.detail)
        assertEquals("${count}건 기록하기", answer.confirmLabel)
        assertNull(answer.editable)
        val updates = if (mixed) targets + salary.copy(amount = 3_300_000) else targets
        for (plan in updates) {
            val card = cards.single { (it.entry as? Entry.Plan)?.id == plan.id }
            assertEquals(plan.amount, (card.entry as Entry.Plan).amount)
            assertTrue(card.rows.any { it.first == "금액" && won(plan.amount) in it.second })
        }
        val saved = initial.save(answer)
        val expected = initial.bankPlans.map { old -> updates.find { it.id == old.id } ?: old }
        val expense = if (mixed) bill.copy(amount = 48_000, previous = 48_000) else bill
        assertEquals(initial.copy(bankPlans = expected, expenses = listOf(expense)), saved.copy(tasks = emptyList()))
        assertEquals(targets.size, saved.tasks.size)
        for (plan in targets) {
            val card = cards.single { (it.entry as? Entry.Task)?.planId == plan.id }
            val entry = card.entry as Entry.Task
            val due = (if (plan.day < 17) LocalDate.of(2027, 1, plan.day) else LocalDate.of(2026, 12, plan.day)).toEpochDay()
            assertEquals(due, entry.due)
            assertEquals(false, entry.monthly)
            assertNull(entry.goalId)
            assertTrue(("확인할 일정" to "${plan.label} · ${won(plan.amount)}") in card.rows)
            val task = saved.tasks.single { it.ideaKey == plan.reviewKey }
            assertEquals(due, task.dueDay)
            assertFalse(task.monthly || task.done)
            assertNull(task.goalId)
        }
    }

    @Test fun sixAndTwelveChangesNeedOneConfirmationEvenWhenReordered() {
        val assistant = LedgerAssistant(initial, today)
        for (targets in listOf(changed.take(3), changed, changed.reversed().take(3), changed.reversed())) {
            val question = request(targets)
            assertTrue(question.length <= LedgerAssistant.MAX_LENGTH)
            assertFalse(holdsSecret(question, null))
            val answer = assistant.ask(question, null)
            checkBundle(answer, targets)
            assertEquals(Act.DECLINE, assistant.ask("아니", answer.topic).act)
            assertEquals(Act.ACCEPT, assistant.ask("응", answer.topic).act)
        }
    }

    @Test fun aTransferInsideARegisteredNameIsNotATransferInstruction() {
        val labels = listOf("이사 적금", "예비 자금", "보증금 적금", "관리비 송금", "연수 적금", "부모님 용돈")
        val originals = plans.mapIndexed { i, plan -> plan.copy(label = labels[i]) }
        val book = initial.copy(bankPlans = (originals + salary).sortedBy { it.day })
        val changes = listOf(79, 23, 37, 68, 13, 19).mapIndexed { i, n -> originals[i].copy(amount = n * 10_000L) }
        for (count in listOf(3, 6)) {
            val selected = changes.take(count)
            val amounts = selected.reversed().joinToString(", ") { "${it.label} ${it.amount}원" }
            val question = "기존 일정 중 $amounts 으로 금액을 수정해 줘. 날짜는 원래대로 두고 다음 예정일 입출금 점검을 각 일정에 한 번씩 연결해서 같이 보여 줘."
            val answer = book.ask(question)
            assertEquals(count * 2, answer.reply.cards.size)
            val saved = book.save(answer)
            assertEquals((selected + originals.drop(count) + salary).sortedBy { it.day }, saved.bankPlans)
            assertEquals(selected.map { it.reviewKey }.toSet(), saved.tasks.map { it.ideaKey }.toSet())
            assertTrue(saved.tasks.none { it.monthly || it.goalId != null })
            for (extra in listOf("송금도 해 줘", "실제 송금 요청", "대신 이체해 줘"))
                assertTrue(book.ask("$question $extra").reply.cards.isEmpty(), extra)
            assertTrue(book.ask(question.replace("이사 적금", "송금 이사 적금")).reply.cards.isEmpty())
        }
    }

    @Test fun aCorrectionCanNameThePreviousPlanAfterAnIntroductorySentence() {
        val moving = trip.copy(label = "이사 적금")
        val assistant = LedgerAssistant(initial.copy(bankPlans = listOf(moving)), today)
        val first = assistant.ask("이사 적금을 79만 원으로 올려 줘. 그 일정의 다음 납입일에 출금 확인 점검도 한 번만 걸어 줘. 두 건 같이 보여 줘.", null)
        val correction = "아까 금액을 정정할게. 이사 적금은 64만 원이 맞아. 점검은 그대로 두고 다시 두 건 같이 보여 줘."
        val answer = assistant.ask(correction, first.topic)
        assertEquals(Act.REVISE, answer.act)
        assertEquals(2, answer.reply.cards.size)
        assertEquals(640_000L, (answer.reply.cards.first().entry as Entry.Plan).amount)
        assertEquals(first.reply.cards.last().entry, answer.reply.cards.last().entry)
        assertTrue(assistant.ask(correction.replace("이사 적금", "부모님 이사 적금"), first.topic).reply.cards.isEmpty())
    }

    @Test fun mixedEditsOnlyScheduleTheNamedDeposit() {
        val answer = initial.ask("LEAP 원장만 고칠게. 월급은 330만 원, 매월 내는 통신비는 48,000원, 여행 적금은 70만 원으로 각각 바꿔 줘. " +
            "여행 적금 일정에 연결된 다음 납입일 출금 확인 점검 한 번도 추가해서 총 네 건을 한꺼번에 제안해 줘. 날짜는 그대로 둬.")
        checkBundle(answer, changed.take(1), mixed = true)
    }

    @Test fun correctingAnExplicitOldAmountKeepsTheSingleRequestedReview() {
        val assistant = LedgerAssistant(initial, today)
        for (question in listOf(
            "여행 적금 일정의 금액만 50만 원에서 70만 원으로 바꾸고, 이 일정에 연결된 다음 납입일의 출금 확인을 한 번만 추가해 줘. 목표는 수정하거나 연결하지 마. 두 건만 제안해 줘.",
            "LEAP에 등록한 여행 적금을 50만 원에서 70만 원으로 바꾸고 해당 일정에 연결한 다음 납입일 출금 확인 점검을 한 번만 추가해 줘. 두 건 함께 제안해 줘.",
        )) {
            val first = assistant.ask(question, null)
            checkBundle(first, changed.take(1))
            val corrected = assistant.ask("방금 제안한 적금 금액을 70만 원에서 62만 원으로 정정해 줘. 같이 요청한 점검은 그대로 유지해서 최종 두 건을 다시 제안해 줘.", first.topic)
            assertEquals(Act.REVISE, corrected.act)
            checkBundle(corrected, listOf(trip.copy(amount = 620_000)))
        }
    }

    @Test fun ambiguousOrIncompleteRequestsNeverOfferPartialChanges() {
        val question = request(changed.take(3))
        val duplicate = initial.copy(bankPlans = initial.bankPlans + trip.copy(id = "other"))
        assertTrue(duplicate.ask(question).reply.cards.isEmpty())
        for (text in listOf(
            question.replace("비상금", "여행 적금"),
            question.replace("주택 적금", "없는 일정"),
            question.replace("주택 적금", "부모님 주택 적금"),
            question.replace("여행 적금 70만 원", "여행 적금 99만 원에서 70만 원으로"),
            question.replace("모두 6건", "모두 5건"),
            question + " LEAP에는 기록하지 마.",
            question + " 비밀번호 1234",
        )) {
            assertTrue(initial.ask(text).reply.cards.isEmpty(), text)
        }
    }

    @Test fun aNamedCorrectionPreservesTheOtherElevenEntries() {
        val assistant = LedgerAssistant(initial, today)
        val original = assistant.ask(request(changed), null)
        val revised = assistant.ask("아니 비상금만 26만 원", original.topic)
        assertEquals(Act.REVISE, revised.act)
        checkBundle(revised, changed.map { if (it.id == "reserve") it.copy(amount = 260_000) else it })
        assertTrue(assistant.ask("아니 26만 원", original.topic).reply.cards.isEmpty())
        assertTrue(assistant.ask("아니 부모님 비상금 26만 원", original.topic).reply.cards.isEmpty())
    }

    @Test fun correctingOnlyTheAmountNeverDropsThePaymentDayOrReview() {
        val assistant = LedgerAssistant(initial, today)
        val dateChange = assistant.ask("여행 적금 70만 원 19일로 바꿔줘", null)
        val entry = assistant.ask("아니 62만 원", dateChange.topic).editable as Entry.Plan
        assertEquals(19, entry.day)
        assertEquals(620_000L, entry.amount)
        val first = assistant.ask(request(changed.take(1)), null)
        for (message in listOf("다시 금액만 62만 원으로 정정해 줘", "62만원으로 해줘", "아니 적금 금액만 62만원으로 바꿔줘")) {
            checkBundle(assistant.ask(message, first.topic), listOf(trip.copy(amount = 620_000)))
        }
        for (extra in listOf("실제로 이체해 줘", "자동이체도 실행해 줘", "대신 송금해 줘")) {
            assertTrue(initial.ask(request(changed.take(1)) + extra).reply.cards.isEmpty())
        }
    }

    @Test fun onePendingReviewBlocksTheWholeBundleEvenIfAddedAfterTheQuestion() {
        val question = request(changed)
        val answer = initial.ask(question)
        assertEquals(12, answer.reply.cards.size)
        val pending = CheckTask("other", "기존 점검", today.toEpochDay(), ideaKey = plans.last().reviewKey)
        val newer = initial.copy(tasks = listOf(pending))
        assertTrue(newer.ask(question).reply.cards.isEmpty())
        assertFailsWith<LedgerProblem> { newer.save(answer) }
    }
}
