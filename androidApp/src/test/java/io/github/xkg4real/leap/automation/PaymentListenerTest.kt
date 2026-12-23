package io.github.xkg4real.leap.automation

import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.service.notification.StatusBarNotification
import io.github.xkg4real.leap.followup.TestKeys
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.ZonedDateTime

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], qualifiers = "ko-rKR")
class PaymentListenerTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val source = "com.kbcard.cxh.appcard"

    private fun grant(enabled: Boolean) {
        val component = listenerComponent(context)
        if (Build.VERSION.SDK_INT >= 27) {
            shadowOf(context.getSystemService(NotificationManager::class.java)!!)
                .setNotificationListenerAccessGranted(component, enabled)
        } else {
            Settings.Secure.putString(context.contentResolver, "enabled_notification_listeners",
                if (enabled) component.flattenToString() else "")
        }
        assertEquals(enabled, detectionGranted(context))
    }

    @Test fun accessRevokedAfterDispatchPreventsReadingTheBody() {
        TestKeys.register()
        try {
            DetectionStore.update(context) { it.copy(enabled = true, sources = setOf(source)) }
            grant(true)
            val dispatched = detectionGranted(context)
            grant(false)
            assertTrue(dispatched)
            assertFalse(PaymentIntake.accept(context, source, { detectionGranted(context) }) {
                error("Unexpected notification read")
            })
            assertTrue(DetectionStore.read(context).payments.isEmpty())
        } finally {
            TestKeys.unregister()
        }
    }

    @Test fun androidCallbacksOnlyProcessSelectedEligibleReceiptsInOrder() {
        TestKeys.register()
        val service = Robolectric.buildService(PaymentListener::class.java).create()
        try {
            val bank = "com.kbstar.kbbank"
            DetectionStore.update(context) {
                it.copy(enabled = true, sources = setOf(source), bankApps = setOf(bank))
            }
            grant(true)
            val latest = ZonedDateTime.now().minusMinutes(1)
            fun post(id: Int, text: String, day: Long = 0L, flags: Int = 0, pkg: String = source) {
                val notification = Notification().also {
                    it.flags = flags
                    it.extras.putCharSequence(Notification.EXTRA_TITLE, if (pkg == bank) "입출금 알림" else "승인 결과")
                    it.extras.putCharSequence(Notification.EXTRA_BIG_TEXT, text)
                }
                @Suppress("DEPRECATION") // Public test constructor available on Android 8 through 17.
                val event = StatusBarNotification(pkg, pkg, id, null, 1001, 1, 0, notification,
                    Process.myUserHandle(), latest.minusDays(day).toInstant().toEpochMilli())
                service.get().onNotificationPosted(event)
            }
            val starting = DetectionStore.changes.value
            post(1, "넷플릭스 13,500원 승인", 30)
            post(2, "Claude 18,000원 승인", flags = Notification.FLAG_GROUP_SUMMARY)
            post(3, "Claude 18,000원 승인", flags = Notification.FLAG_ONGOING_EVENT)
            post(4, "Claude 18,000원 승인", pkg = "com.kakaobank.channel")
            post(5, "Claude 18,000원 승인" + " ".repeat(4100) + "거절")
            post(6, "넷플릭스 17,000원 승인")
            post(7, "급여 3,215,000원 입금", pkg = bank)
            post(7, "급여 3,215,000원 입금", pkg = bank)
            post(8, "적금 자동이체 300,000원", pkg = bank)
            runBlocking { withTimeout(6000) { DetectionStore.changes.first { it >= starting + 4 } } }
            val saved = DetectionStore.read(context)
            assertEquals(listOf(BankKind.SALARY, BankKind.SAVINGS), saved.bankEvents.map { it.kind })
            val all = saved.payments
            assertEquals(listOf(13_500L, 17_000L), all.map { it.amount })
            assertEquals(SignalKind.INCREASE, PaymentDetector.detect(all, emptyList(), all.last().day).single().kind)
            grant(false)
        } finally {
            service.destroy()
            TestKeys.unregister()
        }
    }
}
