package leap.helper;

import android.accessibilityservice.AccessibilityService;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.ArrayList;
import java.util.List;

/** 가상 휴대폰의 화면 글자를 읽고 누른다. uiautomator는 느린 에뮬레이터에서 멈추고 한글을 입력하지 못해 대신 쓴다. */
public class Helper extends AccessibilityService {
    private BroadcastReceiver receiver;

    private static String clean(CharSequence text) {
        return text == null ? "" : text.toString().replace("\n", "\\n").replace("\t", " ");
    }

    private static void walk(AccessibilityNodeInfo node, List<AccessibilityNodeInfo> out) {
        if (node == null) return;
        if (node.isVisibleToUser()) out.add(node);
        for (int i = 0; i < node.getChildCount(); i++) walk(node.getChild(i), out);
    }

    private List<AccessibilityNodeInfo> screen() {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        for (AccessibilityWindowInfo window : getWindows())
            if (window.getType() != AccessibilityWindowInfo.TYPE_INPUT_METHOD) walk(window.getRoot(), out);
        return out;
    }

    private static String line(AccessibilityNodeInfo node) {
        Rect box = new Rect();
        node.getBoundsInScreen(box);
        String flags = (node.isClickable() ? "C" : "") + (node.isEditable() ? "E" : "") + (node.isScrollable() ? "S" : "")
            + (node.isCheckable() ? node.isChecked() ? "+" : "-" : "") + (node.isEnabled() ? "" : "!") + (node.isHeading() ? "H" : "");
        String state = Build.VERSION.SDK_INT >= 30 ? clean(node.getStateDescription()) : "";
        return box.left + "," + box.top + "," + box.right + "," + box.bottom + "\t" + flags + "\t" + clean(node.getPackageName())
            + "\t" + clean(node.getText()) + "\t" + clean(node.getContentDescription()) + "\t" + state;
    }

    private String run(Intent intent) {
        String op = intent.getStringExtra("op");
        int n = intent.getIntExtra("n", 0);
        List<AccessibilityNodeInfo> nodes = screen();
        if (op.equals("dump")) {
            StringBuilder out = new StringBuilder();
            for (AccessibilityNodeInfo node : nodes) out.append(line(node)).append('\n');
            return out.toString();
        }
        for (AccessibilityNodeInfo node : nodes) {
            if (op.equals("set") && node.isEditable() && n-- == 0) {
                Bundle text = new Bundle();
                text.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, intent.getStringExtra("text"));
                node.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                return String.valueOf(node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, text));
            }
            if (op.equals("scroll") && node.isScrollable())
                return String.valueOf(node.performAction(n == 0 ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                    : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD));
        }
        return "";
    }

    @Override protected void onServiceConnected() {
        // 느린 기기에서는 지난 화면이 캐시에 남아 있다.
        if (Build.VERSION.SDK_INT >= 33) setCacheEnabled(false);
        receiver = new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) {
                setResultData(run(intent));
            }
        };
        registerReceiver(receiver, new IntentFilter("leap.helper.DO"));
    }

    @Override public void onDestroy() {
        if (receiver != null) unregisterReceiver(receiver);
        super.onDestroy();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override public void onInterrupt() {}
}
