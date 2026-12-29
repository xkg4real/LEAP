package leap.store;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;

import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 구독을 해지하는 가짜 화면. Google Play가 없는 가상 휴대폰에서 LEAP이 여는 주소를 받는다.
 * 글과 순서는 assets/cancel.html에서 읽고, 실제 스토어처럼 앱의 화면으로 그린다.
 */
public class Store extends Activity {
    private static final Pattern SECTION = Pattern.compile("<section id=\"(\\w+)\"[^>]*>(.*?)</section>", Pattern.DOTALL);
    private static final Pattern PART = Pattern.compile("<(h1|p|button|label|input)([^>]*)>([^<]*)(?:<input[^>]*>([^<]*))?");

    private final Map<String, String> pages = new LinkedHashMap<>();
    private String name = "";
    /** 처음 from으로 갈 차례에 to로 간다. 끼어드는 화면은 한 번만 나온다. */
    private String from, to;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        try (InputStream file = getAssets().open("cancel.html")) {
            byte[] bytes = new byte[file.available()];
            int size = file.read(bytes);
            Matcher found = SECTION.matcher(new String(bytes, 0, size, StandardCharsets.UTF_8));
            while (found.find()) pages.put(found.group(1), found.group(2));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        show("list");
    }

    /** 다시 열면 목록부터 시작한다. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        show("list");
    }

    private static String value(String attributes, String key) {
        Matcher found = Pattern.compile(key + "=\"([^\"]*)\"").matcher(attributes);
        return found.find() ? found.group(1) : null;
    }

    private void show(String id) {
        int unit = Math.round(getResources().getDisplayMetrics().density);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(20 * unit, 20 * unit, 20 * unit, 20 * unit);
        page.addView(text("시험용으로 지어낸 화면이에요", 14));
        RadioGroup reasons = new RadioGroup(this);
        Matcher part = PART.matcher(pages.get(id));
        while (part.find()) {
            String attributes = part.group(2), said = part.group(3).trim().replace("○○", name);
            switch (part.group(1)) {
                case "h1": page.addView(text(said, 26)); break;
                case "p":
                    TextView line = text(said, 17);
                    if ("far".equals(value(attributes, "class"))) line.setMinHeight(getResources().getDisplayMetrics().heightPixels * 9 / 10);
                    page.addView(line);
                    break;
                case "label":
                    if (reasons.getParent() == null) page.addView(reasons);
                    RadioButton reason = new RadioButton(this);
                    reason.setText(part.group(4).trim());
                    reasons.addView(reason);
                    break;
                case "input":
                    EditText secret = new EditText(this);
                    secret.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                    secret.setHint(value(attributes, "aria-label"));
                    page.addView(secret);
                    break;
                default:
                    Button button = new Button(this);
                    button.setText(said);
                    button.setAllCaps(false);
                    if (attributes.contains("disabled")) {
                        button.setEnabled(false);
                        reasons.setOnCheckedChangeListener((group, picked) -> button.setEnabled(true));
                    }
                    button.setOnClickListener(view -> press(said, attributes));
                    page.addView(button);
            }
        }
        ScrollView scroll = new ScrollView(this);
        scroll.addView(page);
        setContentView(scroll);
    }

    private void press(String said, String attributes) {
        String cut = value(attributes, "data-cut"), next = value(attributes, "data-go");
        if (cut != null) {
            name = said;
            from = cut.isEmpty() ? null : cut.split(":")[0];
            to = cut.isEmpty() ? null : cut.split(":")[1];
        }
        if (next.equals(from)) {
            next = to;
            from = null;
        }
        show(next);
    }

    private TextView text(String said, int size) {
        TextView view = new TextView(this);
        view.setText(said);
        view.setTextSize(size);
        view.setPadding(0, 16, 0, 16);
        if (size > 20) view.setAccessibilityHeading(true);
        return view;
    }
}
