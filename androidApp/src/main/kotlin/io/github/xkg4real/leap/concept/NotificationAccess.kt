package io.github.xkg4real.leap.concept

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics

/** 사용자가 알림을 선택한 순간에만 권한을 요청한다. 거절해도 기록은 그대로 둔다. */
@Composable
internal fun rememberNotificationRequest(c: Concept): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (!c.state.demo) c.vm.syncReminders()
    }
    return remember(c, context, launcher) {
        {
            if (!c.state.demo && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}

/** [allowed]는 켠 알림이 휴대폰에서 울릴 수 있는지다. */
@Composable
internal fun NotificationAccess(c: Concept, allowed: Boolean = c.vm.notificationAllowed) {
    if (c.state.demo) return
    val context = LocalContext.current
    val status = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    if (!allowed) {
        Gap(12)
        Note("휴대폰에서 LEAP 알림이 꺼져 있어요. 알림을 받으려면 기기 설정에서 허용해 주세요.", status)
        TextAction("알림 설정 열기", flush = true) {
            val settings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null))
            if (!context.openSettings(settings) && !context.openSettings(details)) {
                c.feedback("휴대폰 설정에서 LEAP을 찾아 알림을 허용해 주세요.")
            }
        }
    }
    if (c.vm.notificationIssue) {
        Gap(12)
        Note("알림을 예약하지 못했어요. 기록은 그대로 남아 있어요.", status)
        TextAction("알림 예약 다시 시도", flush = true) { c.vm.syncReminders() }
    }
}

// 일부 기기에서는 앱별 알림 설정 대신 앱 정보 화면에서만 알림을 바꿀 수 있다.
private fun Context.openSettings(intent: Intent): Boolean = try {
    startActivity(intent)
    true
} catch (_: ActivityNotFoundException) {
    false
} catch (_: SecurityException) {
    false
}
