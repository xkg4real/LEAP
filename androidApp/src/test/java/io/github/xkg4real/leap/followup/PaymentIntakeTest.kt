package io.github.xkg4real.leap.followup

import android.app.Application
import io.github.xkg4real.leap.automation.BankEvent
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.Currency
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.Miss
import io.github.xkg4real.leap.automation.MissReason
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentDetector
import io.github.xkg4real.leap.automation.PaymentIntake
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.automation.monthOf
import io.github.xkg4real.leap.automation.retained
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.concept.AppReading
import io.github.xkg4real.leap.concept.missSummary
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], application = Application::class, qualifiers = "ko-rKR")
class PaymentIntakeTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val source = "com.kbcard.cxh.appcard"
    private val bank = "com.kbstar.kbbank"
    private val shared = "com.kakaobank.channel"
    private val now = ZonedDateTime.now()
    private val today = now.toLocalDate().toEpochDay()

    @Before fun setUp() {
        TestKeys.register()
        DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
    }

    @After fun tearDown() = TestKeys.unregister()

    private fun receipt(at: ZonedDateTime = now.minusMinutes(1)) = RawNotification(
        Platform.ANDROID, source, at.toInstant().toEpochMilli(),
        title = "테스트카드 알림", text = "넷플릭스 15,000원 승인", key = "synthetic-notification-key",
    )

    @Test fun sourceAndConsentAreCheckedBeforeReadingExtras() {
        fun blocked(app: String) {
            assertFalse(PaymentIntake.accept(context, app) { error("Unexpected notification read") })
        }
        blocked("com.kakaobank.channel") // Known but not selected.
        blocked(bank)
        val lookalike = "$source.other"
        DetectionStore.update(context) {
            it.copy(sources = it.sources + lookalike + bank, bankApps = setOf(lookalike))
        }
        blocked(lookalike)
        blocked(bank) // A bank-only package in the payment set is not bank consent.
        DetectionStore.update(context) { it.copy(enabled = false, bankApps = setOf(bank)) }
        blocked(source)
        blocked(bank)
        assertTrue(DetectionStore.read(context).payments.isEmpty())
    }

    @Test fun bankOnlyConsentKeepsNormalizedSalaryOnceWithoutBodyBalanceOrKey() {
        DetectionStore.update(context) { it.copy(sources = emptySet(), bankApps = setOf(bank)) }
        val salary = receipt().copy(sourceApp = bank, title = "입출금 알림",
            text = "합성테스트 급여 3,215,000원 입금 잔액 4,567,890원")
        assertFalse(PaymentIntake.accept(context, source) { error("Card body was read") })
        assertFalse(PaymentIntake.accept(context, bank, { false }) { error("Revoked bank body was read") })
        assertFalse(PaymentIntake.accept(context, salary.copy(isGroupSummary = true)))
        assertFalse(PaymentIntake.accept(context, salary.copy(isOngoing = true)))
        assertFalse(PaymentIntake.accept(context, salary.copy(platform = Platform.IOS)))
        assertFalse(PaymentIntake.accept(context, salary.copy(postedAtEpochMillis = now.minusDays(90).toInstant().toEpochMilli())))
        assertTrue(PaymentIntake.accept(context, salary))
        val revision = DetectionStore.changes.value
        assertFalse(PaymentIntake.accept(context, salary))
        assertEquals(revision, DetectionStore.changes.value)
        val state = DetectionStore.read(context)
        val event = state.bankEvents.single()
        assertEquals(bank, event.source)
        assertEquals(BankKind.SALARY, event.kind)
        assertEquals(3_215_000L, event.amount)
        assertTrue(event.incoming && state.payments.isEmpty())
        val ciphertext = File(context.noBackupFilesDir, "detection.v1").readBytes().decodeToString()
        for (text in listOfNotNull(salary.title, salary.key, "합성테스트", "4567890", "4,567,890")) {
            assertFalse(state.toString().contains(text))
            assertFalse(ciphertext.contains(text))
        }
        assertFalse(ciphertext.contains(bank))
    }

    @Test fun sharedPackageUsesOnlyConsentedParsersAndOneRecordPerNotification() {
        val card = receipt().copy(sourceApp = shared)
        val transfer = card.copy(key = "transfer", text = "자동이체 500,000원")
        DetectionStore.update(context) { it.copy(sources = setOf(shared)) }
        assertFalse(PaymentIntake.accept(context, transfer))
        DetectionStore.update(context) { it.copy(sources = emptySet(), bankApps = setOf(shared)) }
        assertFalse(PaymentIntake.accept(context, card))
        assertTrue(PaymentIntake.accept(context, transfer))
        DetectionStore.update(context) { it.copy(sources = setOf(shared)) }
        assertFalse(PaymentIntake.accept(context, transfer.copy(text = card.text)))
        val bill = card.copy(key = "bill", text = "전기요금 32,000원 출금완료")
        assertTrue(PaymentIntake.accept(context, bill))
        assertFalse(PaymentIntake.accept(context, bill))
        val saved = DetectionStore.read(context)
        assertEquals("power", saved.payments.single().merchantId)
        val event = saved.bankEvents.single()
        assertEquals(BankKind.TRANSFER, event.kind)
        assertEquals(500_000L, event.amount)
        assertFalse(event.incoming)
    }

    @Test fun oneCapacityAndAgeLimitAppliesToBothKindsOfNotificationsAndDismissals() {
        val cards = List(251) { Payment("p-$it", "netflix", 10_000, today, 2L * it) }
        val events = List(251) { BankEvent("b-$it", bank, BankKind.CMA, 30_000L, today, 2L * it + 1, true) }
        val expired = events.last().copy(id = "expired", day = today - 90)
        val saved = DetectionStore.read(context).copy(
            payments = cards.reversed(),
            bankEvents = events.reversed() + expired,
            dismissed = setOf("bank:expired", "bank:b-0", "bank:b-1", "DUPLICATE:p-0:", "INCREASE:p-1:"),
        ).retained(today)
        assertEquals(cards.drop(1), saved.payments)
        assertEquals(events.drop(1), saved.bankEvents)
        assertEquals(setOf("bank:b-1", "INCREASE:p-1:"), saved.dismissed)
    }

    @Test fun invalidOrOutOfWindowNotificationsDoNotChangeStorage() {
        val start = DetectionStore.changes.value
        val raw = receipt()
        assertFalse(PaymentIntake.accept(context, source) { raw.copy(sourceApp = "com.kakaobank.channel") })
        for (event in listOf(
            raw.copy(isGroupSummary = true), raw.copy(isOngoing = true), raw.copy(platform = Platform.IOS),
            raw.copy(text = "넷플릭스 15,000원 승인 거절"), receipt(now.minusDays(90)), receipt(now.plusHours(1)),
        )) assertFalse(PaymentIntake.accept(context, event))
        assertEquals(start, DetectionStore.changes.value)
    }

    @Test fun generalMerchantsRequireOptInAndOnlyNormalizedFieldsSurvive() {
        val raw = receipt().copy(text = "카카오페이 승인 4,500원\n가맹점: 연두커피 강남점\n잔액 123,456원")
        assertFalse(PaymentIntake.accept(context, raw))
        DetectionStore.update(context) { it.copy(includeShops = true) }
        assertTrue(PaymentIntake.accept(context, raw))
        val result = DetectionStore.read(context).payments.single()
        assertEquals("연두커피 강남점", result.displayMerchant)
        assertEquals("카카오페이", result.channel?.label)
        assertEquals("KB Pay", result.source)
        assertFalse(result.toString().contains("123,456"))
        assertFalse(File(context.noBackupFilesDir, "detection.v1").readBytes().decodeToString().contains("연두커피"))
        DetectionStore.update(context) { it.copy(includeShops = false) }
        assertFalse(PaymentIntake.accept(context, raw.copy(key = "second")))
    }

    @Test fun unreadPaymentsAreCountedOncePerMessageWithoutKeepingAnyContent() {
        val raw = receipt().copy(text = "ChatGPT USD 23.45 해외승인 33,900원")
        assertFalse(PaymentIntake.accept(context, raw))
        val revision = DetectionStore.changes.value
        assertFalse("같은 알림이 다시 오면 세지 않는다", PaymentIntake.accept(context, raw))
        assertEquals(revision, DetectionStore.changes.value)
        assertFalse(PaymentIntake.accept(context, raw.copy(key = "second")))
        assertFalse(PaymentIntake.accept(context, raw.copy(key = "third", text = "넷플릭스 승인 1만 3,500원")))
        val state = DetectionStore.read(context)
        val month = monthOf(today)
        assertEquals(setOf(Miss(month, source, MissReason.FOREIGN, 2), Miss(month, source, MissReason.AMOUNT, 1)), state.misses.toSet())
        assertTrue(state.payments.isEmpty())
        val stored = state.toString() + File(context.noBackupFilesDir, "detection.v1").readBytes().decodeToString()
        for (text in listOf("23.45", "33,900", "ChatGPT", "chatgpt", "넷플릭스", "3,500", "synthetic-notification-key")) {
            assertFalse(text, stored.contains(text))
        }
        assertTrue(PaymentIntake.accept(context, receipt()))
        val summary = requireNotNull(DetectionStore.read(context).missSummary(today))
        assertEquals(3, summary.total)
        assertEquals(listOf(MissReason.FOREIGN to 2, MissReason.AMOUNT to 1), summary.reasons)
        assertEquals(listOf(AppReading("KB Pay", read = 1, missed = 3)), summary.apps)
        DetectionStore.clear(context)
        assertTrue(DetectionStore.read(context).misses.isEmpty())
    }

    @Test fun aForeignApprovalIsStoredInItsOwnCurrencyAndNeverCountedAsMissed() {
        assertTrue(PaymentIntake.accept(context, receipt().copy(text = "[해외승인] OPENAI *CHATGPT USD 20.00\n누적 1,234,567원")))
        val state = DetectionStore.read(context)
        val payment = state.payments.single()
        assertEquals("chatgpt", payment.merchantId)
        assertEquals(Currency.USD to 2_000L, payment.currency to payment.amount)
        assertTrue(state.misses.isEmpty())
        assertFalse(state.toString().contains("1,234,567"))
    }

    @Test fun onlySelectedCardAppsAndTheLastThreeMonthsAreCounted() {
        val foreign = receipt().copy(text = "ChatGPT USD 20 승인 28,900원")
        DetectionStore.update(context) { it.copy(sources = emptySet(), bankApps = setOf(bank, shared)) }
        assertFalse(PaymentIntake.accept(context, foreign.copy(sourceApp = bank)))
        assertFalse(PaymentIntake.accept(context, foreign.copy(sourceApp = shared)))
        DetectionStore.update(context) { it.copy(sources = setOf(shared)) }
        // One message read as a bank transfer is not an unread card payment.
        assertTrue(PaymentIntake.accept(context, foreign.copy(sourceApp = shared, key = "transfer", text = "자동이체 500,000원")))
        assertFalse(PaymentIntake.accept(context, foreign.copy(sourceApp = shared, key = "shop", text = "새봄카페 USD 5 승인 7,200원")))
        assertTrue(DetectionStore.read(context).misses.isEmpty())

        val months = (0L..3L).map { monthOf(now.toLocalDate().withDayOfMonth(1).minusMonths(it).toEpochDay()) }
        val kept = DetectionStore.read(context).copy(misses = months.map { Miss(it, shared, MissReason.SHOP, 1) }).retained(today)
        assertEquals(months.take(3), kept.misses.map { it.month })
        assertEquals("지난달 건수는 이번 달에 섞지 않는다", 1, kept.missSummary(today)?.total)
        assertNull(kept.copy(misses = kept.misses.drop(1)).missSummary(today))
    }

    @Test fun replayKeepsOnlyOneNormalizedPaymentAndNoPlaintext() {
        val raw = receipt()
        assertTrue(PaymentIntake.accept(context, raw))
        val revision = DetectionStore.changes.value
        assertFalse(PaymentIntake.accept(context, raw))
        assertEquals(revision, DetectionStore.changes.value)
        val saved = DetectionStore.read(context).payments.single()
        assertEquals("netflix", saved.merchantId)
        assertEquals(15_000, saved.amount)
        assertEquals(raw.postedAtEpochMillis, saved.atMillis)
        val file = File(context.noBackupFilesDir, "detection.v1").readBytes().decodeToString()
        for (privateText in listOfNotNull(raw.title, raw.text, raw.key, source)) {
            assertFalse(saved.toString().contains(privateText))
            assertFalse(file.contains(privateText))
        }
        assertFalse(file.contains(saved.merchantId))
    }

    @Test fun laterReceiptsCanReuseAKeyAndACancellationWithdrawsTheCandidate() {
        fun signals() = PaymentDetector.detect(DetectionStore.read(context).payments, emptyList(), today)
        assertTrue(PaymentIntake.accept(context, receipt(now.minusDays(30))))
        assertTrue(PaymentIntake.accept(context, receipt(now.minusMinutes(5))))
        assertEquals(SignalKind.RECURRING, signals().single().kind)
        assertTrue(PaymentIntake.accept(context, receipt().copy(text = "넷플릭스 15,000원 승인 취소")))
        assertTrue(DetectionStore.read(context).payments.last().cancelled)
        assertTrue(signals().isEmpty())
    }

    @Test fun intakePrunesExpiredAndEvictedPaymentsAlongWithTheirDismissals() {
        fun payment(id: String, at: ZonedDateTime) = Payment(
            id, "netflix", 15_000, at.toLocalDate().toEpochDay(), at.toInstant().toEpochMilli(),
        )
        val expired = payment("expired", now.minusDays(90))
        val oldest = payment("oldest", now.minusDays(89))
        DetectionStore.update(context) {
            it.copy(payments = listOf(expired, oldest), dismissed = setOf("RECURRING:expired:", "INCREASE:oldest:"))
        }
        assertTrue(PaymentIntake.accept(context, receipt(now.minusMinutes(5))))
        val pruned = DetectionStore.read(context)
        assertEquals(2, pruned.payments.size)
        assertEquals(oldest, pruned.payments.first())
        assertEquals(setOf("INCREASE:oldest:"), pruned.dismissed)

        // Seed the limit in one write. The next receipt must evict by time, not insertion order.
        val recent = List(498) { payment("recent-$it", now.minusHours(1).plusSeconds(it.toLong())) }
        DetectionStore.update(context) { it.copy(payments = recent + it.payments) }
        assertTrue(PaymentIntake.accept(context, receipt()))
        val capped = DetectionStore.read(context)
        assertEquals(500, capped.payments.size)
        assertEquals(recent.first(), capped.payments.first())
        assertTrue(capped.dismissed.isEmpty())
    }
}
