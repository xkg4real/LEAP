package leap.payer;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** 카드 앱 대신 지어낸 결제 알림을 띄운다. 실제 카드 앱과 패키지 이름만 같다. */
public class Post extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        NotificationManager manager = context.getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel("test", "시험", NotificationManager.IMPORTANCE_DEFAULT));
        String text = intent.getStringExtra("text");
        manager.notify(intent.getIntExtra("id", 1), new Notification.Builder(context, "test")
            .setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle(intent.getStringExtra("title"))
            .setContentText(text).setStyle(new Notification.BigTextStyle().bigText(text)).build());
        setResultData(manager.areNotificationsEnabled() ? "posted" : "blocked");
    }
}
