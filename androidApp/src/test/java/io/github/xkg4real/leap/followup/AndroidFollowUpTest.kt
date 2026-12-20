package io.github.xkg4real.leap.followup

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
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
class AndroidFollowUpTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java)!!)
    private val notifications get() = context.getSystemService(NotificationManager::class.java)!!
    private val today get() = LocalDate.now().toEpochDay()
    private val item get() = FollowUp("example", "chatgpt", BillingChannel.GOOGLE_PLAY, today - 3, today - 1, true)
    private val savedFile get() = File(context.noBackupFilesDir, "follow-ups.v1")

    @Before fun setUp() {
        TestKeys.register()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(true)
    }

    @After fun tearDown() = TestKeys.unregister()

    @Test fun saveReloadDelete() {
        assertTrue(FollowUpStore.load(context).isEmpty())
        val records = listOf(item, item.copy(id = "second", remind = false).recordResult(Outcome.CHARGED, today))
        FollowUpStore.save(context, records)
        assertEquals(records, FollowUpStore.load(context))
        val first = savedFile.readBytes()
        assertFalse(first.decodeToString().contains(item.serviceId))
        FollowUpStore.save(context, records)
        assertFalse(first.contentEquals(savedFile.readBytes()))
        assertEquals(records, FollowUpStore.load(context))
        FollowUpStore.save(context, emptyList())
        assertTrue(FollowUpStore.load(context).isEmpty())
    }

    @Test fun interruptedWriteRestoresLegacyBackup() {
        FollowUpStore.save(context, listOf(item))
        check(savedFile.renameTo(File(savedFile.path + ".bak")))
        assertEquals(listOf(item), FollowUpStore.load(context))
    }

    @Test fun readerRejectsCorruption() {
        FollowUpStore.save(context, listOf(item))
        val bytes = savedFile.readBytes()
        bytes[bytes.lastIndex] = bytes.last().inc()
        savedFile.writeBytes(bytes)
        assertThrows(Exception::class.java) { FollowUpStore.load(context) }
        assertArrayEquals(bytes, savedFile.readBytes())
    }

    @Test fun doesNotRegenerateMissingKey() {
        FollowUpStore.save(context, listOf(item))
        val bytes = savedFile.readBytes()
        TestKeys.unregister()
        TestKeys.register()
        assertThrows(Exception::class.java) { FollowUpStore.load(context) }
        assertThrows(Exception::class.java) { FollowUpStore.save(context, emptyList()) }
        assertArrayEquals(bytes, savedFile.readBytes())
    }

    @Test fun appointmentIsOnlyOnceForEarliestPendingAtLocalNine() {
        val tomorrow = LocalDate.now().plusDays(1)
        val soon = item.copy(dueDay = tomorrow.toEpochDay())
        val later = item.copy(id = "second", dueDay = today + 10)
        val inputs = listOf(later, soon, item.copy(remind = false), item.recordResult(Outcome.CHARGED, today))
        assertTrue(Reminders.sync(context, inputs))
        assertTrue(Reminders.sync(context, inputs))
        assertEquals(1, alarms.scheduledAlarms.size)
        assertEquals(tomorrow.atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(),
            alarms.scheduledAlarms.single().triggerAtMs)
        assertTrue(notifications.activeNotifications.isEmpty())
        assertTrue(Reminders.sync(context, emptyList()))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun notificationDoesNotExposeServiceAndCanBeDismissed() {
        assertTrue(Reminders.sync(context, listOf(item)))
        val posted = notifications.activeNotifications.single().notification
        assertFalse(posted.extras.getString(Notification.EXTRA_TITLE)!!.contains(item.service.name))
        assertFalse(posted.extras.getString(Notification.EXTRA_TEXT)!!.contains(item.service.name))
        assertEquals(Notification.VISIBILITY_PRIVATE, posted.visibility)
        notifications.cancelAll()
        assertTrue(Reminders.sync(context, listOf(item)))
        assertTrue(notifications.activeNotifications.isEmpty())
        assertTrue(Reminders.sync(context, listOf(item.copy(id = "another"))))
        assertEquals(1, notifications.activeNotifications.size)
        assertTrue(Reminders.sync(context, emptyList()))
        assertTrue(notifications.activeNotifications.isEmpty())
    }

    @Test fun permissionRevocationClearsAlarm() {
        val inputs = listOf(item, item.copy(id = "future", dueDay = today + 2))
        assertTrue(Reminders.sync(context, inputs))
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            shadowOf(notifications).setNotificationsEnabled(false)
        }
        assertFalse(Reminders.allowed(context))
        assertFalse(Reminders.sync(context, inputs))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(notifications.activeNotifications.isEmpty())
        assertTrue(Reminders.sync(context, listOf(item.copy(remind = false))))
    }
}
