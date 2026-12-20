package io.github.xkg4real.leap.collect

import android.app.Notification
import android.content.ComponentName
import android.content.pm.ApplicationInfo
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.os.BundleCompat

/**
 * 알림 접근 서비스. 사용자가 설정에서 알림 접근을 허용하면 시스템이 이 서비스를 연결한다.
 *
 * 하는 일은 수집뿐이다.
 * - 사용자가 고르지 않은 앱의 알림은 내용을 꺼내지 않고, 왔다는 사실과 앱 이름만 남긴다.
 * - 고른 앱의 알림은 기록 규칙 (전부, 또는 지정한 보낸 곳만)에 따라 기기 안 파일에 적는다.
 * - 어디로도 보내지 않는다. 이 앱에는 인터넷 권한이 없다.
 */
class NotificationCollectorService : NotificationListenerService() {

    private val store: CollectStore
        get() = CollectStore.get(applicationContext)

    override fun onListenerConnected() {
        // 연결이 끊겨 있던 동안 떠 있게 된 알림을 놓치지 않도록 한 번 훑는다.
        var sweepFailed = false
        val active = try {
            activeNotifications
        } catch (e: SecurityException) {
            sweepFailed = true
            null
        }
        // 여러 건이 한꺼번에 나올 수 있어 파일에는 한 번에 적는다. 이때는 앱별 건수를 올리지 않는다.
        store.batch {
            store.appendEvent(CollectStore.EVENT_CONNECTED)
            // 훑지 못했으면 그 사실을 남긴다. 끊겨 있던 동안의 알림을 되찾지 못했다는 뜻이다.
            if (sweepFailed) store.appendEvent(CollectStore.EVENT_SWEEP_FAILED)
            active?.forEach { handle(it, countSeen = false) }
        }
    }

    override fun onListenerDisconnected() {
        store.appendEvent(CollectStore.EVENT_DISCONNECTED)
        // 시스템이 연결을 끊었으면 다시 연결해 달라고 요청한다. 사용자가 허용을 끈 경우에는 아무 일도 없다.
        requestRebind(ComponentName(this, NotificationCollectorService::class.java))
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null) handle(sbn, countSeen = true)
    }

    private fun handle(sbn: StatusBarNotification, countSeen: Boolean) {
        val sourcePackage = sbn.packageName ?: return
        if (sourcePackage == packageName) return
        if (sbn.isOngoing) return // 재생 중, 내려받는 중 같은 알림은 세지도 읽지도 않는다

        if (countSeen) store.noteSeen(sourcePackage)
        if (!store.hasLabel(sourcePackage)) rememberLabel(sourcePackage, sbn)
        val rule = store.ruleOf(sourcePackage) ?: return // 고르지 않은 앱: 내용을 읽지 않는다

        val notification = sbn.notification ?: return
        val extras = notification.extras
        val raw = RawNotification(
            platform = Platform.ANDROID,
            sourceApp = sourcePackage,
            postedAtEpochMillis = sbn.postTime,
            title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            channelId = notification.channelId,
            key = sbn.key,
            isOngoing = sbn.isOngoing,
            isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0,
        )

        // "보낸 곳 지정"에서 걸러진 알림 (개인 대화 등)은 파일에 남지 않고 건너뛴 수만 오른다.
        when (CollectionPolicy.decide(raw, rule)) {
            CollectDecision.RECORD -> store.appendNotification(raw, rule.mode)
            else -> if (countSeen) store.noteSkipped(sourcePackage)
        }
    }

    /**
     * 앱 선택 화면에 보여 줄 앱 이름을 남긴다. 설치된 앱 목록을 조회하지 않기 위해, 알림에 함께 실려 오는
     * 앱 정보에서 이름만 읽는다. 알림의 제목이나 본문은 읽지 않는다.
     * 앱 정보가 없거나 이름을 읽지 못하면 화면에는 패키지 이름이 보인다 (기기에서 확인할 부분).
     */
    private fun rememberLabel(sourcePackage: String, sbn: StatusBarNotification) {
        val extras = sbn.notification?.extras ?: return
        val info = BundleCompat.getParcelable(extras, EXTRA_APP_INFO, ApplicationInfo::class.java) ?: return
        val label = runCatching { packageManager.getApplicationLabel(info).toString() }.getOrNull()
        if (!label.isNullOrBlank()) store.setLabel(sourcePackage, label)
    }

    private companion object {
        /** `Notification.Builder`가 알림에 넣는 앱 정보의 키. */
        const val EXTRA_APP_INFO = "android.appInfo"
    }
}
