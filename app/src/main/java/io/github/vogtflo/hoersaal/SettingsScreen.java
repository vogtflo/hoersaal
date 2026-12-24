package io.github.vogtflo.hoersaal;

import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import org.json.JSONObject;

// Settings page, built on demand by MainActivity.
class SettingsScreen {
    static View build(MainActivity a) {
        LinearLayout col = a.column();
        col.addView(a.backBar("Settings"));
        col.addView(toggle(a, "Wi-Fi only downloads", "Do not download on mobile data", "wifi"));
        col.addView(toggle(a, "Auto-download new lectures", "For courses in My List, checked when you open the app", "auto"));
        TextView q = Ui.tv(a, qualityName(a), 14, Ui.ACCENT2, true);
        LinearLayout qr = row(a, "Default quality", "Used for streaming and downloads", q);
        qr.setOnClickListener(v -> pickQuality(a, q));
        col.addView(qr);
        LinearLayout st = row(a, String.format("Downloads use %.1f MB", Store.size(a) / 1048576.0), "Tap to delete all downloads", null);
        st.setOnClickListener(v -> new AlertDialog.Builder(a).setTitle("Delete all downloads?")
            .setPositiveButton("Delete", (d, w) -> {
                for (JSONObject m : Store.list(a)) Store.delete(a, m.optString("key"));
                a.render();
            }).setNegativeButton("Cancel", null).show());
        col.addView(st);
        String version = "";
        try {
            android.content.pm.PackageInfo i = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            version = "Hörsaal " + i.versionName + " (build " + i.versionCode + ")\n";
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) {}
        TextView f = Ui.tv(a, version + "Unofficial client for the ETH Zürich Video Portal\n(video.ethz.ch)", 12, Ui.MUTED, false);
        f.setPadding(a.dp(16), a.dp(24), a.dp(16), 0);
        col.addView(f);
        return a.scroll(col);
    }

    private static LinearLayout row(MainActivity a, String title, String sub, View trailing) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(a.dp(16), a.dp(12), a.dp(16), a.dp(12));
        LinearLayout c = a.column();
        c.addView(Ui.tv(a, title, 16, Ui.WHITE, true));
        c.addView(Ui.tv(a, sub, 13, Ui.MUTED, false));
        r.addView(c, new LinearLayout.LayoutParams(0, -2, 1));
        if (trailing != null) r.addView(trailing);
        Ui.ripple(r);
        return r;
    }

    private static View toggle(MainActivity a, String title, String sub, String key) {
        Switch sw = new Switch(a);
        ColorStateList on = new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.ACCENT2, Ui.MUTED});
        ColorStateList track = new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{Ui.ACCENT, Ui.SURF2});
        sw.setThumbTintList(on);
        sw.setTrackTintList(track);
        sw.setChecked(Lists.flag(a, key));
        sw.setOnCheckedChangeListener((b, c) -> {
            Lists.setFlag(a, key, c);
            if (key.equals("auto")) a.autoSetup();
        });
        LinearLayout r = row(a, title, sub, sw);
        r.setOnClickListener(v -> sw.toggle());
        return r;
    }

    private static String qualityName(MainActivity a) {
        int h = Lists.maxH(a);
        return h == 0 ? "Highest" : h + "p";
    }

    private static void pickQuality(MainActivity a, TextView label) {
        String[] n = {"Highest available", "Up to 1080p", "Up to 720p", "Up to 360p"};
        int[] v = {0, 1080, 720, 360};
        int cur = 0;
        for (int i = 0; i < v.length; i++) if (v[i] == Lists.maxH(a)) cur = i;
        new AlertDialog.Builder(a).setTitle("Default quality")
            .setSingleChoiceItems(n, cur, (d, i) -> { Lists.setMaxH(a, v[i]); label.setText(qualityName(a)); d.dismiss(); }).show();
    }
}
