package io.github.vogtflo.hoersaal;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.text.InputType;
import android.view.*;
import android.view.inputmethod.EditorInfo;
import android.widget.*;

// Card that asks for the user name and password of a password lecture.
class PasswordDialog {
    static void show(MainActivity a, String title, Runnable retry) {
        Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = a.column();
        card.setBackground(Ui.rect(a, Ui.SURF, 24));
        card.setPadding(a.dp(24), a.dp(24), a.dp(24), a.dp(20));

        FrameLayout badge = new FrameLayout(a);
        badge.setBackground(Ui.circle(Ui.ACCENT));
        badge.addView(Ui.icon(a, R.drawable.ic_lock, 28, Ui.WHITE), new FrameLayout.LayoutParams(a.dp(28), a.dp(28), Gravity.CENTER));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(a.dp(60), a.dp(60));
        bp.gravity = Gravity.CENTER_HORIZONTAL;
        card.addView(badge, bp);
        card.addView(center(Ui.tv(a, "Locked lecture", 21, Ui.WHITE, true), 14));
        card.addView(center(Ui.tv(a, title, 14, Ui.ACCENT2, true), 4));
        boolean wrong = Api.lectureLogin != null;
        card.addView(center(Ui.tv(a, wrong ? "The last user name and password did not work here."
            : "Enter the user name and password from your lecturer.", 13, wrong ? 0xFFFFB4AB : Ui.MUTED, false), 8));

        EditText name = field(a, card, "User name", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText pw = field(a, card, "Password", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        name.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        pw.setImeOptions(EditorInfo.IME_ACTION_DONE);

        Runnable unlock = () -> {
            Api.lectureLogin = new String[]{name.getText().toString().trim(), pw.getText().toString()};
            d.dismiss();
            retry.run();
        };
        pw.setOnEditorActionListener((v, id, e) -> { unlock.run(); return true; });

        LinearLayout buttons = new LinearLayout(a);
        buttons.setGravity(Gravity.CENTER);
        LinearLayout cancel = Ui.button(a, "Cancel", R.drawable.ic_close, false);
        cancel.setOnClickListener(v -> d.dismiss());
        LinearLayout ok = Ui.button(a, "Unlock", R.drawable.ic_play, true);
        ok.setOnClickListener(v -> unlock.run());
        buttons.addView(cancel);
        LinearLayout.LayoutParams op = new LinearLayout.LayoutParams(-2, -2);
        op.setMargins(a.dp(10), 0, 0, 0);
        buttons.addView(ok, op);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.setMargins(0, a.dp(20), 0, 0);
        card.addView(buttons, rp);

        if (a.user == null) {
            TextView eth = center(Ui.tv(a, "Or sign in with your ETH account", 13, Ui.ACCENT2, true), 8);
            eth.setPadding(0, a.dp(8), 0, 0);
            eth.setOnClickListener(v -> { d.dismiss(); a.startActivity(new android.content.Intent(a, LoginActivity.class)); });
            card.addView(eth);
        }

        ScrollView scroll = new ScrollView(a); // the keyboard leaves little room in landscape
        scroll.addView(card);
        d.setContentView(scroll);
        d.getWindow().setBackgroundDrawable(new ColorDrawable(0));
        d.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        d.show();
        d.getWindow().setLayout(Math.min(a.getResources().getDisplayMetrics().widthPixels - a.dp(40), a.dp(400)), -2);
    }

    private static TextView center(TextView t, int top) {
        t.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, Ui.dp(t.getContext(), top), 0, 0);
        t.setLayoutParams(p);
        return t;
    }

    private static EditText field(MainActivity a, LinearLayout card, String hint, int type) {
        EditText e = new EditText(a);
        e.setHint(hint);
        e.setInputType(type);
        e.setTextColor(Ui.WHITE);
        e.setHintTextColor(Ui.MUTED);
        e.setTextSize(15);
        e.setBackground(Ui.rect(a, Ui.SURF2, 12));
        e.setPadding(a.dp(16), a.dp(14), a.dp(16), a.dp(14));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.setMargins(0, a.dp(12), 0, 0);
        card.addView(e, p);
        return e;
    }
}
