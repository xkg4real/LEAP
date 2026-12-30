package io.github.xkg4real.leap.concept

import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.assistant.Card
import io.github.xkg4real.leap.assistant.Entry
import io.github.xkg4real.leap.assistant.Shelf
import io.github.xkg4real.leap.assistant.savedLabel
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.followup.BillingChannel
import io.github.xkg4real.leap.followup.FollowUp
import io.github.xkg4real.leap.followup.Ledger
import io.github.xkg4real.leap.followup.withBankPlan
import io.github.xkg4real.leap.followup.withExpense
import io.github.xkg4real.leap.followup.withHolding
import io.github.xkg4real.leap.followup.withRecord
import io.github.xkg4real.leap.followup.withoutBankPlan
import io.github.xkg4real.leap.followup.withoutExpense
import io.github.xkg4real.leap.followup.withoutHolding
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class SavedCardsTest {
    private val today = LocalDate.of(2026, 12, 29)
    private val now = today.toEpochDay()
    private val month = YearMonth.from(today)
    private val club = Expense("club", "시험구독", 9_900, 5, service = CUSTOM_SERVICE)
    private val pay = BankPlan("pay", BankKind.SALARY, "월급", 3_000_000, 25)
    private val saving = Holding("saving", AssetKind.DEPOSIT, "시험예금", mapOf(month to 1_000_000L), now, LocalDate.of(2027, 3, 5).toEpochDay())
    private val stop = FollowUp("stop", "netflix", BillingChannel.WEB, now, LocalDate.of(2027, 1, 28).toEpochDay(), false)
    private val ledger = Ledger(listOf(stop), listOf(club), listOf(pay), holdings = listOf(saving))

    private fun Card.shown() = "$title: " + rows.joinToString(", ") { (label, value) -> "$label $value" }

    @Test
    fun savedRecordsReadLikeTheCardsInTheChat() {
        assertEquals("시험구독: 구분 구독, 금액 9,900원, 결제일 매월 5일", club.card(null).shown())
        assertEquals("ChatGPT: 구분 구독, 금액 USD 20.00, 결제일 매월 3일", Expense("chatgpt", "ChatGPT", 2_000, 3, currency = Currency.USD).card(null).shown())
        assertEquals("통신비 · 가족: 구분 고정비, 금액 다른 요금에 포함", Expense("mobile", "통신비", 0, 27, fixed = true, label = "가족").card(null).shown())
        assertEquals("월급: 구분 월급, 금액 3,000,000원, 날짜 매월 25일", pay.card(null).shown())
        assertEquals("시험예금: 구분 예금, 금액 1,000,000원, 만기 2027년 3월 5일", saving.card(null).shown())
        assertEquals("시험예금: 구분 예금, 금액 1,000,000원", saving.copy(maturity = null).card(null).shown())
        assertEquals("넷플릭스: 결제처 서비스 직접 결제, 해지 신청일 2026년 12월 29일, 확인할 날 2027년 1월 28일", stop.card().shown())
    }

    @Test
    fun deletedRecordsNameWhatWasThere() {
        assertEquals("시험구독: 지우기 매월 5일 9,900원", club.removed().shown())
        assertEquals("통신비: 지우기 다른 요금에 포함", Expense("mobile", "통신비", 0, 27).removed().shown())
        assertEquals("월급: 지우기 매월 25일 3,000,000원", pay.removed().shown())
        assertEquals("시험예금: 지우기 1,000,000원", saving.removed().shown())
        // 자산은 대화가 이름으로 가리키므로 id 대신 이름을 담는다.
        assertEquals<List<Entry>>(listOf(Entry.Remove(Shelf.CHARGE, "club"), Entry.Remove(Shelf.PLAN, "pay"), Entry.Remove(Shelf.ASSET, "시험예금")),
            listOf(club.removed(), pay.removed(), saving.removed()).map { it.entry })
        assertEquals("지웠어요", listOf(club.removed()).savedLabel)
    }

    /** 말한 값이 아니라 저장한 값을 적는다. 화면에서 이름이나 종류를 바꿔도 방금 저장한 기록을 찾는다. */
    @Test
    fun aNewRecordIsTheOneThatWasNotThereBefore() {
        fun saved(entry: Entry, after: Ledger) = assertNotNull(savedCard(entry, ledger, after))
        val charge = saved(Entry.Charge(null, CUSTOM_SERVICE, "새봄연습", amount = 5_000, day = 3),
            ledger.withExpense(Expense("new", "가을연습", 7_000, 9, service = CUSTOM_SERVICE)))
        assertEquals("가을연습: 구분 구독, 금액 7,000원, 결제일 매월 9일", charge.shown())
        assertNull((charge.entry as Entry.Charge).id)
        assertEquals("적금: 구분 적금, 금액 500,000원, 날짜 매월 10일", saved(Entry.Plan(null, BankKind.SAVINGS, "적금"),
            ledger.withBankPlan(BankPlan("new", BankKind.SAVINGS, "적금", 500_000, 10), month)).shown())
        assertEquals("비상금: 구분 입출금·현금, 금액 200,000원", saved(Entry.Asset(null, AssetKind.DEPOSIT, "예금"),
            ledger.withHolding(Holding("new", AssetKind.CASH, "비상금", mapOf(month to 200_000L), now))).shown())
        val record = saved(Entry.Stop("tving", BillingChannel.WEB, now, now + 9),
            ledger.withRecord(FollowUp("new", "tving", BillingChannel.WEB, now, now + 20, false)))
        assertEquals(Entry.Stop("tving", BillingChannel.WEB, now, now + 20), record.entry)
    }

    @Test
    fun anEditedRecordIsFoundByItsId() {
        val charge = savedCard(Entry.Charge("club", CUSTOM_SERVICE, "시험구독", amount = 12_000), ledger, ledger.withExpense(club.copy(name = "가을구독", amount = 13_000)))
        assertEquals("가을구독: 구분 구독, 금액 13,000원, 결제일 매월 5일", charge?.shown())
        assertEquals("club", (charge?.entry as Entry.Charge).id)
        val plan = savedCard(Entry.Plan("pay", BankKind.SALARY, "월급"), ledger, ledger.withBankPlan(pay.copy(amount = 3_100_000), month))
        assertEquals("월급: 구분 월급, 금액 3,100,000원, 날짜 매월 25일", plan?.shown())
        assertEquals("pay", (plan?.entry as Entry.Plan).id)
        val asset = savedCard(Entry.Asset("시험예금", AssetKind.DEPOSIT, "시험예금"), ledger, ledger.withHolding(saving.copy(name = "가을예금", maturity = null)))
        assertEquals("가을예금: 구분 예금, 금액 1,000,000원", asset?.shown())
        assertEquals("시험예금", (asset?.entry as Entry.Asset).before)
        // 고칠 것이 없어 그대로 저장해도 그 기록을 적는다.
        assertEquals(club.card(club).shown(), savedCard(Entry.Charge("club", CUSTOM_SERVICE, "시험구독"), ledger, ledger)?.shown())
    }

    @Test
    fun deletingOnTheScreenLeavesARemovalCard() {
        for ((entry, after, removed) in listOf(
            Triple(Entry.Charge("club", CUSTOM_SERVICE, "시험구독"), ledger.withoutExpense("club"), club.removed()),
            Triple(Entry.Plan("pay", BankKind.SALARY, "월급"), ledger.withoutBankPlan("pay", month), pay.removed()),
            Triple(Entry.Asset("시험예금", AssetKind.DEPOSIT, "시험예금"), ledger.withoutHolding("saving"), saving.removed()),
        )) savedCard(entry, ledger, after).let {
            assertEquals(removed.shown(), it?.shown())
            assertEquals(removed.entry, it?.entry)
        }
    }

    @Test
    fun nothingSavedLeavesNoCard() {
        for (entry in listOf(Entry.Charge(null, CUSTOM_SERVICE, "새봄연습"), Entry.Plan(null, BankKind.SAVINGS, "적금"),
            Entry.Asset(null, AssetKind.DEPOSIT, "예금"), Entry.Stop("tving", BillingChannel.WEB, now, now + 9), Entry.Check("pay")))
            assertNull(savedCard(entry, ledger, ledger))
    }

    @Test
    fun takingItBackIsLoggedByKind() {
        assertEquals(listOf("정기지출 변경 되돌리기", "입출금 변경 되돌리기", "자산 변경 되돌리기", "해지 기록 되돌리기"),
            listOf(club.card(null), pay.card(null), saving.card(null), stop.card()).map { it.entry.undoEvent })
    }
}
