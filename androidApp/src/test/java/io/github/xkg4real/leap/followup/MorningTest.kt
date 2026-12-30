package io.github.xkg4real.leap.followup

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import io.github.xkg4real.leap.assistant.AssetKind
import io.github.xkg4real.leap.assistant.CUSTOM_SERVICE
import io.github.xkg4real.leap.automation.BankKind
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.Payment
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Goal
import io.github.xkg4real.leap.concept.GoalKind
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.chores
import io.github.xkg4real.leap.concept.ideas
import io.github.xkg4real.leap.concept.liveState
import io.github.xkg4real.leap.date.YearMonth
import io.github.xkg4real.leap.date.LocalDate as Day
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
import kotlin.random.Random

/** 아침 9시에 새로 생긴 할 일이 몇 가지인지 알린다. AI와 네트워크를 쓰지 않아 스토어판에도 있다. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [26, 35], qualifiers = "ko-rKR")
class MorningTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val alarms get() = shadowOf(context.getSystemService(AlarmManager::class.java)!!)
    private val manager get() = context.getSystemService(NotificationManager::class.java)!!
    private val day = LocalDate.of(2027, 3, 10)
    private val task = CheckTask("task-id", "비밀 여행 점검", day.toEpochDay())
    /** 사흘 뒤에 한 해치가 나간다. 제안에는 나오지만 알림은 켜지 않았다. */
    private val yearly = Expense("tving", "비밀 구독", 129_000, 13, service = "tving", every = 12, first = day.plusDays(3).toEpochDay())
    private val ledger = Ledger(emptyList(), listOf(yearly), tasks = listOf(task))

    private fun LocalDate.at(hour: Int) = atTime(hour, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val notices get() = manager.activeNotifications.associate { it.id to it.notification }
    private fun title() = notices.getValue(2).extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private fun next() = alarms.scheduledAlarms.single().triggerAtMs
    /** 화면 없이 울렸다. */
    private fun ring(now: Long) = assertTrue(Reminders.refresh(context, now))

    @Before fun setUp() {
        TestKeys.register()
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
        FollowUpStore.write(context, ledger)
    }

    @After fun tearDown() {
        for (name in listOf("follow-ups.v1", "detection.v1")) File(context.noBackupFilesDir, name).delete()
        TestKeys.unregister()
    }

    @Test fun nothingIsScheduledUntilItIsTurnedOnAndTurningItOffStopsIt() {
        assertFalse(Reminders.morning(context))
        ring(day.at(9))
        assertTrue(alarms.scheduledAlarms.isEmpty() && notices.isEmpty())
        assertTrue(Reminders.setMorning(context, true))
        ring(day.at(8))
        assertEquals(day.at(9), next())
        ring(day.at(9))
        assertEquals(setOf(2), notices.keys)
        assertEquals(day.plusDays(1).at(9), next())
        assertTrue(Reminders.setMorning(context, false))
        assertTrue("끄면 떠 있던 알림도 거둔다", notices.isEmpty())
        ring(day.at(10))
        assertTrue(alarms.scheduledAlarms.isEmpty() && notices.isEmpty())
    }

    @Test fun theNoticeSaysOnlyHowManyAndOpensToday() {
        Reminders.setMorning(context, true)
        ring(day.at(9))
        val notice = notices.getValue(2)
        assertEquals("LEAP이 살펴본 할 일이 2가지 있어요", title())
        val said = title() + notice.extras.getCharSequence(Notification.EXTRA_TEXT)
        assertEquals("건수 말고는 숫자가 없다", "2", said.filter { it.isDigit() })
        assertTrue(listOf("비밀", "티빙", "원", "tving", "task").none { it in said })
        assertEquals(Notification.VISIBILITY_PRIVATE, notice.visibility)
        assertEquals("오늘이 지나면 스스로 닫힌다", day.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() - day.at(9), notice.timeoutAfter)
        assertEquals("daily", notice.channelId)
        assertEquals("아침 살펴보기", manager.getNotificationChannel("daily").name.toString())
        assertNull("일정 알림의 채널과 섞지 않는다", manager.getNotificationChannel("follow_up"))
        val target = shadowOf(notice.contentIntent)
        assertTrue(target.isImmutable)
        assertEquals(Reminders.SHOW_TODAY, target.savedIntent.action)
        assertTrue(target.savedIntent.extras?.keySet().isNullOrEmpty())
        // 휴대폰 설정에 남는 것에도 이름과 원래 키가 없다.
        val kept = context.getSharedPreferences("follow_up_reminders", 0).all.toString()
        assertTrue(listOf("비밀", "task-id", "tving").none { it in kept })
    }

    @Test fun theSameThingIsNeverToldTwiceAndOnlyNewOnesAreCounted() {
        Reminders.setMorning(context, true)
        ring(day.at(9))
        manager.cancelAll()
        ring(day.at(9) + 60_000)
        ring(day.plusDays(1).at(9))
        assertTrue("어제 알린 것뿐이다", notices.isEmpty())
        assertEquals(day.plusDays(2).at(9), next())
        val second = task.copy(id = "second", dueDay = day.plusDays(2).toEpochDay())
        FollowUpStore.write(context, ledger.copy(tasks = listOf(task, second)))
        ring(day.plusDays(2).at(9))
        assertEquals("LEAP이 살펴본 할 일이 1가지 있어요", title())
        // 매달 하는 점검은 다음 달에 새로 생긴 일이다.
        manager.cancelAll()
        val monthly = task.copy(monthly = true)
        FollowUpStore.write(context, Ledger(emptyList(), emptyList(), tasks = listOf(monthly)))
        ring(day.plusMonths(1).at(9))
        assertEquals("LEAP이 살펴본 할 일이 1가지 있어요", title())
        FollowUpStore.write(context, Ledger(emptyList(), emptyList()))
        manager.cancelAll()
        ring(day.plusMonths(1).plusDays(1).at(9))
        assertTrue("할 일이 없으면 알리지 않는다", notices.isEmpty())
        assertEquals(day.plusMonths(1).plusDays(2).at(9), next())
    }

    @Test fun whatWasSeenInTheAppIsNotTold() {
        Reminders.setMorning(context, true)
        // 9시 전에 앱을 열어 보았다.
        assertTrue(Reminders.refresh(context, day.at(8), seen = true))
        assertEquals(day.at(9), next())
        ring(day.at(9))
        assertTrue(notices.isEmpty())
        // 절전 때문에 늦은 알람보다 먼저 앱을 열었다.
        val later = day.plusDays(1)
        FollowUpStore.write(context, ledger.copy(tasks = listOf(task, task.copy(id = "second"))))
        assertTrue(Reminders.refresh(context, later.at(10), seen = true))
        ring(later.at(11))
        assertTrue(notices.isEmpty())
        // 떠 있던 알림은 앱을 열면 사라진다.
        FollowUpStore.write(context, ledger.copy(tasks = listOf(task, task.copy(id = "third"))))
        ring(later.plusDays(1).at(9))
        assertEquals(setOf(2), notices.keys)
        assertTrue(Reminders.refresh(context, later.plusDays(1).at(12), seen = true))
        assertTrue(notices.isEmpty())
    }

    @Test fun anIdeaHiddenForTheDayDoesNotComeBackAsNews() {
        Reminders.setMorning(context, true)
        val hidden = ledger.copy(tasks = emptyList(), ideaPauses = mapOf(ledger.ideas(day.toEpochDay()).single().key to day.toEpochDay() + 1))
        FollowUpStore.write(context, hidden)
        ring(day.at(9))
        assertTrue(notices.isEmpty())
        ring(day.plusDays(1).at(9))
        assertTrue(notices.isEmpty())
    }

    /** 두 알림이 한꺼번에 울리지 않는다. 그날 세지 않은 것은 다음 날 아침에 알린다. */
    @Test fun onADayWithAScheduleNoticeTheMorningOneWaits() {
        Reminders.setMorning(context, true)
        val bill = Expense("mobile", "통신비", 42_000, day.dayOfMonth, fixed = true, remind = true)
        FollowUpStore.write(context, ledger.copy(expenses = listOf(yearly, bill)))
        ring(day.at(8))
        assertEquals("알람은 하나다", day.at(9), next())
        ring(day.at(9))
        assertEquals(setOf(1), notices.keys)
        ring(day.at(10))
        assertEquals(setOf(1), notices.keys)
        assertEquals(day.plusDays(1).at(9), next())
        ring(day.plusDays(1).at(9))
        assertEquals("LEAP이 살펴본 할 일이 2가지 있어요", title())
    }

    /** 일정 알림이 알리는 점검과 해지 기록은 두 번 알리지 않는다. 일정 알림을 껐으면 여기서 센다. */
    @Test fun whatTheScheduleNoticeTellsIsCountedOnlyWhenThatIsOff() {
        Reminders.setMorning(context, true)
        val record = FollowUp("record-id", "chatgpt", BillingChannel.GOOGLE_PLAY, day.toEpochDay() - 3, day.toEpochDay() - 1, true)
        val both = Ledger(listOf(record), emptyList(), tasks = listOf(task.copy(remind = true, dueDay = day.toEpochDay() - 1)))
        FollowUpStore.write(context, both)
        ring(day.at(9))
        assertEquals(setOf(1), notices.keys)
        manager.cancelAll()
        ring(day.plusDays(1).at(9))
        assertTrue(notices.isEmpty())
        assertTrue(Reminders.setEnabled(context, false))
        ring(day.plusDays(2).at(9))
        assertEquals("LEAP이 살펴본 할 일이 2가지 있어요", title())
        assertEquals("일정 알림을 꺼도 아침 알람은 남는다", day.plusDays(3).at(9), next())
    }

    @Test fun withoutPermissionOrWithTheChannelBlockedNothingIsScheduled() {
        Reminders.setMorning(context, true)
        ring(day.at(8))
        if (Build.VERSION.SDK_INT >= 33) shadowOf(context).denyPermissions(Manifest.permission.POST_NOTIFICATIONS) else shadowOf(manager).setNotificationsEnabled(false)
        assertFalse(Reminders.morningAllowed(context))
        ring(day.at(9))
        assertTrue(alarms.scheduledAlarms.isEmpty() && notices.isEmpty())
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        shadowOf(manager).setNotificationsEnabled(true)
        manager.createNotificationChannel(NotificationChannel("daily", "아침 살펴보기", NotificationManager.IMPORTANCE_NONE))
        assertTrue("일정 알림은 따로 켜고 끈다", Reminders.allowed(context) && !Reminders.morningAllowed(context))
        ring(day.at(9))
        assertTrue(alarms.scheduledAlarms.isEmpty() && notices.isEmpty())
    }

    /** 화면이 고른 것과 같은 규칙으로 감지한 결제까지 센다. */
    @Test fun paymentsReadFromNotificationsAreCountedToo() {
        Reminders.setMorning(context, true)
        val noon = day.minusDays(1).at(12)
        fun paid(id: String, at: Long) = Payment(id, "netflix", 17_000, day.minusDays(1).toEpochDay(), at)
        DetectionStore.update(context) { it.copy(payments = listOf(paid("a", noon), paid("b", noon + 3_600_000))) }
        FollowUpStore.write(context, Ledger(emptyList(), emptyList()))
        ring(day.at(9))
        assertEquals("LEAP이 살펴본 할 일이 1가지 있어요", title())
        assertTrue("넷플릭스" !in title() && "17" !in title())
        // 해지한 구독이 다시 결제된 것은 제안이 아니라 오늘 화면의 맨 위에 있다. 이미 확인한 기록이어도 새 일이다.
        manager.cancelAll()
        val stopped = FollowUp("record-id", "netflix", BillingChannel.WEB, day.minusDays(20).toEpochDay(), day.minusDays(10).toEpochDay(), false)
        DetectionStore.update(context) { it.copy(payments = listOf(paid("c", noon))) }
        FollowUpStore.write(context, Ledger(listOf(stopped), emptyList()))
        ring(day.plusDays(1).at(9))
        assertEquals("LEAP이 살펴본 할 일이 1가지 있어요", title())
    }

    /** 감지 파일을 잠시 읽지 못했다고 전에 알린 것을 잊지 않는다. */
    @Test fun whatWasToldIsRememberedWhileTheDetectionFileCannotBeRead() {
        Reminders.setMorning(context, true)
        val noon = day.minusDays(1).at(12)
        DetectionStore.update(context) { it.copy(payments = listOf(0L, 3_600_000L).map { later -> Payment("p$later", "netflix", 17_000, day.minusDays(1).toEpochDay(), noon + later) }) }
        FollowUpStore.write(context, Ledger(emptyList(), emptyList()))
        ring(day.at(9))
        assertEquals("LEAP이 살펴본 할 일이 1가지 있어요", title())
        manager.cancelAll()
        val file = File(context.noBackupFilesDir, "detection.v1")
        val kept = file.readBytes()
        file.writeBytes(ByteArray(64))
        ring(day.plusDays(1).at(9))
        file.writeBytes(kept)
        ring(day.plusDays(2).at(9))
        assertTrue(notices.isEmpty())
    }

    @Test fun anIdeaPutOffToALaterDayIsCountedOnThatDay() {
        val idea = ledger.ideas(day.toEpochDay()).single()
        fun chores(due: LocalDate, today: LocalDate) = liveState(ledger.copy(tasks = listOf(task.copy(dueDay = due.toEpochDay(), ideaKey = idea.key))), today.toEpochDay())
            .copy(reminders = false).chores(DetectionStore.read(context), includePaused = false)
        assertEquals(emptySet<String>(), chores(day.plusDays(1), day))
        assertEquals("제안과 점검을 따로 세지 않는다", setOf("check:task-id:${day.plusDays(1).toEpochDay()}"), chores(day.plusDays(1), day.plusDays(1)))
    }

    /** 아이폰이 앱을 연 날에 미리 센 날짜와 수가, 여기서 아침마다 새로 센 것과 같다. 한쪽의 규칙만 바뀌면 여기서 걸린다. */
    @Test fun countingAheadMatchesLookingEveryMorning() {
        val random = Random(27)
        var told = 0
        repeat(24) { round ->
            val open = day.plusDays(random.nextLong(0, 300))
            val ledger = made(random, open.toEpochDay())
            val schedules = random.nextBoolean()
            context.getSharedPreferences("follow_up_reminders", 0).edit().clear().commit()
            manager.cancelAll()
            FollowUpStore.write(context, ledger)
            assertTrue(Reminders.setEnabled(context, schedules) && Reminders.setMorning(context, true))
            // 9시 전에 열었으면 그날 9시에도 한 번 울린다.
            Reminders.refresh(context, open.at(if (random.nextBoolean()) 8 else 10), seen = true)
            val rung = (0L..60L).mapNotNull { later ->
                manager.cancel(2)
                Reminders.refresh(context, open.plusDays(later).at(9))
                notices[2]?.let { Morning(open.toEpochDay() + later, title().filter(Char::isDigit).toInt()) }
            }
            val ahead = ledger.mornings(Day.ofEpochDay(open.toEpochDay()), schedules, days = 60)
            assertEquals("$round. 일정 알림 $schedules, $open, $ledger", rung, ahead)
            told += rung.size
        }
        assertTrue("알림이 나간 날이 넉넉해야 견준 뜻이 있다: $told", told >= 40)
    }

    /** 지어낸 기록 한 벌. 정기지출, 입출금, 자산, 목표, 점검, 해지 기록과 숨긴 제안을 섞는다. */
    private fun made(random: Random, now: Long): Ledger {
        fun <T> some(most: Int, one: (Int) -> T) = List(random.nextInt(0, most + 1), one)
        fun month(day: Long) = YearMonth.from(Day.ofEpochDay(day))
        val expenses = some(6) { i ->
            val every = listOf(1, 1, 3, 12).random(random)
            val first = if (every == 1) null else now + random.nextInt(0, 90)
            Expense("e$i", "시험구독$i", 5_000L * (i + 1), first?.let { LocalDate.ofEpochDay(it).dayOfMonth } ?: random.nextInt(1, 32), service = CUSTOM_SERVICE, every = every, first = first, remind = random.nextInt(4) == 0)
        }
        val plans = some(4) { i -> BankPlan("p$i", if (i == 0) BankKind.SALARY else BankKind.SAVINGS, "시험일정$i", 100_000L * (i + 1), random.nextInt(1, 32), remind = random.nextInt(3) == 0) }
        val holdings = some(3) { i ->
            val checked = now - random.nextInt(0, 40)
            val end = (now + random.nextInt(-5, 60)).takeIf { random.nextBoolean() }
            Holding("h$i", AssetKind.DEPOSIT, "시험예금$i", mapOf(month(checked) to 1_000_000L * i), checked, end, remind = end != null && random.nextBoolean())
        }
        val goals = some(2) { i ->
            if (random.nextBoolean()) Goal("g$i", "시험목표$i", GoalKind.EXPENSE_CAP, 20_000, month(now), month(now))
            else Goal("g$i", "시험목표$i", GoalKind.COMBINED, 3_000_000, month(now), month(now + 150), plans.filter { it.kind == BankKind.SAVINGS }.drop(i).take(1).map { it.id }.toSet())
        }
        val base = Ledger(emptyList(), expenses, plans, goals, holdings = holdings)
        val ideas = (0L..40L step 5).flatMap { base.ideas(now + it) }.distinctBy { it.key }
        val tasks = some(3) { i ->
            val idea = ideas.randomOrNull(random).takeIf { random.nextBoolean() }
            CheckTask("t$i", "시험점검$i", now + random.nextInt(-5, 45), random.nextBoolean(), random.nextBoolean(), idea?.goalId, ideaKey = idea?.key.takeIf { idea?.goalId == null })
        }
        val records = some(2) { i -> FollowUp("r$i", "netflix", BillingChannel.WEB, now - 9, now + random.nextInt(-3, 40) + i, random.nextBoolean()) }
        return base.ideas(now).shuffled(random).take(random.nextInt(0, 3)).fold(base.copy(records = records, tasks = tasks)) { book, idea -> book.pausingIdea(idea.key, now) }
    }

    /** 껐다 켜거나 시각을 바꾸면 기기가 알람을 지운다. 그때마다 지금 시각으로 다시 예약한다. */
    @Test fun rebootingUpdatingOrChangingTheClockSchedulesAgain() {
        Reminders.setMorning(context, true)
        val salary = BankPlan("salary", BankKind.SALARY, "급여", 3_000_000, 1)
        FollowUpStore.write(context, Ledger(emptyList(), emptyList(), listOf(salary)))
        for (action in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED, ReminderReceiver.CHECK_DUE)) {
            alarms.scheduledAlarms.toList().forEach { it.operation?.let(context.getSystemService(AlarmManager::class.java)::cancel) }
            assertTrue(alarms.scheduledAlarms.isEmpty())
            context.sendBroadcast(Intent(action).setClass(context, ReminderReceiver::class.java))
            shadowOf(android.os.Looper.getMainLooper()).idle()
            val until = System.currentTimeMillis() + 5_000
            while (alarms.scheduledAlarms.isEmpty() && System.currentTimeMillis() < until) Thread.sleep(20)
            val now = LocalDate.now()
            assertTrue(action, next() in listOf(now.at(9), now.plusDays(1).at(9)) && next() > System.currentTimeMillis())
        }
    }

    @Test fun movingTheClockForwardAndBackTellsNothingTwice() {
        Reminders.setMorning(context, true)
        ring(day.at(9))
        manager.cancelAll()
        ring(day.plusDays(2).at(12))
        assertTrue(notices.isEmpty())
        ring(day.at(8))
        assertEquals(day.at(9), next())
        ring(day.at(9))
        assertTrue(notices.isEmpty())
    }
}
