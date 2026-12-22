package io.github.xkg4real.leap.followup

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import io.github.xkg4real.leap.concept.CheckTask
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
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], qualifiers = "ko-rKR")
class TaskReminderTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java)!!)
    private val manager get() = context.getSystemService(NotificationManager::class.java)!!
    private val jan = LocalDate.of(2027, 1, 31)
    private val feb = LocalDate.of(2027, 2, 28)
    private val mar = LocalDate.of(2027, 3, 31)
    private val task = CheckTask("fake-task", "여행 점검", jan.toEpochDay(), remind = true)
    private val ledger = Ledger(emptyList(), emptyList(), tasks = listOf(task))
    private fun LocalDate.nine() = atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before fun setUp() {
        TestKeys.register()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
    }

    @After fun tearDown() = TestKeys.unregister()

    private fun saveAndRefresh(next: Ledger, now: Long) {
        FollowUpStore.write(context, next)
        assertEquals(next, FollowUpStore.read(context))
        assertTrue(Reminders.refresh(context, now))
    }

    @Test fun oneTimeReviewIsPrivateAndCancelledWhenCompletedOrDeleted() {
        saveAndRefresh(ledger, jan.nine() - 1)
        assertEquals(jan.nine(), alarms.scheduledAlarms.single().triggerAtMs)
        assertFalse(File(context.noBackupFilesDir, "follow-ups.v1").readBytes().decodeToString().contains(task.title))
        assertTrue(Reminders.refresh(context, jan.nine()))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        val notice = manager.activeNotifications.single().notification
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT)
            .joinToString { notice.extras.getCharSequence(it).toString() }
        assertFalse(text.contains(task.title) || text.contains(task.id))
        val target = shadowOf(notice.contentIntent)
        assertTrue(target.isImmutable)
        assertEquals(Reminders.SHOW_ACTIVITY, target.savedIntent.action)
        assertTrue(target.savedIntent.extras?.keySet().isNullOrEmpty())
        manager.cancelAll()
        assertTrue(Reminders.refresh(context, feb.nine()))
        assertTrue(manager.activeNotifications.isEmpty())
        val completed = task.complete(feb.toEpochDay())
        saveAndRefresh(ledger.copy(tasks = listOf(completed)), feb.nine())
        assertTrue(target.isCanceled)
        assertTrue(manager.activeNotifications.isEmpty())
        val edited = task.copy(dueDay = mar.toEpochDay())
        saveAndRefresh(ledger.copy(tasks = listOf(edited)), feb.nine())
        assertEquals(mar.nine(), alarms.scheduledAlarms.single().triggerAtMs)
        saveAndRefresh(ledger.copy(tasks = emptyList()), feb.nine())
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun combinedNoticeReturnsToTheRemainingSubscriptionAfterReview() {
        val record = FollowUp("example", "chatgpt", BillingChannel.GOOGLE_PLAY,
            jan.minusDays(3).toEpochDay(), jan.toEpochDay(), true)
        val both = ledger.copy(records = listOf(record))
        saveAndRefresh(both, jan.nine())
        val mixed = shadowOf(manager.activeNotifications.single().notification.contentIntent)
        assertEquals(Reminders.SHOW_ACTIVITY, mixed.savedIntent.action)
        assertTrue(mixed.savedIntent.extras?.keySet().isNullOrEmpty())
        saveAndRefresh(both.copy(tasks = listOf(task.complete(jan.toEpochDay()))), jan.nine())
        assertTrue(mixed.isCanceled)
        val remaining = shadowOf(manager.activeNotifications.single().notification.contentIntent)
        assertEquals(Reminders.SHOW_FOLLOW_UPS, remaining.savedIntent.action)
        assertEquals(record.id, remaining.savedIntent.getStringExtra(Reminders.EXTRA_RECORD_ID))
    }

    @Test fun recurrenceSurvivesMonthEndDismissalAndGlobalOptOut() {
        val monthly = task.copy(monthly = true)
        val original = ledger.copy(tasks = listOf(monthly))
        saveAndRefresh(original, jan.nine())
        assertEquals(feb.nine(), alarms.scheduledAlarms.single().triggerAtMs)
        manager.cancelAll()
        assertTrue(Reminders.refresh(context, feb.nine() - 1))
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(feb.nine(), alarms.scheduledAlarms.single().triggerAtMs)
        assertTrue(Reminders.refresh(context, feb.nine()))
        assertEquals(1, manager.activeNotifications.size)
        assertEquals(mar.nine(), alarms.scheduledAlarms.single().triggerAtMs)
        assertTrue(FollowUpStore.read(context).tasks.single().completedDays.isEmpty())
        val reviewed = monthly.complete(feb.toEpochDay())
        saveAndRefresh(ledger.copy(tasks = listOf(reviewed)), feb.nine())
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(mar.nine(), alarms.scheduledAlarms.single().triggerAtMs)
        assertTrue(Reminders.setEnabled(context, false))
        assertTrue(Reminders.refresh(context, mar.nine()))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(manager.activeNotifications.isEmpty())
        assertTrue(Reminders.setEnabled(context, true))
        assertTrue(Reminders.refresh(context, mar.nine()))
        assertEquals(1, manager.activeNotifications.size)
        saveAndRefresh(ledger.copy(tasks = listOf(reviewed.copy(remind = false))), mar.nine())
        assertTrue(manager.activeNotifications.isEmpty())
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }
}
