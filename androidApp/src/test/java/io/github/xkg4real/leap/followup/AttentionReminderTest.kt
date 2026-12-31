package io.github.xkg4real.leap.followup

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.time.LocalDate

/** 합성 문구로 실제 수신 경로를 거쳐 잠금 화면과 열기 대상을 확인한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR")
class AttentionReminderTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val manager get() = context.getSystemService(NotificationManager::class.java)!!
    private val card = "com.kbcard.cxh.appcard"
    private val today = LocalDate.now().toEpochDay()
    private val now = System.currentTimeMillis()
    private val record = FollowUp("private", "netflix", BillingChannel.WEB, today - 10, today, true)
        .recordResult(Outcome.CHARGED, today, now - 10_000)
        .expectRefund(10_000, Currency.KRW, today + 5, today, now - 5_000)
    private val book = Ledger(listOf(record), emptyList())
    private val enabled = WatchRules(attention = true, alerts = true)
    private val event = RawNotification(Platform.ANDROID, card, now, key = "test", text = "넷플릭스 3,500원 부분취소")

    @Before fun prepare() {
        TestKeys.register()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
        shadowOf(manager).setNotificationListenerAccessGranted(listenerComponent(context), true)
        FollowUpStore.write(context, book)
        DetectionStore.update(context) { DetectionState(enabled = true, sources = setOf(card)) }
        Reminders.configureWatch(context, WatchRules(), enabled)
    }

    @After fun clear() {
        try {
            WatchStore.clear(context)
            DetectionStore.clear(context)
            File(context.noBackupFilesDir, "follow-ups.v1").delete()
        } finally { TestKeys.unregister() }
    }

    @Test fun aSinglePrivateAlertOpensOnlyTheMatchingRefundWithoutCreditingAnything() {
        assertTrue(PaymentIntake.accept(context, event))
        val notice = manager.activeNotifications.single().notification
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        val message = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT).joinToString { notice.extras.getCharSequence(it).toString() }
        assertFalse(message.any(Char::isDigit) || "넷플릭스" in message || card in message)
        val open = shadowOf(notice.contentIntent)
        assertTrue(open.isImmutable)
        assertEquals(Reminders.SHOW_FOLLOW_UPS, open.savedIntent.action)
        assertEquals(record.id, open.savedIntent.getStringExtra(Reminders.EXTRA_RECORD_ID))
        assertEquals(book, FollowUpStore.read(context))
        manager.cancelAll()
        assertFalse(PaymentIntake.accept(context, event))
        Reminders.onFinancialChange(context, DetectionStore.read(context).payments.single().id)
        assertTrue(Reminders.refresh(context))
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(book, FollowUpStore.read(context))
    }

    @Test fun previousApprovalDoesNotAuthorizeAnotherRecordOrAnAmbiguousReceipt() {
        FollowUpStore.write(context, book.copy(records = listOf(record.copy(remind = false))))
        assertTrue(PaymentIntake.accept(context, event))
        assertTrue(manager.activeNotifications.isEmpty())
        FollowUpStore.write(context, book)
        assertTrue(PaymentIntake.accept(context, event.copy(key = "second")))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun permissionRevocationAndResolutionWithdrawTheNotice() {
        assertTrue(PaymentIntake.accept(context, event))
        assertEquals(1, manager.activeNotifications.size)
        shadowOf(manager).setNotificationListenerAccessGranted(listenerComponent(context), false)
        Reminders.onFinancialChange(context)
        assertTrue(manager.activeNotifications.isEmpty())
        shadowOf(manager).setNotificationListenerAccessGranted(listenerComponent(context), true)
        assertTrue(Reminders.refresh(context))
        assertTrue(manager.activeNotifications.isEmpty())
        assertTrue(PaymentIntake.accept(context, event.copy(key = "rest", postedAtEpochMillis = System.currentTimeMillis(),
            text = "넷플릭스 6,500원 부분취소")))
        assertEquals(1, manager.activeNotifications.size)
        FollowUpStore.write(context, book.copy(records = listOf(record.confirmRefund(10_000, today, System.currentTimeMillis()))))
        assertTrue(Reminders.refresh(context))
        assertTrue(manager.activeNotifications.isEmpty())
    }

    @Test fun disabledAlertsAndBlockedNotificationsCannotPost() {
        val quiet = enabled.copy(alerts = false)
        Reminders.configureWatch(context, enabled, quiet)
        assertTrue(PaymentIntake.accept(context, event))
        assertTrue(manager.activeNotifications.isEmpty())
        Reminders.configureWatch(context, quiet, enabled)
        shadowOf(manager).setNotificationsEnabled(false)
        assertTrue(PaymentIntake.accept(context, event.copy(key = "more", postedAtEpochMillis = System.currentTimeMillis(),
            text = "넷플릭스 6,500원 부분취소")))
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(book, FollowUpStore.read(context))
    }

    @Test fun removingTheSourceOrTurningOffWatchClearsNotificationsAndDeduplicationKeys() {
        assertTrue(PaymentIntake.accept(context, event))
        assertEquals(1, manager.activeNotifications.size)
        DetectionStore.restrict(context) { it.copy(sources = setOf("com.shcard.smartpay")) }
        Reminders.onFinancialChange(context)
        assertTrue(manager.activeNotifications.isEmpty())
        assertFalse(PaymentIntake.accept(context, event.copy(key = "after-opt-out")))
        Reminders.configureWatch(context, enabled, WatchRules())
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(WatchState(), WatchStore.read(context))
        assertEquals(book, FollowUpStore.read(context))
    }

    @Test fun priorSpendingTriggersReviewAndCancellationRetractsIt() {
        val past = listOf(1, 8, 15, 22, 29).map { ago ->
            Payment("old-$ago", "netflix", 10_000, today - ago, now - ago * 86_400_000L, source = paymentSources.getValue(card))
        }
        DetectionStore.update(context) { it.copy(payments = past) }
        assertTrue(PaymentIntake.accept(context, event.copy(text = "넷플릭스 35,000원 승인")))
        val notice = manager.activeNotifications.single().notification
        assertEquals(Reminders.SHOW_WATCH, shadowOf(notice.contentIntent).savedIntent.action)
        assertTrue(PaymentIntake.accept(context, event.copy(key = "reversal", text = "넷플릭스 35,000원 승인 취소")))
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(book, FollowUpStore.read(context))
    }
}
