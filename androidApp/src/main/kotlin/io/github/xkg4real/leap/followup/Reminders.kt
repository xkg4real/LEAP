package io.github.xkg4real.leap.followup

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Base64
import androidx.core.content.edit
import io.github.xkg4real.leap.MainActivity
import io.github.xkg4real.leap.R
import io.github.xkg4real.leap.automation.BankPlan
import io.github.xkg4real.leap.concept.CheckTask
import io.github.xkg4real.leap.concept.Expense
import io.github.xkg4real.leap.concept.Holding
import io.github.xkg4real.leap.concept.MATURITY_LEAD
import io.github.xkg4real.leap.date.LocalDate
import io.github.xkg4real.leap.date.YearMonth
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlin.concurrent.thread

/** 가장 가까운 확인일 한 건만 예약하고, 실행할 때마다 저장된 기록을 기준으로 다시 계산한다. */
object Reminders {
    const val SHOW_FOLLOW_UPS = "io.github.xkg4real.leap.SHOW_FOLLOW_UPS"
    const val SHOW_ACTIVITY = "io.github.xkg4real.leap.SHOW_ACTIVITY"
    internal const val EXTRA_RECORD_ID = "io.github.xkg4real.leap.EXTRA_RECORD_ID"
    private const val CHANNEL = "follow_up"
    private const val NOTIFICATION_ID = 1
    private const val ENABLED = "enabled"
    private const val DELIVERED = "delivered"

    private fun preferences(context: Context) =
        context.getSharedPreferences("follow_up_reminders", Context.MODE_PRIVATE)

    /** 전체 알림은 개별 기록의 알림 선택, 기기 권한과 독립적으로 유지한다. */
    fun enabled(context: Context): Boolean = preferences(context).getBoolean(ENABLED, true)

    /** IO 스레드에서 설정 저장 결과를 확인한다. 다시 켰을 때는 호출자가 최신 기록으로 재예약한다. */
    @Synchronized
    @SuppressLint("ApplySharedPref", "UseKtx")
    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        val saved = preferences(context).edit().putBoolean(ENABLED, enabled).commit()
        if (!enabled) sync(context, emptyList())
        return saved
    }

    fun allowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    // 수신기가 이전 목록을 읽은 뒤 화면에서 새 예약을 마친 경우, 오래된 예약이 새 예약을 덮지 않도록 한다.
    @Synchronized
    internal fun refresh(context: Context, now: Long = System.currentTimeMillis()): Boolean {
        if (!enabled(context)) return sync(context, emptyList())
        val ledger = FollowUpStore.read(context)
        return sync(context, ledger.records, ledger.expenses, ledger.bankPlans, ledger.tasks, ledger.holdings, now)
    }

    /** 저장이 끝난 뒤 호출한다. 알림이 막혔거나 예약에 실패해도 저장한 기록은 유지한다. */
    @Synchronized
    fun sync(context: Context, items: List<FollowUp>): Boolean =
        sync(context, items, emptyList(), emptyList(), emptyList(), emptyList(), System.currentTimeMillis())

    private fun sync(
        context: Context, items: List<FollowUp>, expenses: List<Expense>, bankPlans: List<BankPlan>,
        tasks: List<CheckTask>, holdings: List<Holding>, now: Long,
    ): Boolean = try {
        reconcile(context, items, expenses, bankPlans, tasks, holdings, now)
    } catch (_: Exception) {
        false
    }

    private fun reconcile(
        context: Context, items: List<FollowUp>, expenses: List<Expense>, bankPlans: List<BankPlan>,
        tasks: List<CheckTask>, holdings: List<Holding>, now: Long,
    ): Boolean {
        val notifications = context.getSystemService(NotificationManager::class.java) ?: return false
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return false
        val active = enabled(context)
        val zone = ZoneId.systemDefault()
        val here = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val today = LocalDate.ofEpochDay(here.toEpochDay())
        val month = YearMonth.from(today)
        val pending = if (active) items.filter { it.remind && it.checkedDay == null } else emptyList()
        val recurring = if (active) expenses.filter { it.remind && it.nextCharge(today) != null } else emptyList()
        val plans = if (active) bankPlans.filter { it.remind } else emptyList()
        val checks = if (active) tasks.filter { it.remind && !it.done } else emptyList()
        val maturing = if (active) holdings.filter { it.remind && it.amount > 0 && it.maturity!! >= today.toEpochDay() } else emptyList()
        val hasReminders = maturing.isNotEmpty() || pending.isNotEmpty() || recurring.isNotEmpty() || plans.isNotEmpty() || checks.isNotEmpty()
        val canNotify = hasReminders && allowed(context)
        fun LocalDate.atNine() = java.time.LocalDate.ofEpochDay(toEpochDay()).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
        val due = mutableSetOf<String>()
        var singleRecordId: String? = null
        var next = Long.MAX_VALUE
        for (item in pending) {
            val trigger = LocalDate.ofEpochDay(item.dueDay).atNine()
            if (trigger <= now) {
                due.add(deliveryKey("${item.id}:${item.dueDay}"))
                singleRecordId = if (due.size == 1) item.id else null
            } else {
                next = minOf(next, trigger)
            }
        }
        var hasDueTask = false
        for (check in checks) {
            val day = check.nextDue(today.toEpochDay())
            val trigger = LocalDate.ofEpochDay(day).atNine()
            if (trigger <= now) {
                due.add(deliveryKey("check:${check.id}:$day"))
                hasDueTask = true
                if (check.monthly) next = minOf(next, LocalDate.ofEpochDay(check.nextAfter(day)).atNine())
            } else {
                next = minOf(next, trigger)
            }
        }
        val hasPendingReview = due.isNotEmpty()
        val nextMonth = month.plusMonths(1)
        var hasDueMonthly = false
        // 지난 일정은 뒤늦게 알리지 않는다. 각 달의 말일 보정은 원래 등록한 일자로 계산한다.
        fun scheduleMonthly(identity: String, day: Int, includeCurrent: Boolean, following: YearMonth?) {
            fun YearMonth.scheduledDate() = atDay(minOf(day, lengthOfMonth()))
            val date = month.scheduledDate()
            val trigger = date.atNine()
            if (includeCurrent && trigger > now) {
                next = minOf(next, trigger)
                return
            }
            if (includeCurrent && date == today) {
                due.add(deliveryKey("$identity:${date.toEpochDay()}"))
                hasDueMonthly = true
            }
            if (following != null) next = minOf(next, following.scheduledDate().atNine())
        }
        for (item in recurring) {
            val charge = item.nextCharge(today) ?: continue
            // 오늘 결제일이면 다음 회차까지 함께 예약한다.
            for (date in listOfNotNull(charge, item.nextCharge(charge.plusDays(1)))) {
                val trigger = date.atNine()
                if (trigger > now) next = minOf(next, trigger)
                else if (date == today) {
                    due.add(deliveryKey("expense:${item.id}:${date.toEpochDay()}"))
                    hasDueMonthly = true
                }
                // 해지할 수 있을 때 알려 준다. 휴대폰이 꺼져 있었다면 결제일 전까지 한 번 알린다.
                val warning = item.warnsOn(date) ?: continue
                if (warning.atNine() > now) next = minOf(next, warning.atNine())
                else if (today < date) {
                    due.add(deliveryKey("expense:${item.id}:before:${date.toEpochDay()}"))
                    hasDueMonthly = true
                }
            }
        }
        for (item in maturing) {
            val end = LocalDate.ofEpochDay(item.maturity!!)
            // 만기 뒤에는 이자가 줄어들 수 있다. 갈아탈 곳을 알아볼 시간을 두고 한 번, 당일에 한 번 알린다.
            for ((date, suffix) in listOf(end.minusDays(MATURITY_LEAD) to ":before", end to "")) {
                if (date.atNine() > now) next = minOf(next, date.atNine())
                else if (date == end || today < end) {
                    due.add(deliveryKey("asset:${item.id}:${item.maturity}$suffix"))
                    hasDueMonthly = true
                }
            }
        }
        for (plan in plans) {
            // 기기 시각을 이전 달로 돌려도 이미 확인한 달은 건너뛴다.
            val following = if (plan.checkedMonth == nextMonth.toString()) nextMonth.plusMonths(1) else nextMonth
            scheduleMonthly("bank:${plan.id}", plan.day, plan.checkedMonth != month.toString(), following)
        }

        // 기기 절전 상태에 따라 늦어질 수 있다. 같은 요청을 재사용해 변경 전 일정이 남지 않게 한다.
        val alarm = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.CHECK_DUE),
            PendingIntent.FLAG_IMMUTABLE,
        )
        if (canNotify && next != Long.MAX_VALUE) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm)
        } else {
            alarms.cancel(alarm)
        }

        val prefs = preferences(context)
        val delivered = prefs.getStringSet(DELIVERED, null).orEmpty()
        if (!canNotify || due.isEmpty()) {
            notifications.cancel(NOTIFICATION_ID)
            cancelTargets(context)
        } else if (delivered != due) {
            cancelTargets(context)
            // 여러 건 중 한 건만 남으면 기존 알림의 이동 대상만 조용히 바꾼다.
            // 사용자가 알림을 지웠다면 새로 확인할 건이 생길 때까지 다시 띄우지 않는다.
            val reduced = delivered.containsAll(due)
            if (!reduced || notifications.activeNotifications.any { it.id == NOTIFICATION_ID && it.tag == null }) {
                val openActivity = hasDueTask || hasDueMonthly
                val open = openIntent(context, if (openActivity) SHOW_ACTIVITY else SHOW_FOLLOW_UPS)
                if (!openActivity && singleRecordId != null) open.putExtra(EXTRA_RECORD_ID, singleRecordId)
                // 매월 일정만 담긴 알림은 오늘이 지나면 자동으로 닫는다.
                val timeout = if (hasPendingReview) 0L
                    else here.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - now
                post(context, notifications, open, reduced, timeout)
            }
        }
        // 권한을 거부한 동안 새로 확인일이 된 건은 다시 허용했을 때 한 번 알려 준다.
        val keep = if (canNotify) due else delivered.intersect(due)
        if (keep != delivered) prefs.edit { putStringSet(DELIVERED, keep) }
        return !hasReminders || canNotify
    }

    // 기기 설정에 서비스 이름이나 확인일을 평문으로 남기지 않는다. 날짜 수정 시에는 새 알림이 된다.
    private fun deliveryKey(identity: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(identity.toByteArray())
        return Base64.encodeToString(digest, Base64.NO_WRAP)
    }

    private fun openIntent(context: Context, action: String) =
        Intent(context, MainActivity::class.java)
            .setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

    // Android는 action이 다르면 별개 요청으로 취급한다. 알림 종류가 바뀌어도 이전 대상이 남지 않게 한다.
    private fun cancelTargets(context: Context) {
        for (action in listOf(SHOW_FOLLOW_UPS, SHOW_ACTIVITY)) {
            PendingIntent.getActivity(
                context, 0, openIntent(context, action), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE,
            )?.cancel()
        }
    }

    @SuppressLint("MissingPermission") // 바로 위 reconcile에서 allowed가 참일 때만 호출한다.
    private fun post(context: Context, manager: NotificationManager, open: Intent, silent: Boolean, timeout: Long) {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "일정 확인", NotificationManager.IMPORTANCE_DEFAULT))
        // Android는 요청을 구분할 때 extras를 비교하지 않으므로 이전 이동 요청을 무효화한다.
        val target = PendingIntent.getActivity(
            context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT,
        )
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle("확인할 기록이 있어요")
            .setContentText("LEAP에서 오늘의 일정을 확인해 주세요.")
            .setContentIntent(target)
            .setOnlyAlertOnce(silent)
            .setTimeoutAfter(timeout)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }
}

/** 재부팅, 시간 변경, 앱 업데이트와 예약 실행 시 현재 기기 시각에 맞춰 다시 예약한다. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            CHECK_DUE, Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> Unit
            else -> return
        }
        val pending = goAsync()
        thread(name = "leap-reminder") {
            try {
                Reminders.refresh(context.applicationContext)
            } catch (_: Exception) {
                // 기록을 열지 못하면 알림을 추측해서 띄우지 않는다. 다음 앱 실행 때 다시 확인한다.
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        internal const val CHECK_DUE = "io.github.xkg4real.leap.CHECK_DUE"
    }
}
