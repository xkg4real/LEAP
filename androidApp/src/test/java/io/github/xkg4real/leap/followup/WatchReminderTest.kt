package io.github.xkg4real.leap.followup

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import io.github.xkg4real.leap.automation.*
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import io.github.xkg4real.leap.concept.*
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

/** 암호화 파일, 실제 파서와 수신 경로, 모의 기기 알림까지 연결한다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "ko-rKR")
class WatchReminderTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val manager get() = context.getSystemService(NotificationManager::class.java)!!
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java)!!).scheduledAlarms
    private val card = "com.kbcard.cxh.appcard"
    private val bank = "com.kbstar.kbbank"
    private val first = LocalDate.now().withDayOfMonth(1)
    private val month = YearMonth.of(first.year, first.monthValue)
    private fun LocalDate.at(hour: Int) = atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val salary = BankPlan("pay", BankKind.SALARY, "월급", 2_500_000, 1, checkedMonth = month.toString())
    private val plan = BankPlan("save", BankKind.SAVINGS, "여행 적금", 500_000, 10)
    private val goal = Goal("personal-goal", "여행 자금", GoalKind.SAVINGS, 750_000, month, planIds = setOf(plan.id))
    private val book = Ledger(emptyList(), listOf(Expense("power", "전기요금", 850_000, 5, fixed = true)), listOf(salary, plan), listOf(goal))
    private val rules = WatchRules(SavingsRule(goal.id, 300_000, 200_000), alerts = true)

    @Before fun before() {
        TestKeys.register()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
        shadowOf(manager).setNotificationListenerAccessGranted(listenerComponent(context), true)
        FollowUpStore.write(context, book)
        fun paid(date: LocalDate) = Payment("sale-$date", SHOP, 690_000, date.toEpochDay(), date.at(0),
            source = paymentSources.getValue(card), shop = "예시 마트")
        DetectionStore.update(context) {
            DetectionState(enabled = true, sources = setOf(card), includeShops = true,
                payments = listOf(paid(first.minusMonths(1)), paid(first)))
        }
    }

    @After fun after() {
        try {
            WatchStore.clear(context)
            DetectionStore.clear(context)
            File(context.noBackupFilesDir, "follow-ups.v1").delete()
        } finally { TestKeys.unregister() }
    }

    @Test fun automaticDecreaseIsPrivateAndAnIdenticalEventOrRefreshCannotRepeatIt() {
        Reminders.configureWatch(context, WatchRules(), rules)
        assertTrue(Reminders.refresh(context, first.at(8)))
        assertEquals(first.at(9), alarms.single().triggerAtMs)
        assertEquals(160_000L, WatchStore.read(context).lastExtra)
        assertTrue(manager.activeNotifications.isEmpty())
        val event = RawNotification(Platform.ANDROID, card, System.currentTimeMillis(), key = "synthetic",
            title = "테스트카드 알림", text = "카카오페이 승인 4,500원\n가맹점: 연두커피 강남점\n잔액 123,456원")
        assertTrue(PaymentIntake.accept(context, event))
        val saved = WatchStore.read(context)
        assertEquals(155_500L, saved.lastExtra)
        assertEquals(SavingsChange.LOWER, saved.change)
        val bytes = File(context.noBackupFilesDir, "watch.v1").readBytes().decodeToString()
        assertFalse(goal.id in bytes || "155500" in bytes || "300000" in bytes)
        val notice = manager.activeNotifications.single().notification
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        val text = listOf(Notification.EXTRA_TITLE, Notification.EXTRA_TEXT)
            .joinToString { notice.extras.getCharSequence(it).toString() }
        assertFalse(goal.title in text || card in text || text.any(Char::isDigit))
        val intent = shadowOf(notice.contentIntent)
        assertTrue(intent.isImmutable)
        assertEquals(Reminders.SHOW_WATCH, intent.savedIntent.action)
        assertTrue(intent.savedIntent.extras?.keySet().isNullOrEmpty())
        manager.cancelAll()
        assertFalse(PaymentIntake.accept(context, event))
        assertTrue(Reminders.refresh(context))
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(saved, WatchStore.read(context))
        assertEquals(book, FollowUpStore.read(context))
    }

    @Test fun deniedPermissionsAndOptOutRemoveEstimatesAndStopTheAlarm() {
        Reminders.configureWatch(context, WatchRules(), rules)
        assertTrue(Reminders.refresh(context, first.at(9)))
        assertEquals(160_000L, WatchStore.read(context).lastExtra)
        shadowOf(manager).setNotificationListenerAccessGranted(listenerComponent(context), false)
        assertTrue(Reminders.refresh(context, first.at(10)))
        assertNull(WatchStore.read(context).lastExtra)
        assertTrue(manager.activeNotifications.isEmpty())
        Reminders.configureWatch(context, rules, WatchRules())
        assertTrue(Reminders.refresh(context, first.at(11)))
        assertTrue(alarms.isEmpty())
        assertFalse(File(context.noBackupFilesDir, "watch.v1").exists())
        assertTrue(runCatching { Reminders.configureWatch(context, rules, rules.copy(transfers = true)) }.isFailure)
        assertEquals(WatchState(), WatchStore.read(context))
        assertEquals(book, FollowUpStore.read(context))
    }

    @Test fun oldAmountRequiresUserReviewAndConfirmationClearsTheNotice() {
        val previous = first.minusMonths(1).withDayOfMonth(10)
        val due = first.withDayOfMonth(10)
        val basis = BankEvent("original", bank, BankKind.SAVINGS, 500_000, previous.toEpochDay(), previous.at(9), false)
        val prior = basis.copy(id = "prior", day = due.toEpochDay(), atMillis = due.at(9))
        val changed = plan.copy(amount = 700_000, eventId = basis.id)
        val ledger = book.copy(bankPlans = listOf(salary, changed))
        FollowUpStore.write(context, ledger)
        DetectionStore.update(context) { it.copy(bankApps = setOf(bank), bankEvents = listOf(basis, prior)) }
        Reminders.configureWatch(context, WatchRules(), WatchRules(transfers = true, alerts = true))
        assertTrue(Reminders.refresh(context, due.at(10)))
        assertEquals(Reminders.SHOW_WATCH, shadowOf(manager.activeNotifications.single().notification.contentIntent).savedIntent.action)
        assertEquals(ledger, FollowUpStore.read(context))
        FollowUpStore.write(context, ledger.withBankPlan(changed.copy(checkedMonth = month.toString()), month))
        assertTrue(Reminders.refresh(context, due.at(11)))
        assertTrue(manager.activeNotifications.isEmpty())
        assertTrue(WatchStore.read(context).delivered.isEmpty())
    }

    @Test fun inquiryRecheckReschedulesAndStopsWhenResolved() {
        val day = first.toEpochDay()
        val inquiry = FollowUp("synthetic", "watcha", BillingChannel.WEB, day - 10, day, true)
            .recordResult(Outcome.CHARGED, day)
        fun save(record: FollowUp, offset: Long) {
            FollowUpStore.write(context, Ledger(listOf(record), emptyList()))
            assertTrue(Reminders.refresh(context, first.plusDays(offset).at(9)))
        }
        save(inquiry, 0)
        assertEquals(first.plusDays(3).at(9), alarms.single().triggerAtMs)
        save(inquiry, 3)
        val open = shadowOf(manager.activeNotifications.single().notification.contentIntent).savedIntent
        assertEquals(Reminders.SHOW_FOLLOW_UPS, open.action)
        assertEquals(inquiry.id, open.getStringExtra(Reminders.EXTRA_RECORD_ID))
        val later = inquiry.recheckInquiry(day + 3)
        save(later, 3)
        assertTrue(manager.activeNotifications.isEmpty())
        assertEquals(first.plusDays(6).at(9), alarms.single().triggerAtMs)
        save(later.recordResult(Outcome.RESOLVED, day + 4), 4)
        assertTrue(alarms.isEmpty())
        save(inquiry.copy(remind = false), 5)
        assertTrue(manager.activeNotifications.isEmpty() && alarms.isEmpty())
    }
}
