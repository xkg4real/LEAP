package io.github.xkg4real.leap.followup

import android.app.Application
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.automation.PaymentDetector
import io.github.xkg4real.leap.automation.PaymentIntake
import io.github.xkg4real.leap.automation.SignalKind
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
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
        val lookalike = "$source.other"
        DetectionStore.update(context) { it.copy(sources = it.sources + lookalike) }
        blocked(lookalike)
        DetectionStore.update(context) { it.copy(enabled = false) }
        blocked(source)
        assertTrue(DetectionStore.read(context).payments.isEmpty())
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
