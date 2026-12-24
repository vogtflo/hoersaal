package io.github.vogtflo.hoersaal;

import android.app.AlertDialog;
import android.content.Intent;
import android.view.*;
import android.widget.*;
import java.util.*;
import org.json.*;

// Course page: hero, Play / My List / Download all, lecture list.
class SeriesScreen {
    static final Map<String, JSONArray> CACHE = new HashMap<>(); // series id -> entries; cleared on account change


    static View build(MainActivity act, MainActivity.Item s) {
        LinearLayout col = act.column();
        FrameLayout head = new FrameLayout(act);
        head.setBackground(Ui.tile(s.title));
        ImageView img = new ImageView(act);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Ui.Img.load(img, s.thumb);
        head.addView(img, new FrameLayout.LayoutParams(-1, -1));
        View fade = new View(act);
        fade.setBackground(Ui.fade(0x660D1520, 0x000D1520, 0xFF0D1520));
        head.addView(fade, new FrameLayout.LayoutParams(-1, -1));
        ImageView back = Ui.iconBtn(act, R.drawable.ic_back, Ui.WHITE);
        back.setBackground(Ui.circle(0x88000000));
        back.setOnClickListener(v -> act.pop());
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(act.dp(44), act.dp(44), Gravity.TOP | Gravity.START);
        bp.setMargins(act.dp(8), act.dp(8), 0, 0);
        head.addView(back, bp);
        LinearLayout info = act.column();
        info.setPadding(act.dp(16), 0, act.dp(16), act.dp(8));
        info.addView(Ui.tv(act, "COURSE", 11, Ui.ACCENT2, true));
        TextView t = Ui.tv(act, s.title, 26, Ui.WHITE, true);
        t.setMaxLines(3);
        info.addView(t);
        head.addView(info, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        col.addView(head, new LinearLayout.LayoutParams(-1, (int) (act.heroH() * 0.75)));

        LinearLayout btns = new LinearLayout(act);
        btns.setPadding(act.dp(16), act.dp(4), act.dp(16), act.dp(8));
        LinearLayout play = Ui.button(act, "Play", R.drawable.ic_play, true);
        LinearLayout list = Ui.button(act, "My List", Lists.isSaved(act, s.id) ? R.drawable.ic_check : R.drawable.ic_add, false);
        LinearLayout all = Ui.button(act, "Download all", R.drawable.ic_download, false);
        list.setOnClickListener(v -> Ui.setButton(list, "My List",
            Lists.toggleSaved(act, MainActivity.toJson(s)) ? R.drawable.ic_check : R.drawable.ic_add));
        btns.addView(play);
        for (View b : new View[]{list, all}) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(act.dp(8), 0, 0, 0);
            btns.addView(b, lp);
        }
        HorizontalScrollView hs = new HorizontalScrollView(act);
        hs.setHorizontalScrollBarEnabled(false);
        hs.addView(btns);
        col.addView(hs);
        LinearLayout lectures = act.column();
        lectures.addView(Ui.tv(act, "Loading lectures…", 14, Ui.MUTED, false));
        lectures.getChildAt(0).setPadding(act.dp(16), act.dp(16), 0, 0);
        col.addView(lectures);

        // Show the last known list at once (keeps the scroll position, works offline), then look for changes.
        JSONArray known = CACHE.get(s.id);
        if (known != null) show(act, s, img, lectures, play, all, known);
        act.io.execute(() -> {
            try {
                JSONArray a = Api.seriesEvents(s.id);
                if (known != null && a.toString().equals(known.toString())) return;
                act.ui.post(() -> {
                    CACHE.put(s.id, a);
                    if (lectures.isAttachedToWindow()) show(act, s, img, lectures, play, all, a);
                });
            } catch (Exception e) {
                if (known == null) act.ui.post(() -> ((TextView) lectures.getChildAt(0)).setText("Could not load: " + e.getMessage()));
            }
        });
        return act.scroll(col);
    }

    private static void show(MainActivity act, MainActivity.Item s, ImageView img, LinearLayout box, LinearLayout play,
                             LinearLayout all, JSONArray a) {
        List<MainActivity.Item> l = new ArrayList<>();
        int blocked = 0;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (!o.optString("__typename").equals("AuthorizedEvent")) { blocked++; continue; }
            MainActivity.Item e = new MainActivity.Item();
            e.kind = "EVENT";
            e.id = o.optString("id");
            e.title = o.optString("title");
            e.date = o.optString("created");
            JSONObject sd = o.optJSONObject("syncedData");
            if (sd != null) {
                e.thumb = sd.optString("thumbnail", null);
                e.dur = (long) sd.optDouble("duration", 0);
            }
            l.add(e);
        }
        l.sort((x, y) -> x.date.compareTo(y.date)); // oldest first = lecture order
        if (s.thumb == null && !l.isEmpty()) Ui.Img.load(img, l.get(l.size() / 2).thumb);
        showLectures(act, s, box, play, all, l, blocked);
    }

    private static void showLectures(MainActivity act, MainActivity.Item s, LinearLayout box, LinearLayout play, LinearLayout all, List<MainActivity.Item> l, int blocked) {
        box.removeAllViews();
        if (l.isEmpty()) {
            box.addView(act.empty(blocked > 0 ? "Members only" : "No lectures", blocked > 0 ? "Sign in with your ETH account to watch this course." : "This course has no videos."));
            if (blocked > 0 && act.user == null) addSignIn(act, box);
            return;
        }
        int start = 0;
        for (int i = l.size() - 1; i >= 0; i--) if (Lists.watched(act, l.get(i).id) < 1) start = i; // first unwatched
        for (int i = 0; i < l.size(); i++) // a started one wins
            if (Lists.pos(act, l.get(i).id) > 0 && Lists.watched(act, l.get(i).id) < 1) { start = i; break; }
        final int st = start;
        play.setOnClickListener(v -> act.open(l.get(st), l, st));
        all.setOnClickListener(v -> new AlertDialog.Builder(act).setTitle("Download all?")
            .setMessage(Ui.count(l.size(), "lecture") + " will download one after another.")
            .setPositiveButton("Download", (d, w) -> downloadAll(act, l)).setNegativeButton("Cancel", null).show());
        List<String> ids = new ArrayList<>();
        for (MainActivity.Item e : l) ids.add(e.id);
        Lists.course(act, s.id, ids, blocked > 0);
        float[] p = Lists.summary(new JSONArray(ids), Lists.watched(act));
        box.addView(act.sectionTitle((int) p[0] + " of " + l.size() + " watched"));
        Ui.Bar bar = new Ui.Bar(act);
        bar.set(p[1]);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, act.dp(4));
        blp.setMargins(act.dp(16), act.dp(6), act.dp(16), act.dp(6));
        box.addView(bar, blp);
        if (blocked > 0) {
            String what = blocked + (blocked == 1 ? " lecture is" : " lectures are");
            TextView hint = Ui.tv(act, what + (act.user == null ? " locked. Sign in to see more." : " not available to your account."), 13, Ui.MUTED, false);
            hint.setGravity(Gravity.CENTER);
            hint.setPadding(0, act.dp(8), 0, act.dp(6));
            box.addView(hint);
            if (act.user == null) addSignIn(act, box);
        }
        for (int i = 0; i < l.size(); i++) box.addView(act.listRow(l.get(i), l, i));
    }

    private static void addSignIn(MainActivity act, LinearLayout box) {
        LinearLayout go = Ui.button(act, "Sign in", R.drawable.ic_person, true);
        go.setOnClickListener(v -> act.startActivity(new Intent(act, LoginActivity.class)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        box.addView(go, lp);
    }

    private static void downloadAll(MainActivity act, List<MainActivity.Item> l) {
        act.io.execute(() -> {
            int n = 0;
            List<MainActivity.Item> locked = new ArrayList<>();
            JSONObject ask = null;
            for (MainActivity.Item it : l) {
                if (act.states.containsKey(it.id)) continue;
                try {
                    JSONObject ev = Api.event(it.id);
                    List<JSONObject> ts = Dl.tracks(ev);
                    if (ts == null && Api.needsPassword(ev)) { locked.add(it); if (ask == null) ask = ev; continue; }
                    if (ts == null || ts.isEmpty()) continue;
                    String series = ev.optJSONObject("series") == null ? "" : ev.getJSONObject("series").optString("title");
                    String r = Dl.start(act, it.id, ev.optString("title"), series,
                        Api.thumb(ev), Dl.pick(act, ts));
                    if (r != null) { act.offer(r, "", () -> downloadAll(act, l)); return; }
                    n++;
                } catch (Exception ignored) {}
            }
            act.toast(Ui.count(n, "download") + " queued");
            if (ask != null) act.denied(ask, () -> downloadAll(act, locked));
        });
    }
}
