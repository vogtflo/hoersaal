package io.github.vogtflo.hoersaal;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.webkit.*;
import android.widget.*;

// Login happens on ETH's own SSO page; the app never sees the password.
public class LoginActivity extends Activity {
    private final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
    private boolean closing;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.BG);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 16), 0, 0, 0);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        bar.addView(logo, new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));
        TextView t = Ui.tv(this, "Sign in", 17, Ui.WHITE, true);
        t.setPadding(Ui.dp(this, 10), 0, 0, 0);
        t.setSingleLine();
        t.setEllipsize(android.text.TextUtils.TruncateAt.START); // the end of a host name matters most
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView close = Ui.iconBtn(this, R.drawable.ic_close, Ui.WHITE);
        close.setOnClickListener(v -> finish());
        bar.addView(close);
        WebView w;
        try { w = new WebView(this); }
        catch (RuntimeException e) { // missing or switched off
            Toast.makeText(this, "Sign-in needs Android System WebView", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        w.setBackgroundColor(Color.WHITE);
        w.getSettings().setJavaScriptEnabled(true);
        w.getSettings().setDomStorageEnabled(true);
        w.setWebViewClient(new WebViewClient() {
            @Override public void doUpdateVisitedHistory(WebView v, String url, boolean reload) {
                t.setText(android.net.Uri.parse(url).getHost()); // which site asks for the password
            }
        });
        root.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 52)));
        root.addView(w, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        w.loadUrl(Api.HOST + "/~session");
        h.postDelayed(poll, 1500);
    }

    // Asks the server every 1.5 s; closes by itself once a user is signed in.
    private final Runnable poll = new Runnable() {
        @Override public void run() {
            CookieManager.getInstance().flush();
            new Thread(() -> {
                String u = Api.user();
                runOnUiThread(() -> {
                    if (u != null && !u.isEmpty()) { closing = true; finish(); }
                    else if (!closing) h.postDelayed(poll, 1500);
                });
            }).start();
        }
    };

    @Override protected void onDestroy() {
        super.onDestroy();
        closing = true;
        h.removeCallbacksAndMessages(null);
    }
}
