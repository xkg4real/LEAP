package io.github.xkg4real.leap.followup

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.date.YearMonth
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

    private fun LocalDate.localNine() = atTime(9, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Before fun setUp() {
        TestKeys.register()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(notifications).setNotificationsEnabled(true)
    }

    @After fun tearDown() = TestKeys.unregister()

    @Test fun saveReloadDelete() {
        assertTrue(FollowUpStore.load(context).isEmpty())
        val records = listOf(
            item,
            item.copy(id = "second", remind = false).recordResult(Outcome.CHARGED, today),
            item.copy(id = "confirmed").recordResult(Outcome.NO_CHARGE, today, LocalDate.now().localNine()),
        )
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
        val inputs = listOf(later, soon, item.copy(id = "off", remind = false), item.copy(id = "checked").recordResult(Outcome.CHARGED, today))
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

    @Test fun globalSwitchCancelsAndRecomputesWithoutChangingRecords() {
        val items = listOf(item, item.copy(id = "later", dueDay = today + 3))
        FollowUpStore.save(context, items)
        assertTrue(Reminders.enabled(context))
        assertTrue(Reminders.refresh(context))
        assertEquals(1, alarms.scheduledAlarms.size)
        val oldTarget = notifications.activeNotifications.single().notification.contentIntent

        assertTrue(Reminders.setEnabled(context, false))
        assertFalse(Reminders.enabled(context))
        assertTrue(Reminders.allowed(context))
        assertTrue(shadowOf(oldTarget).isCanceled)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(notifications.activeNotifications.isEmpty())
        assertTrue(Reminders.sync(context, items))
        assertTrue(Reminders.refresh(context))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(notifications.activeNotifications.isEmpty())
        assertEquals(items, FollowUpStore.load(context))

        assertTrue(Reminders.setEnabled(context, true))
        assertTrue(Reminders.refresh(context))
        assertEquals(1, alarms.scheduledAlarms.size)
        assertEquals(1, notifications.activeNotifications.size)
    }

    @Test fun notificationTargetsOnlyTheSingleDueRecordAndClearsStaleLinks() {
        val second = item.copy(id = "second")
        assertTrue(Reminders.sync(context, listOf(item, second.copy(dueDay = today + 2))))
        val firstTarget = shadowOf(notifications.activeNotifications.single().notification.contentIntent)
        assertTrue(firstTarget.isImmutable)
        assertEquals(MainActivity::class.java.name, firstTarget.savedIntent.component?.className)
        assertEquals(Reminders.SHOW_FOLLOW_UPS, firstTarget.savedIntent.action)
        assertEquals(setOf(Reminders.EXTRA_RECORD_ID), firstTarget.savedIntent.extras?.keySet())
        assertEquals(item.id, firstTarget.savedIntent.getStringExtra(Reminders.EXTRA_RECORD_ID))

        assertTrue(Reminders.sync(context, listOf(item, second)))
        val multiple = shadowOf(notifications.activeNotifications.single().notification.contentIntent)
        assertTrue(firstTarget.isCanceled)
        assertFalse(multiple.savedIntent.hasExtra(Reminders.EXTRA_RECORD_ID))

        assertTrue(Reminders.sync(context, listOf(item.recordResult(Outcome.NO_CHARGE, today), second)))
        val last = notifications.activeNotifications.single().notification
        assertTrue(multiple.isCanceled)
        assertEquals(second.id, shadowOf(last.contentIntent).savedIntent.getStringExtra(Reminders.EXTRA_RECORD_ID))
        assertTrue(last.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
        assertTrue(Reminders.sync(context, emptyList()))
        assertTrue(shadowOf(last.contentIntent).isCanceled)
    }

    @Test fun removingPartOfDismissedGroupDoesNotNotifyAgain() {
        val second = item.copy(id = "second")
        assertTrue(Reminders.sync(context, listOf(item, second)))
        notifications.cancelAll()
        assertTrue(Reminders.sync(context, listOf(second)))
        assertTrue(notifications.activeNotifications.isEmpty())
    }

    @Test fun monthlyOptInSharesTheEarliestLocalAlarmWithFollowUps() {
        val day = LocalDate.now()
        val tomorrow = day.plusDays(1)
        val bill = Expense("mobile", "통신비", 12_345, day.dayOfMonth, fixed = true)
        val review = item.copy(dueDay = tomorrow.toEpochDay())
        val beforeNine = day.localNine() - 60_000
        FollowUpStore.write(context, Ledger(listOf(review), listOf(bill)))
        assertFalse(FollowUpStore.read(context).expenses.single().remind)
        assertTrue(Reminders.refresh(context, beforeNine))
        assertEquals(tomorrow.localNine(), alarms.scheduledAlarms.single().triggerAtMs)

        val optedIn = Ledger(listOf(review), listOf(bill.copy(remind = true)))
        FollowUpStore.write(context, optedIn)
        assertEquals(optedIn, FollowUpStore.read(context))
        assertTrue(Reminders.refresh(context, beforeNine))
        assertEquals(day.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        assertTrue(notifications.activeNotifications.isEmpty())

        assertTrue(Reminders.refresh(context, day.localNine()))
        assertEquals(tomorrow.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        val notice = notifications.activeNotifications.single().notification
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        val midnight = tomorrow.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        assertEquals(midnight - day.localNine(), notice.timeoutAfter)
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT)
            .joinToString { notice.extras.getCharSequence(it).toString() }
        assertFalse(text.contains(bill.name) || text.contains("12,345") || text.contains("12345"))
        val target = shadowOf(notice.contentIntent)
        assertTrue(target.isImmutable)
        assertEquals(Reminders.SHOW_ACTIVITY, target.savedIntent.action)
        assertTrue(target.savedIntent.extras?.keySet().isNullOrEmpty())
        notifications.cancelAll()
        assertTrue(Reminders.refresh(context, day.localNine() + 60_000))
        assertTrue(notifications.activeNotifications.isEmpty())
    }

    @Test fun trialsAndYearlyChargesAreAnnouncedBeforeTheyAreCharged() {
        val charge = LocalDate.of(2027, 3, 5)
        fun check(item: Expense, lead: Long) {
            notifications.cancelAll()
            FollowUpStore.write(context, Ledger(emptyList(), listOf(item)))
            val warning = charge.minusDays(lead)
            assertTrue(Reminders.refresh(context, warning.minusDays(3).localNine()))
            assertEquals(warning.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
            assertTrue(notifications.activeNotifications.isEmpty())
            assertTrue(Reminders.refresh(context, warning.localNine()))
            assertEquals(1, notifications.activeNotifications.size)
            assertEquals(charge.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
            // 지운 알림은 결제일까지 다시 띄우지 않는다.
            notifications.cancelAll()
            assertTrue(Reminders.refresh(context, warning.plusDays(1).localNine()))
            assertTrue(notifications.activeNotifications.isEmpty())
            assertTrue(Reminders.refresh(context, charge.localNine()))
            assertEquals(1, notifications.activeNotifications.size)
        }
        val trial = Expense("spotify", "Spotify Premium", 10_900, 5, remind = true, first = charge.toEpochDay(), trial = true)
        check(trial, 2)
        assertEquals("체험이 끝나면 매월 결제일에만 알린다", LocalDate.of(2027, 4, 5).localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        val yearly = trial.copy(id = "tving", service = "tving", trial = false, every = 12, first = charge.minusYears(1).toEpochDay())
        check(yearly, 7)
        assertEquals(LocalDate.of(2028, 2, 27).localNine(), alarms.scheduledAlarms.single().triggerAtMs)

        // 휴대폰이 꺼져 있던 동안 알릴 날이 지났으면 결제일 전에 한 번 알린다.
        notifications.cancelAll()
        FollowUpStore.write(context, Ledger(emptyList(), listOf(yearly.copy(id = "late"))))
        assertTrue(Reminders.refresh(context, charge.minusDays(3).localNine()))
        assertEquals(1, notifications.activeNotifications.size)
        FollowUpStore.write(context, Ledger(emptyList(), listOf(yearly.copy(excludedFrom = YearMonth.of(2027, 3)))))
        assertTrue(Reminders.refresh(context, charge.minusDays(3).localNine()))
        assertTrue(alarms.scheduledAlarms.isEmpty() && notifications.activeNotifications.isEmpty())
    }

    @Test fun day31ClampsForFebruaryAndReturnsToMarch31UntilOptOut() {
        val february = LocalDate.of(2028, 2, 29)
        val bill = Expense("chatgpt", "ChatGPT", 20_000, 31, remind = true)
        FollowUpStore.write(context, Ledger(emptyList(), listOf(bill)))
        assertTrue(Reminders.refresh(context, february.minusDays(1).localNine()))
        assertEquals(february.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        assertTrue(Reminders.refresh(context, february.localNine() + 60_000))
        assertEquals(1, notifications.activeNotifications.size)
        assertEquals(LocalDate.of(2028, 3, 31).localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        assertEquals(31, FollowUpStore.read(context).expenses.single().day)

        FollowUpStore.write(context, Ledger(emptyList(), listOf(bill.copy(remind = false))))
        assertTrue(Reminders.refresh(context, february.localNine() + 120_000))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(notifications.activeNotifications.isEmpty())
    }

    @Test fun excludedScheduleKeepsLastReminderAndCancelsNextMonthEvenOnRefresh() {
        val february = LocalDate.of(2028, 2, 29)
        val march = java.time.YearMonth.from(february).plusMonths(1)
        val chat = Expense("chatgpt", "ChatGPT", 20_000, 31, remind = true)
        val original = Ledger(emptyList(), listOf(chat))
        val scheduled = Ledger(emptyList(), listOf(chat.copy(excludedFrom = YearMonth.of(2028, 3))))
        FollowUpStore.write(context, scheduled)
        assertTrue(Reminders.refresh(context, february.minusDays(1).localNine()))
        assertEquals(february.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        assertTrue(Reminders.refresh(context, february.localNine()))
        assertEquals(1, notifications.activeNotifications.size)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(Reminders.refresh(context, march.atEndOfMonth().localNine()))
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(notifications.activeNotifications.isEmpty())

        FollowUpStore.write(context, original)
        assertTrue(Reminders.refresh(context, march.atDay(1).localNine()))
        assertEquals(march.atEndOfMonth().localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        FollowUpStore.write(context, scheduled)
        assertTrue(Reminders.refresh(context, march.atDay(1).localNine()))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun bankPlanReminderIsPrivateClampsMonthEndAndSkipsOnlyTheCheckedMonth() {
        val february = LocalDate.of(2028, 2, 29)
        val march = LocalDate.of(2028, 3, 31)
        val plan = BankPlan("salary-id", BankKind.SALARY, "개인 급여", 3_456_789L, 31, remind = true,
            eventId = "private-event")
        fun schedule(item: BankPlan, now: Long) {
            FollowUpStore.write(context, Ledger(emptyList(), emptyList(), listOf(item)))
            assertTrue(Reminders.refresh(context, now))
        }
        val checked = plan.copy(checkedMonth = "2028-02")
        val beforeNine = february.localNine() - 60_000
        schedule(plan, beforeNine)
        assertEquals(february.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        schedule(checked, beforeNine)
        assertEquals(march.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        assertTrue(Reminders.refresh(context, february.localNine()))
        assertTrue(notifications.activeNotifications.isEmpty())
        schedule(plan, february.localNine())
        val notice = notifications.activeNotifications.single().notification
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT)
            .joinToString { notice.extras.getCharSequence(it).toString() }
        assertTrue(listOf("급여", "3,456,789", "3456789", plan.id, "private-event", "결제").none { it in text })
        val target = shadowOf(notice.contentIntent)
        assertEquals(Reminders.SHOW_ACTIVITY, target.savedIntent.action)
        assertTrue(target.savedIntent.extras?.keySet().isNullOrEmpty())
        assertEquals(march.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        schedule(checked, february.localNine() + 60_000)
        assertTrue(notifications.activeNotifications.isEmpty())
        assertTrue(target.isCanceled)
        assertTrue(Reminders.refresh(context, march.localNine()))
        assertEquals(1, notifications.activeNotifications.size)
        assertEquals(LocalDate.of(2028, 4, 30).localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        schedule(checked.copy(remind = false), march.localNine() + 60_000)
        assertTrue(alarms.scheduledAlarms.isEmpty())
        assertTrue(notifications.activeNotifications.isEmpty())
    }

    @Test fun bankPlansShareOneAlarmAndRescheduleAfterEditsChecksAndDeletion() {
        val day = LocalDate.of(2027, 12, 20)
        val first = BankPlan("a", BankKind.SAVINGS, "첫 적금", 50_000L, 20, remind = true)
        val second = first.copy(id = "b", day = 21)
        val bill = Expense("mobile", "통신비", 20_000, 22, fixed = true, remind = true)
        val review = item.copy(requestedDay = day.toEpochDay(), dueDay = day.plusDays(3).toEpochDay())
        val original = Ledger(listOf(review), listOf(bill), listOf(first, second))
        fun checkAlarm(ledger: Ledger, expected: LocalDate) {
            FollowUpStore.write(context, ledger)
            assertTrue(Reminders.refresh(context, day.localNine() - 1))
            assertEquals(expected.localNine(), alarms.scheduledAlarms.single().triggerAtMs)
        }
        checkAlarm(original, day)
        checkAlarm(original.copy(bankPlans = listOf(first.copy(checkedMonth = "2027-12"), second)), day.plusDays(1))
        checkAlarm(original.copy(bankPlans = listOf(second.copy(day = 25))), day.plusDays(2))
        checkAlarm(original.copy(expenses = emptyList(), bankPlans = emptyList()), day.plusDays(3))
        checkAlarm(Ledger(emptyList(), emptyList(), listOf(first.copy(checkedMonth = "2027-12"))),
            LocalDate.of(2028, 1, 20))
        assertTrue(Reminders.setEnabled(context, false))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }

    @Test fun mixedNoticeOpensActivityFeedUntilOnlyTheFollowUpRemains() {
        val day = LocalDate.now()
        val bill = Expense("power", "전기요금", 32_000, day.dayOfMonth, fixed = true, remind = true)
        val review = item
        val afterNine = day.localNine() + 60_000
        FollowUpStore.write(context, Ledger(listOf(review), listOf(bill)))
        assertTrue(Reminders.refresh(context, afterNine))
        val notice = notifications.activeNotifications.single().notification
        assertEquals(0L, notice.timeoutAfter)
        val mixed = shadowOf(notice.contentIntent)
        assertEquals(Reminders.SHOW_ACTIVITY, mixed.savedIntent.action)
        assertTrue(mixed.savedIntent.extras?.keySet().isNullOrEmpty())

        FollowUpStore.write(context, Ledger(listOf(review), listOf(bill.copy(remind = false))))
        assertTrue(Reminders.refresh(context, afterNine))
        assertTrue(mixed.isCanceled)
        val remaining = shadowOf(notifications.activeNotifications.single().notification.contentIntent).savedIntent
        assertEquals(Reminders.SHOW_FOLLOW_UPS, remaining.action)
        assertEquals(review.id, remaining.getStringExtra(Reminders.EXTRA_RECORD_ID))
        assertTrue(alarms.scheduledAlarms.isEmpty())
    }
}
