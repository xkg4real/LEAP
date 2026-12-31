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
import io.github.xkg4real.leap.automation.DetectionState
import io.github.xkg4real.leap.automation.DetectionStore
import io.github.xkg4real.leap.automation.retained
import io.github.xkg4real.leap.automation.detectionGranted
import io.github.xkg4real.leap.automation.PaymentListener
import io.github.xkg4real.leap.concept.chores
import io.github.xkg4real.leap.concept.liveState
import io.github.xkg4real.leap.concept.SavingsLearning
import io.github.xkg4real.leap.date.LocalDate
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import kotlin.concurrent.thread

/** 가장 가까운 확인일과 다음 아침 가운데 이른 때 하나만 예약하고, 실행할 때마다 저장된 기록을 기준으로 다시 계산한다. */
object Reminders {
    const val SHOW_WATCH = "io.github.xkg4real.leap.SHOW_WATCH"
    private const val WATCH_CHANNEL = "watch"
    private const val WATCH_ID = 3
    private const val ATTENTION_ID = 4
    private const val ATTENTION_SEEN = "attention_seen"
    const val SHOW_TODAY = "io.github.xkg4real.leap.SHOW_TODAY"
    const val SHOW_FOLLOW_UPS = "io.github.xkg4real.leap.SHOW_FOLLOW_UPS"
    const val SHOW_ACTIVITY = "io.github.xkg4real.leap.SHOW_ACTIVITY"
    internal const val EXTRA_RECORD_ID = "io.github.xkg4real.leap.EXTRA_RECORD_ID"
    private const val CHANNEL = "follow_up"
    private const val NOTIFICATION_ID = 1
    private const val ENABLED = "enabled"
    private const val DELIVERED = "delivered"
    /** 일정 알림을 마지막으로 낸 날. */
    private const val POSTED = "posted"

    private const val MORNING = "morning"
    private const val MORNING_CHANNEL = "daily"
    private const val MORNING_ID = 2
    /** 아침에 마지막으로 살펴본 날과, 그때까지 알렸거나 앱에서 본 할 일. */
    private const val LOOKED = "looked"
    private const val KNOWN = "known"

    private fun preferences(context: Context) =
        context.getSharedPreferences("follow_up_reminders", Context.MODE_PRIVATE)

    /** 전체 알림은 개별 기록의 알림 선택, 기기 권한과 독립적으로 유지한다. */
    fun enabled(context: Context): Boolean = preferences(context).getBoolean(ENABLED, true)

    /** IO 스레드에서 설정 저장 결과를 확인한다. 다시 켰을 때는 호출자가 최신 기록으로 재예약한다. */
    @Synchronized
    @SuppressLint("ApplySharedPref", "UseKtx")
    fun setEnabled(context: Context, enabled: Boolean): Boolean {
        val saved = preferences(context).edit().putBoolean(ENABLED, enabled).commit()
        if (!enabled) {
            revokeFinancial(context)
            sync(context, emptyList())
        }
        return saved
    }

    /** 아침 9시에 새로 생긴 할 일을 알릴지. 일정 알림과 따로 켜며, 켜기 전에는 꺼져 있다. */
    fun morning(context: Context): Boolean = preferences(context).getBoolean(MORNING, false)

    /** [setEnabled]처럼 저장한 뒤에는 호출자가 다시 예약한다. */
    @Synchronized
    @SuppressLint("ApplySharedPref", "UseKtx")
    fun setMorning(context: Context, on: Boolean): Boolean {
        if (!on) context.getSystemService(NotificationManager::class.java)?.cancel(MORNING_ID)
        return preferences(context).edit().putBoolean(MORNING, on).commit()
    }

    fun watchAllowed(context: Context) = allowed(context, WATCH_CHANNEL)
    fun morningAllowed(context: Context): Boolean = allowed(context, MORNING_CHANNEL)
    fun allowed(context: Context): Boolean = allowed(context, CHANNEL)

    private fun allowed(context: Context, channel: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(channel)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    // 수신기가 이전 목록을 읽은 뒤 화면에서 새 예약을 마친 경우, 오래된 예약이 새 예약을 덮지 않도록 한다.
    // [seen]은 앱을 보고 있을 때 부른 것이다. 할 일이 화면에 있으므로 아침 알림을 내지 않고 본 것으로 적는다.
    @Synchronized
    internal fun refresh(context: Context, now: Long = System.currentTimeMillis(), seen: Boolean = false): Boolean {
        if (!enabled(context) && !morning(context) && !watchActive(context)) return sync(context, emptyList())
        val ledger = FollowUpStore.read(context)
        val scheduled = sync(context, ledger, now)
        if (morning(context)) look(context, ledger, now, seen)
        return checkWatch(context, ledger, now) && scheduled
    }

    private fun watchActive(context: Context) =
        runCatching { WatchStore.read(context).rules.active }.getOrDefault(false)

    private fun cancelWatch(context: Context) {
        context.getSystemService(NotificationManager::class.java)?.cancel(WATCH_ID)
    }

    @Synchronized
    internal fun revokeFinancial(context: Context) {
        cancelWatch(context)
        removeAttention(context)
    }

    private fun removeAttention(context: Context, keep: Set<String> = emptySet()) {
        val prefs = preferences(context)
        val previous = prefs.getStringSet(ATTENTION_SEEN, null).orEmpty()
        if (!keep.containsAll(previous)) prefs.edit { putStringSet(ATTENTION_SEEN, previous.intersect(keep)) }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        for (entry in manager.activeNotifications) if (entry.id == ATTENTION_ID && entry.tag !in keep) {
            entry.notification.contentIntent?.cancel()
            manager.cancel(entry.tag, ATTENTION_ID)
        }
    }

    /** 화면과 알람이 겹치더라도 사용자가 끈 권한을 이전 계산 결과가 되살릴 수 없다. */
    @Synchronized
    internal fun configureWatch(context: Context, expected: WatchRules?, rules: WatchRules) {
        if (!rules.active) {
            revokeFinancial(context)
            WatchStore.clear(context)
            return
        }
        val previous = WatchStore.read(context)
        check(previous.rules == expected)
        val state = liveState(FollowUpStore.read(context))
        check(rules == rules.validFor(state))
        if (previous.rules == rules) return
        val sameBasis = previous.rules.sameLearningBasis(rules)
        // 설정을 바꾸기 전 제안과 바꾼 뒤 납입을 짝짓지 않는다. 알림 설정과 월 마감은 보존한다.
        val next = if (rules.learning != null && !sameBasis) rules.copy(learning = SavingsLearning()) else rules
        val retainOffer = sameBasis && next.learning != null && previous.rules.learning != null
        val keep = previous.rules.savings == next.savings && previous.rules.closedMonth == next.closedMonth &&
            previous.rules.learning == next.learning && (next.learning == null || sameBasis)
        WatchStore.save(context, when {
            keep -> previous.copy(rules = next)
            retainOffer -> WatchState(next, month = previous.month, offer = previous.offer, delivered = previous.delivered)
            sameBasis -> WatchState(next, month = previous.month, delivered = previous.delivered)
            else -> WatchState(next)
        })
        revokeFinancial(context)
    }

    /** 수신 서비스의 IO 작업에서 호출한다. 기존 일정·아침 알림은 결제마다 다시 띄우지 않는다. */
    @Synchronized
    internal fun onFinancialChange(context: Context, newPayment: String? = null) {
        if (!watchActive(context)) return
        runCatching { checkWatch(context, FollowUpStore.read(context), System.currentTimeMillis(), newPayment) }
            .onFailure { revokeFinancial(context) }
    }

    @SuppressLint("MissingPermission")
    private fun checkWatch(context: Context, ledger: Ledger, now: Long, newPayment: String? = null): Boolean = runCatching {
        val old = WatchStore.read(context)
        if (!old.rules.active) {
            revokeFinancial(context)
            return true
        }
        val day = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
        val revision = DetectionStore.changes.value
        val journal = if (DetectionStore.pauseRequested || !detectionGranted(context)) null else
            runCatching { DetectionStore.read(context).retained(day) }.getOrNull()
                ?.takeIf { it.enabled && !DetectionStore.missingPermit(context, it) }
        val state = liveState(ledger, day)
        val result = state.evaluateWatch(old, journal ?: DetectionState(), PaymentListener.missed.value)
        var next = result.next
        val allowed = next.rules.alerts && enabled(context) && watchAllowed(context)
        if (journal == null || DetectionStore.pauseRequested || !allowed ||
            DetectionStore.missingPermit(context, journal) || !detectionGranted(context)) {
            revokeFinancial(context)
            if (old != next) WatchStore.save(context, next)
            return true
        }
        if (next.rules.attention) {
            val attention = state.attention(journal, PaymentListener.missed.value, now)
            syncAttention(context, journal, attention, newPayment, revision)
        } else removeAttention(context)
        if (result.pending.isEmpty()) cancelWatch(context)
        else if (!next.delivered.containsAll(result.pending)) {
            val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
            manager.createNotificationChannel(NotificationChannel(WATCH_CHANNEL, "자동 점검", NotificationManager.IMPORTANCE_DEFAULT))
            manager.notify(WATCH_ID, notice(context, WATCH_CHANNEL, "자동 점검 결과를 확인해 주세요",
                "확인이 필요한 내용이 있어요. LEAP에서 자세히 볼 수 있어요.", openIntent(context, SHOW_WATCH), 0L).build())
            next = next.copy(delivered = result.pending)
        }
        if (old != next) WatchStore.save(context, next)
        true
    }.getOrElse {
        revokeFinancial(context)
        false
    }

    /** 수신기가 중복을 거르고 새로 저장한 알림만 한 번 알린다. 새로고침은 기존 알림을 거두기만 한다. */
    @SuppressLint("MissingPermission")
    private fun syncAttention(context: Context, journal: DetectionState, result: Attention, incoming: String?, revision: Long) {
        val targets = buildMap<String, FollowUp?> {
            if (allowed(context)) for (arrival in result.refunds) {
                if (arrival.record.remind) put(arrival.evidence.latestPaymentId, arrival.record)
            }
            for (item in result.spending.unusual) put(item.payment.id, null)
        }
        val keys = targets.mapValues { (id, record) -> deliveryKey("review:$id:${record?.id.orEmpty()}") }
        removeAttention(context, keys.values.toSet())
        if (incoming == null) return
        val key = keys[incoming] ?: return
        val prefs = preferences(context)
        val seen = prefs.getStringSet(ATTENTION_SEEN, null).orEmpty()
        if (key in seen) return
        val record = targets[incoming]
        if (record != null && record !in FollowUpStore.read(context).records) return
        if (DetectionStore.pauseRequested || DetectionStore.missingPermit(context, journal) || !detectionGranted(context) ||
            !enabled(context) || !watchAllowed(context) || revision != DetectionStore.changes.value) {
            removeAttention(context)
            return
        }
        val open = if (record == null) openIntent(context, SHOW_WATCH)
            else openIntent(context, SHOW_FOLLOW_UPS).putExtra(EXTRA_RECORD_ID, record.id)
        // Android는 extras를 비교하지 않는다. 기존 일정·다른 건과 이동 요청을 공유하지 않는다.
        open.addCategory("io.github.xkg4real.leap.attention.$key")
        val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))
        manager.createNotificationChannel(NotificationChannel(WATCH_CHANNEL, "자동 점검", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(key, ATTENTION_ID, notice(context, WATCH_CHANNEL, "새로 확인할 내역이 있어요",
            "LEAP에서 직접 확인해 주세요.", open, 0L).build())
        prefs.edit { putStringSet(ATTENTION_SEEN, seen + key) }
    }

    /** 저장이 끝난 뒤 호출한다. 알림이 막혔거나 예약에 실패해도 저장한 기록은 유지한다. */
    @Synchronized
    fun sync(context: Context, items: List<FollowUp>): Boolean =
        sync(context, Ledger(items, emptyList()), System.currentTimeMillis())

    private fun sync(context: Context, ledger: Ledger, now: Long): Boolean = try {
        reconcile(context, ledger, now)
    } catch (_: Exception) {
        false
    }

    private fun reconcile(context: Context, ledger: Ledger, now: Long): Boolean {
        val notifications = context.getSystemService(NotificationManager::class.java) ?: return false
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return false
        val active = enabled(context)
        val zone = ZoneId.systemDefault()
        val here = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val today = LocalDate.ofEpochDay(here.toEpochDay())
        val events = if (active) ledger.reminderEvents(today) else emptyList()
        val canNotify = events.isNotEmpty() && allowed(context)
        val due = mutableMapOf<String, ReminderEvent>()
        var next = Long.MAX_VALUE
        for (event in events) {
            val trigger = java.time.LocalDate.ofEpochDay(event.day).morning(zone)
            if (trigger > now) next = minOf(next, trigger)
            else if (today.toEpochDay() <= event.until) due[deliveryKey(event.key)] = event
        }
        val hasPendingReview = due.values.any { it.kind != ReminderKind.SCHEDULE }

        // 기기 절전 상태에 따라 늦어질 수 있다. 같은 요청을 재사용해 변경 전 일정이 남지 않게 한다.
        val alarm = PendingIntent.getBroadcast(
            context, 0, Intent(context, ReminderReceiver::class.java).setAction(ReminderReceiver.CHECK_DUE),
            PendingIntent.FLAG_IMMUTABLE,
        )
        if (!canNotify) next = Long.MAX_VALUE
        if (watchActive(context) || morning(context) && morningAllowed(context)) next = minOf(next, here.morning(zone).takeIf { it > now } ?: here.plusDays(1).morning(zone))
        if (next != Long.MAX_VALUE) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, alarm)
        } else {
            alarms.cancel(alarm)
        }

        val prefs = preferences(context)
        val delivered = prefs.getStringSet(DELIVERED, null).orEmpty()
        if (!canNotify || due.isEmpty()) {
            notifications.cancel(NOTIFICATION_ID)
            cancelTargets(context)
        } else if (delivered != due.keys) {
            cancelTargets(context)
            // 여러 건 중 한 건만 남으면 기존 알림의 이동 대상만 조용히 바꾼다.
            // 사용자가 알림을 지웠다면 새로 확인할 건이 생길 때까지 다시 띄우지 않는다.
            val reduced = delivered.containsAll(due.keys)
            if (!reduced || notifications.activeNotifications.any { it.id == NOTIFICATION_ID && it.tag == null }) {
                val openActivity = due.values.any { it.kind != ReminderKind.RECORD }
                val open = openIntent(context, if (openActivity) SHOW_ACTIVITY else SHOW_FOLLOW_UPS)
                if (!openActivity) due.values.singleOrNull()?.let { open.putExtra(EXTRA_RECORD_ID, it.target) }
                // 매월 일정만 담긴 알림은 오늘이 지나면 자동으로 닫는다.
                val timeout = if (hasPendingReview) 0L else here.left(now, zone)
                post(context, notifications, open, reduced, timeout)
                if (!reduced) prefs.edit { putLong(POSTED, today.toEpochDay()) }
            }
        }
        // 권한을 거부한 동안 새로 확인일이 된 건은 다시 허용했을 때 한 번 알려 준다.
        val keep = if (canNotify) due.keys.toSet() else delivered.intersect(due.keys)
        if (keep != delivered) prefs.edit { putStringSet(DELIVERED, keep) }
        return events.isEmpty() || canNotify
    }

    private fun java.time.LocalDate.morning(zone: ZoneId) = atTime(REMINDER_HOUR, 0).atZone(zone).toInstant().toEpochMilli()
    /** 오늘이 끝날 때까지 남은 시간. */
    private fun java.time.LocalDate.left(now: Long, zone: ZoneId) = plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - now

    /**
     * 그날 9시가 지나 처음 불렸을 때 새로 생긴 할 일이 몇 가지인지 알린다. 알렸거나 앱에서 본 할 일은 사라질 때까지 다시 세지 않는다.
     * 일정 알림이 나간 날에는 알리지 않고, 세지 않은 것은 다음 날 아침에 센다.
     */
    private fun look(context: Context, ledger: Ledger, now: Long, seen: Boolean) {
        val notifications = context.getSystemService(NotificationManager::class.java) ?: return
        val zone = ZoneId.systemDefault()
        val here = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val today = here.toEpochDay()
        val prefs = preferences(context)
        val late = now >= here.morning(zone)
        if (!seen && (!late || prefs.getLong(LOOKED, Long.MIN_VALUE) == today || !morningAllowed(context))) return
        // 감지 내역을 믿을 수 없으면 화면처럼 직접 적은 기록만 본다.
        val read = runCatching { DetectionStore.read(context).retained(today) }.getOrNull()
            ?.takeUnless { DetectionStore.pauseRequested || DetectionStore.missingPermit(context, it) }
        val journal = read ?: DetectionState()
        // 일정 알림이 막혀 있으면 거기서 알릴 것도 여기서 센다.
        val state = liveState(ledger, today).copy(reminders = enabled(context) && allowed(context))
        val all = state.chores(journal, includePaused = true).map(::deliveryKey).toSet()
        val known = prefs.getStringSet(KNOWN, null).orEmpty()
        val fresh = state.chores(journal, includePaused = false).count { deliveryKey(it) !in known }
        val waits = !seen && prefs.getLong(POSTED, Long.MIN_VALUE) == today
        if (seen) notifications.cancel(MORNING_ID)
        else if (fresh > 0 && !waits) postMorning(context, notifications, fresh, here.left(now, zone))
        // 내역을 읽지 못한 동안에는 거기서 찾은 할 일이 사라졌는지 알 수 없다. 잊으면 다시 읽었을 때 또 알린다.
        val kept = if (read == null) known else known.intersect(all)
        prefs.edit {
            putStringSet(KNOWN, if (waits) kept else kept + all)
            if (late) putLong(LOOKED, today)
        }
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
        manager.notify(NOTIFICATION_ID, notice(context, CHANNEL, REMINDER_TITLE, REMINDER_TEXT, open, timeout).setOnlyAlertOnce(silent).build())
    }

    /** 이름과 금액은 적지 않는다. 몇 가지인지만 알린다. */
    @SuppressLint("MissingPermission") // look에서 morningAllowed가 참일 때만 호출한다.
    private fun postMorning(context: Context, manager: NotificationManager, count: Int, timeout: Long) {
        manager.createNotificationChannel(NotificationChannel(MORNING_CHANNEL, "아침 살펴보기", NotificationManager.IMPORTANCE_DEFAULT))
        manager.notify(MORNING_ID, notice(context, MORNING_CHANNEL, morningTitle(count), MORNING_TEXT,
            openIntent(context, SHOW_TODAY), timeout).build())
    }

    private fun notice(context: Context, channel: String, title: String, text: String, open: Intent, timeout: Long) =
        Notification.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle(title)
            .setContentText(text)
            // Android는 요청을 구분할 때 extras를 비교하지 않으므로 이전 이동 요청을 무효화한다.
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_CANCEL_CURRENT))
            .setTimeoutAfter(timeout)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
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
