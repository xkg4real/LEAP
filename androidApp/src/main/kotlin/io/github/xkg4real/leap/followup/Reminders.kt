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
import java.security.MessageDigest
import java.time.LocalDate
import java.time.ZoneId
import kotlin.concurrent.thread

/** 가장 가까운 확인일 한 건만 예약하고, 실행할 때마다 저장된 기록을 기준으로 다시 계산한다. */
object Reminders {
    const val SHOW_FOLLOW_UPS = "io.github.xkg4real.leap.SHOW_FOLLOW_UPS"
    private const val CHANNEL = "follow_up"
    private const val NOTIFICATION_ID = 1
    private const val DELIVERED = "delivered"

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
    internal fun refresh(context: Context): Boolean {
        return sync(context, FollowUpStore.load(context))
    }

    /** 저장이 끝난 뒤 호출한다. 알림이 막혔거나 예약에 실패해도 저장한 기록은 유지한다. */
    @Synchronized
    fun sync(context: Context, items: List<FollowUp>): Boolean = try {
        reconcile(context, items)
    } catch (_: Exception) {
        false
    }

    private fun reconcile(context: Context, items: List<FollowUp>): Boolean {
        val notifications = context.getSystemService(NotificationManager::class.java) ?: return false
        val alarms = context.getSystemService(AlarmManager::class.java) ?: return false
        val enabled = items.filter { it.remind && it.checkedDay == null }
        val canNotify = enabled.isNotEmpty() && allowed(context)
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val due = mutableSetOf<String>()
        var next = Long.MAX_VALUE
        for (item in enabled) {
            val trigger = LocalDate.ofEpochDay(item.dueDay).atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
            if (trigger <= now) {
                due.add(deliveryKey(item))
            } else {
                next = minOf(next, trigger)
            }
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

        val prefs = context.getSharedPreferences("follow_up_reminders", Context.MODE_PRIVATE)
        val delivered = prefs.getStringSet(DELIVERED, null).orEmpty()
        if (!canNotify || due.isEmpty()) {
            notifications.cancel(NOTIFICATION_ID)
        } else if (!delivered.containsAll(due)) {
            post(context, notifications)
        }
        // 권한을 거부한 동안 새로 확인일이 된 건은 다시 허용했을 때 한 번 알려 준다.
        val keep = if (canNotify) due else delivered.intersect(due)
        if (keep != delivered) prefs.edit { putStringSet(DELIVERED, keep) }
        return enabled.isEmpty() || canNotify
    }

    // 기기 설정에 서비스 이름이나 확인일을 평문으로 남기지 않는다. 날짜 수정 시에는 새 알림이 된다.
    private fun deliveryKey(item: FollowUp): String {
        val digest = MessageDigest.getInstance("SHA-256").digest("${item.id}:${item.dueDay}".toByteArray())
        return Base64.encodeToString(digest, Base64.NO_WRAP)
    }

    @SuppressLint("MissingPermission") // 바로 위 reconcile에서 allowed가 참일 때만 호출한다.
    private fun post(context: Context, manager: NotificationManager) {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "결제 확인일", NotificationManager.IMPORTANCE_DEFAULT))
        val open = Intent(context, MainActivity::class.java)
            .setAction(SHOW_FOLLOW_UPS)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_reminder)
            .setContentTitle("확인할 기록이 있어요")
            .setContentText("명세서를 보고 결제 여부를 확인해 주세요.")
            .setContentIntent(PendingIntent.getActivity(context, 0, open, PendingIntent.FLAG_IMMUTABLE))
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
