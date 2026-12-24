package io.github.vogtflo.hoersaal;

import android.app.AlertDialog;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.File;
import java.util.*;

// Downloads tab: one row per course, plus Stop all / Resume all.
class DownloadsScreen {
    private static String state(MainActivity a) {
        return !DownloadService.PROGRESS.isEmpty() + ":" + Dl.paused(a, true).size() + ":" + Store.list(a).size();
    }

    static View build(MainActivity a) {
        LinearLayout col = a.column();
        TextView h = Ui.tv(a, "Downloads", 26, Ui.WHITE, true);
        h.setPadding(a.dp(16), a.dp(8), a.dp(16), 0);
        col.addView(h);
        List<MainActivity.Item> l = a.downloadItems(false);
        TextView sub = Ui.tv(a, String.format("%s · %.1f MB on this device", Ui.count(l.size(), "video"), Store.size(a) / 1048576.0), 13, Ui.MUTED, false);
        sub.setPadding(a.dp(16), a.dp(2), a.dp(16), a.dp(4));
        col.addView(sub);
        int stopped = Dl.paused(a, true).size();
        boolean running = !DownloadService.PROGRESS.isEmpty();
        if (running || stopped > 0) {
            LinearLayout bar = new LinearLayout(a);
            bar.setPadding(a.dp(16), a.dp(8), 0, a.dp(4));
            if (running) {
                LinearLayout stop = Ui.button(a, "Stop all", R.drawable.ic_close, false);
                stop.setOnClickListener(v -> Dl.stopAll(a));
                bar.addView(stop);
            }
            if (stopped > 0) {
                LinearLayout resume = Ui.button(a, "Resume all (" + stopped + ")", R.drawable.ic_download, true);
                resume.setOnClickListener(v -> a.resumeAllUi());
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-2, -2);
                if (running) rp.setMargins(a.dp(10), 0, 0, 0);
                bar.addView(resume, rp);
            }
            col.addView(bar);
        }
        List<String> seen = new ArrayList<>(); // keys of watched lectures that are on the device
        long bytes = 0;
        for (MainActivity.Item it : l) {
            File mp4 = new File(Store.dir(a), it.key + ".mp4");
            if (mp4.exists() && Lists.finished(Lists.watched(a), it.id, Lists.pos(a, it.id))) {
                seen.add(it.key);
                bytes += mp4.length();
            }
        }
        if (!seen.isEmpty()) {
            String mb = String.format("%.0f MB", bytes / 1048576.0);
            LinearLayout del = Ui.button(a, "Delete watched (" + seen.size() + " · " + mb + ")", R.drawable.ic_delete, false);
            del.setOnClickListener(v -> new AlertDialog.Builder(a).setTitle("Delete watched lectures?")
                .setMessage(Ui.count(seen.size(), "download") + ", " + mb + ". Your progress stays, and you can download them again.")
                .setPositiveButton("Delete", (d, w) -> { for (String k : seen) Store.delete(a, k); a.refresh(); })
                .setNegativeButton("Cancel", null).show());
            LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(-2, -2);
            dp.setMargins(a.dp(16), a.dp(4), a.dp(16), a.dp(4));
            col.addView(del, dp);
        }
        if (l.isEmpty()) {
            col.addView(a.empty("No downloads yet", "Tap the download button on any lecture to watch it offline."));
            LinearLayout go = Ui.button(a, "Find something to watch", R.drawable.ic_search, true);
            go.setOnClickListener(v -> a.selectTab(1));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            col.addView(go, lp);
        }
        Map<String, List<MainActivity.Item>> groups = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (MainActivity.Item it : l) groups.computeIfAbsent(it.group.isEmpty() ? "Other" : it.group, k -> new ArrayList<>()).add(it);
        for (Map.Entry<String, List<MainActivity.Item>> g : groups.entrySet()) {
            g.getValue().sort((x, y) -> x.title.compareToIgnoreCase(y.title));
            col.addView(a.row(g.getKey(), g.getValue()));
        }
        String now = state(a);
        a.updaters.add(() -> { if (!now.equals(state(a))) a.refresh(); }); // started, stopped, added or deleted
        return a.scroll(col);
    }
}
