package leap.store;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.webkit.WebView;

/** 구독을 해지하는 가짜 화면. Google Play가 없는 가상 휴대폰에서 LEAP이 여는 주소를 받아 지어낸 페이지를 보여 준다. */
public class Store extends Activity {
    private WebView page;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        page = new WebView(this);
        page.getSettings().setJavaScriptEnabled(true);
        setContentView(page);
        page.loadUrl("file:///android_asset/cancel.html");
    }

    /** 다시 열면 목록부터 시작한다. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        page.reload();
    }
}
