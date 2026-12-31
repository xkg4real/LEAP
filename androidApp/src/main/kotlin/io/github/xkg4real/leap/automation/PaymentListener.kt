package io.github.xkg4real.leap.automation

import android.app.Notification
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import io.github.xkg4real.leap.followup.Reminders
import io.github.xkg4real.leap.collect.Platform
import io.github.xkg4real.leap.collect.RawNotification
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

internal fun listenerComponent(context: Context) = ComponentName(context, PaymentListener::class.java)

internal fun detectionGranted(context: Context): Boolean = runCatching {
    val component = listenerComponent(context)
    if (Build.VERSION.SDK_INT >= 27) {
        context.getSystemService(NotificationManager::class.java)?.isNotificationListenerAccessGranted(component) == true
    } else {
        Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
            .orEmpty().split(':').any { ComponentName.unflattenFromString(it) == component }
    }
}.getOrDefault(false)

/** Production listener. No history sweep, raw file, export, network request or installed-app scan. */
class PaymentListener : NotificationListenerService() {
    private val worker = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<StatusBarNotification>(capacity = 64)

    override fun onCreate() {
        super.onCreate()
        worker.launch {
            for (event in queue) {
                try {
                    val context = applicationContext
                    if (detectionGranted(context)) {
                        PaymentIntake.accept(context, event.packageName, { detectionGranted(context) }) {
                            event.receipt()
                        }
                    }
                } catch (_: Exception) {
                    // Never log the event or a parser error containing user text.
                    markMissed()
                }
            }
        }
    }

    private fun markMissed() {
        if (missed.compareAndSet(false, true)) worker.launch { Reminders.onFinancialChange(applicationContext) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (DetectionStore.pauseRequested || sbn == null || !isDetectionSource(sbn.packageName) || sbn.isOngoing ||
            sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
        ) return
        if (queue.trySend(sbn).isFailure) markMissed()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (detectionGranted(this)) {
            try {
                requestRebind(listenerComponent(this))
            } catch (_: RuntimeException) {
                markMissed()
            }
        } else Reminders.revokeFinancial(applicationContext)
    }

    override fun onDestroy() {
        queue.cancel()
        worker.cancel()
        super.onDestroy()
    }

    companion object {
        internal val missed = MutableStateFlow(false)
    }
}

private fun StatusBarNotification.receipt(): RawNotification {
    fun field(name: String) = notification.extras?.getCharSequence(name)?.take(4097)?.toString()
    return RawNotification(
        platform = Platform.ANDROID, sourceApp = packageName, postedAtEpochMillis = postTime,
        key = key, title = field(Notification.EXTRA_TITLE), text = field(Notification.EXTRA_TEXT),
        bigText = field(Notification.EXTRA_BIG_TEXT), subText = field(Notification.EXTRA_SUB_TEXT),
    )
}
