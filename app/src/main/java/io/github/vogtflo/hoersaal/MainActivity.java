package io.github.vogtflo.hoersaal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.os.*;
import android.text.TextUtils;
import android.view.*;
import android.webkit.CookieManager;
import android.widget.*;
import java.io.File;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import org.json.*;

public class MainActivity extends Activity {
    static class Item {
        String kind, id, title, sub = "", thumb, key, date = "", group;
        long dur;
        int pos;
        boolean locked;
        // kind: EVENT | SERIES | PLAYLIST | DL
    }

    private static final String[][] DEPTS = {{"D-ARCH", "Architecture"}, {"D-BAUG", "Civil, Environmental and Geomatic Engineering"},
        {"D-BIOL", "Biology"}, {"D-BSSE", "Biosystems Science and Engineering"}, {"D-CHAB", "Chemistry and Applied Biosciences"},
        {"D-EAPS", "Earth and Planetary Sciences"}, {"D-GESS", "Humanities, Social and Political Sciences"},
        {"D-HEST", "Health Sciences and Technology"}, {"D-INFK", "Computer Science"},
        {"D-ITET", "Information Technology and Electrical Engineering"}, {"D-MATH", "Mathematics"}, {"D-MATL", "Materials"},
        {"D-MAVT", "Mechanical and Process Engineering"}, {"D-MTEC", "Management, Technology and Economics"},
        {"D-PHYS", "Physics"}, {"D-USYS", "Environmental Systems Science"}};
    // Home rows fetched once per process (UI thread only).
    private static final List<String> rowTitles = new ArrayList<>();
    private static final List<List<Item>> rowItems = new ArrayList<>();
    private static final List<String> rowCodes = new ArrayList<>();
    private static String newKey = ""; // saved-course ids the "new" row was computed for
    private static List<Item> newItems = new ArrayList<>();
    private static boolean newLoading;
    private static boolean loading;
    private static String syncedDay = "", rowDay = ""; // once a day, also if the app stays in memory

    final ExecutorService io = Executors.newFixedThreadPool(4);
    final Handler ui = new Handler(Looper.getMainLooper());
    final List<Runnable> updaters = new ArrayList<>();
    private final ArrayList<Supplier<View>> stack = new ArrayList<>();
    Map<String, String> states = new HashMap<>(); // event id -> "✓" | "NN%" | "…" | "⏸"
    private List<Item> queue = new ArrayList<>();
    private final SearchScreen search = new SearchScreen(this);
    String user;
    private int tab;
    private boolean built;
    private FrameLayout content, heroHolder, avatarBox;
    private LinearLayout topBar, remoteBox, newBox;
    private final ImageView[] navIc = new ImageView[4];
    private android.net.ConnectivityManager.NetworkCallback net;
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            refreshStates();
            for (Runnable u : new ArrayList<>(updaters)) u.run();
            ui.postDelayed(this, 1000);
        }
    };

    int dp(float v) { return Ui.dp(this, v); }
    private int cardW() { return dp(Math.max(140, Math.min(240, getResources().getConfiguration().screenWidthDp / 2.4f))); }
    int heroH() { return Math.min(dp(380), (int) (getResources().getDisplayMetrics().widthPixels * 0.66)); }
    LinearLayout column() { LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); return c; }
    ScrollView scroll(View v) {
        ScrollView s = new ScrollView(this);
        s.setVerticalScrollBarEnabled(false);
        v.setPadding(v.getPaddingLeft(), v.getPaddingTop(), v.getPaddingRight(), dp(24));
        s.addView(v);
        return s;
    }

    // ---- lifecycle / shell

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.SURF);
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 0);
        LinearLayout root = column();
        root.setBackgroundColor(Ui.BG);

        topBar = new LinearLayout(this);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(16), 0, dp(8), 0);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        logo.setAdjustViewBounds(true);
        ImageView gear = Ui.iconBtn(this, R.drawable.ic_gear, Ui.WHITE);
        gear.setOnClickListener(v -> push(() -> SettingsScreen.build(this)));
        avatarBox = new FrameLayout(this);
        avatarBox.setBackground(Ui.circle(Ui.SURF2));
        avatarBox.setOnClickListener(v -> avatarClick());
        topBar.addView(logo, new LinearLayout.LayoutParams(dp(32), dp(32)));
        topBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        topBar.addView(gear);
        LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(dp(32), dp(32));
        ap.setMargins(dp(4), 0, dp(8), 0);
        topBar.addView(avatarBox, ap);
        updateAvatar();

        content = new FrameLayout(this);
        LinearLayout nav = new LinearLayout(this);
        nav.setBackgroundColor(Ui.SURF);
        int[] ic = {R.drawable.ic_home, R.drawable.ic_search, R.drawable.ic_download, R.drawable.ic_bookmark};
        String[] nm = {"Home", "Search", "Downloads", "My List"};
        for (int i = 0; i < 4; i++) {
            LinearLayout it = column();
            it.setGravity(Gravity.CENTER);
            it.setPadding(0, dp(14), 0, dp(14));
            navIc[i] = Ui.icon(this, ic[i], 26, Ui.MUTED);
            it.setContentDescription(nm[i]);
            it.addView(navIc[i]);
            final int t = i;
            it.setOnClickListener(v -> selectTab(t));
            Ui.ripple(it);
            nav.addView(it, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(topBar, new LinearLayout.LayoutParams(-1, dp(52)));
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(nav, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
        selectTab(0);
        io.execute(() -> Ui.Img.trim(getCacheDir()));
        built = true;
    }

    @Override protected void onResume() {
        super.onResume();
        Dl.allowMobile = false; // a "download anyway" from the player must not carry over to Resume all
        refreshUser();
        if (Lists.flag(this, "auto") && !today().equals(syncedDay)) autoSetup();
        ui.removeCallbacks(tick);
        ui.post(tick);
        io.execute(() -> Dl.resumeAll(this, false)); // continue anything that stopped, but not what the user stopped
        net = new android.net.ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(android.net.Network n) {
                Dl.allowMobile = false; // "download anyway" is for one network only
                io.execute(() -> Dl.resumeAll(MainActivity.this, false));
            }
        };
        getSystemService(android.net.ConnectivityManager.class).registerDefaultNetworkCallback(net);
        if (built) refresh(); // position / download changes made elsewhere
    }

    @Override protected void onPause() {
        super.onPause();
        Dl.allowMobile = false;
        ui.removeCallbacks(tick);
        if (net != null) getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(net);
        net = null;
    }

    @Override protected void onActivityResult(int req, int res, Intent d) {
        if (res == RESULT_OK && !queue.isEmpty()) play(queue.remove(0)); // next lecture
    }

    @Override public void onBackPressed() {
        if (stack.size() > 1) pop();
        else if (tab != 0) selectTab(0);
        else super.onBackPressed();
    }

    private Supplier<View> tabBuilder(int t) {
        switch (t) {
            case 1: return search::build;
            case 2: return () -> DownloadsScreen.build(this);
            case 3: return this::libraryScreen;
            default: return this::homeScreen;
        }
    }

    void selectTab(int t) {
        tab = t;
        stack.clear();
        stack.add(tabBuilder(t));
        for (int i = 0; i < 4; i++) {
            navIc[i].setColorFilter(i == t ? Ui.WHITE : Ui.MUTED);
        }
        render();
    }

    private void push(Supplier<View> s) { stack.add(s); render(); }
    void pop() { stack.remove(stack.size() - 1); render(); }

    void render() {
        updaters.clear();
        heroHolder = null;
        remoteBox = null;
        newBox = null;
        View v = stack.get(stack.size() - 1).get();
        content.removeAllViews();
        content.addView(v, new FrameLayout.LayoutParams(-1, -1));
        topBar.setVisibility(stack.size() == 1 ? View.VISIBLE : View.GONE);
    }

    // Rebuild after data changed, keeping the scroll position.
    void refresh() {
        View old = content.getChildAt(0);
        int y = old instanceof ScrollView ? old.getScrollY() : 0;
        render();
        View now = content.getChildAt(0);
        if (y > 0 && now instanceof ScrollView) now.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                v.removeOnLayoutChangeListener(this);
                v.scrollTo(0, y);
            }
        });
    }

    void toast(String s) { ui.post(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }

    // ---- account

    private void refreshUser() {
        io.execute(() -> {
            String r = Api.user();
            ui.post(() -> {
                if (r == null) return; // offline: keep state, downloads still work
                String u = r.isEmpty() ? null : r;
                if (!Lists.flag(this, "askedLogin")) { // offered on the first open only; the avatar signs in later
                    Lists.setFlag(this, "askedLogin", true);
                    if (u == null) startActivity(new Intent(this, LoginActivity.class));
                }
                boolean changed = !Objects.equals(u, user);
                user = u;
                updateAvatar();
                if (changed && u != null) autoSetup(); // locked courses were skipped while signed out
                if (changed && built) { SeriesScreen.CACHE.clear(); rowTitles.clear(); rowItems.clear(); rowCodes.clear(); newKey = null; render(); }
            });
        });
    }

    private void updateAvatar() {
        avatarBox.removeAllViews();
        if (user == null) {
            avatarBox.addView(Ui.icon(this, R.drawable.ic_person, 18, Ui.MUTED), new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        } else {
            TextView t = Ui.tv(this, user.substring(0, 1).toUpperCase(), 15, Ui.WHITE, true);
            t.setGravity(Gravity.CENTER);
            avatarBox.addView(t, new FrameLayout.LayoutParams(-1, -1));
        }
    }

    private void avatarClick() {
        AlertDialog.Builder b = new AlertDialog.Builder(this).setNegativeButton("Cancel", null);
        if (user == null) b.setTitle("Not signed in").setPositiveButton("Sign in", (d, w) -> startActivity(new Intent(this, LoginActivity.class)));
        else b.setTitle("Signed in as " + user).setPositiveButton("Log out", (d, w) -> logout());
        b.show();
    }

    private void logout() {
        CookieManager.getInstance().removeAllCookies(null);
        CookieManager.getInstance().flush();
        Api.lectureLogin = null;
        refreshUser();
    }

    // ---- data parsing

    static Item fromJson(JSONObject o) {
        Item it = new Item();
        it.kind = o.optString("kind");
        it.id = o.optString("id");
        it.title = o.optString("title");
        it.sub = o.optString("sub");
        it.thumb = o.optString("thumb", "").isEmpty() ? null : o.optString("thumb");
        return it;
    }

    static JSONObject toJson(Item it) {
        try {
            return new JSONObject().put("kind", it.kind).put("id", it.id).put("title", it.title)
                .put("sub", it.sub == null ? "" : it.sub).put("thumb", it.thumb == null ? "" : it.thumb);
        } catch (JSONException e) { return new JSONObject(); }
    }

    private List<Item> fromList(List<JSONObject> l) {
        List<Item> r = new ArrayList<>();
        for (JSONObject o : l) r.add(fromJson(o));
        return r;
    }

    List<Item> parse(JSONArray a) throws JSONException {
        List<Item> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            Item it = new Item();
            it.title = o.optString("title");
            it.date = o.optString("created", o.optString("sCreated"));
            if (o.getString("__typename").equals("SearchSeries")) {
                it.kind = "SERIES";
                it.id = "sr" + o.getString("id").substring(2); // search ids use a different prefix
                it.sub = "Course";
                JSONObject ts = o.optJSONObject("thumbnailStack");
                if (ts != null && ts.optJSONArray("thumbnails") != null && ts.getJSONArray("thumbnails").length() > 0)
                    it.thumb = ts.getJSONArray("thumbnails").getJSONObject(0).optString("url", null);
            } else {
                it.kind = "EVENT";
                it.id = "ev" + o.getString("id").substring(2);
                it.sub = creators(o.optJSONArray("creators"));
                if (it.sub.isEmpty()) it.sub = o.optString("seriesTitle");
                it.thumb = o.optString("thumbnail", null);
                it.dur = (long) o.optDouble("duration", 0);
                it.locked = !o.optBoolean("userIsAuthorized", true);
            }
            l.add(it);
        }
        return l;
    }

    private String creators(JSONArray a) {
        if (a == null) return "";
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < a.length(); i++) s.append(i > 0 ? ", " : "").append(a.optString(i));
        return s.toString();
    }

    private String fmtDur(long ms) {
        long m = ms / 60000;
        return m >= 60 ? (m / 60) + "h " + (m % 60) + "m" : m + " min";
    }

    private String meta(Item it) {
        String d = it.date.length() >= 10 ? it.date.substring(0, 10) : it.date;
        return it.dur > 0 ? (d.isEmpty() ? "" : d + " · ") + fmtDur(it.dur) : d;
    }

    private List<Item> continueItems() {
        List<Item> l = new ArrayList<>();
        for (JSONObject o : Lists.list(Lists.arr(this, "recent"))) {
            Item it = new Item();
            it.kind = "EVENT";
            it.id = o.optString("id");
            it.title = o.optString("title");
            it.sub = o.optString("sub");
            it.thumb = o.optString("thumb", "").isEmpty() ? null : o.optString("thumb");
            it.pos = o.optInt("pos");
            it.dur = o.optInt("dur");
            l.add(it);
        }
        return l;
    }

    // All downloads (or only finished ones) as lecture items; group = course title.
    List<Item> downloadItems(boolean readyOnly) {
        List<Item> l = new ArrayList<>();
        for (JSONObject m : Store.list(this)) {
            Item it = new Item();
            it.kind = "EVENT";
            it.key = m.optString("key");
            it.id = m.optString("event");
            it.title = m.optString("title");
            it.group = m.optString("series");
            it.sub = m.optString("label");
            if (readyOnly && !new File(Store.dir(this), it.key + ".mp4").exists()) continue;
            File jpg = new File(Store.dir(this), it.key + ".jpg");
            it.thumb = jpg.exists() ? jpg.getPath() : m.optString("thumb", null);
            l.add(it);
        }
        return l;
    }

    private void refreshStates() {
        Map<String, String> m = new HashMap<>();
        for (JSONObject o : Store.list(this)) {
            String ev = o.optString("event"), key = o.optString("key");
            if (new File(Store.dir(this), key + ".mp4").exists()) m.put(ev, "✓");
            else if (!"✓".equals(m.get(ev))) {
                long[] p = DownloadService.PROGRESS.get(key);
                m.put(ev, p == null ? "⏸" : p[1] > 0 ? 100 * p[0] / p[1] + "%" : "…");
            }
        }
        states = m;
    }

    // ---- reusable views

    TextView sectionTitle(String s) {
        TextView t = Ui.tv(this, s, 18, Ui.WHITE, true);
        t.setPadding(dp(16), dp(22), dp(16), dp(8));
        return t;
    }

    private Ui.Badge badge(Item it, int size) {
        Ui.Badge b = new Ui.Badge(this, size);
        b.set(states.get(it.id));
        updaters.add(() -> b.set(states.get(it.id)));
        b.setOnClickListener(v -> thumbDl(it));
        return b;
    }

    View row(String title, List<Item> l) { return row(title, l, (Runnable) null); }

    private View row(String title, List<Item> l, Runnable onTitle) {
        LinearLayout box = column();
        TextView head = sectionTitle(onTitle == null ? title : title + "  ›");
        if (onTitle != null) head.setOnClickListener(v -> onTitle.run());
        box.addView(head);
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout line = new LinearLayout(this);
        line.setPadding(dp(12), 0, dp(12), 0);
        int w = cardW();
        for (Item it : l) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, -2);
            lp.setMargins(dp(4), 0, dp(4), 0);
            line.addView(card(it, w), lp);
        }
        hs.addView(line);
        box.addView(hs);
        return box;
    }

    private View card(Item it, int w) {
        LinearLayout c = column();
        FrameLayout th = new FrameLayout(this);
        Ui.round(th, 6);
        if (it.kind.equals("EVENT")) {
            th.setBackground(Ui.tile(it.title));
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Ui.Img.load(img, it.thumb);
            th.addView(img, new FrameLayout.LayoutParams(-1, -1));
            if (it.locked && user == null)
                th.addView(Ui.icon(this, R.drawable.ic_lock, 16, Ui.WHITE), new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.TOP | Gravity.END) {{ setMargins(0, dp(6), dp(6), 0); }});
            th.addView(badge(it, 30), new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END) {{ setMargins(0, 0, dp(6), dp(8)); }});
            // Continue watching shows where Resume jumps to, everything else the furthest point.
            addBar(th, it.pos > 0 && it.dur > 0 ? (float) it.pos / it.dur : Lists.watched(this, it.id));
        } else {
            th.setBackground(Ui.tile(it.title));
            if (it.thumb != null) {
                ImageView pic = new ImageView(this);
                pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Ui.Img.load(pic, it.thumb);
                th.addView(pic, new FrameLayout.LayoutParams(-1, -1));
            }
            View shade = new View(this);
            shade.setBackground(Ui.fade(0x00000000, 0x00000000, 0xCC000000));
            th.addView(shade, new FrameLayout.LayoutParams(-1, -1));
            LinearLayout in = column();
            in.setGravity(Gravity.BOTTOM);
            in.setPadding(dp(10), dp(8), dp(10), dp(8));
            in.addView(Ui.tv(this, it.kind.equals("PLAYLIST") ? "PLAYLIST" : it.group != null ? it.group : "COURSE", 9, 0xB3FFFFFF, true));
            TextView t = Ui.tv(this, it.title, 15, Ui.WHITE, true);
            t.setMaxLines(3);
            t.setEllipsize(TextUtils.TruncateAt.END);
            in.addView(t);
            th.addView(in, new FrameLayout.LayoutParams(-1, -1));
            if (it.kind.equals("SERIES")) addBar(th, Lists.courseProgress(this, it.id)[1]);
        }
        c.addView(th, new LinearLayout.LayoutParams(w, w * 9 / 16));
        if (it.kind.equals("EVENT")) {
            TextView t = Ui.tv(this, it.title, 13, Ui.WHITE, true);
            t.setMaxLines(2);
            t.setEllipsize(TextUtils.TruncateAt.END);
            t.setPadding(0, dp(6), 0, 0);
            c.addView(t);
            if (!it.sub.isEmpty()) {
                TextView s = Ui.tv(this, it.sub, 11, Ui.MUTED, false);
                s.setSingleLine();
                s.setEllipsize(TextUtils.TruncateAt.END);
                c.addView(s);
            }
        }
        c.setOnClickListener(v -> open(it, null, 0));
        c.setOnLongClickListener(v -> { longPress(it, null); return true; });
        return c;
    }

    private void addBar(FrameLayout th, float f) {
        if (f <= 0) return;
        Ui.Bar bar = new Ui.Bar(this);
        bar.set(f);
        th.addView(bar, new FrameLayout.LayoutParams(-1, dp(3), Gravity.BOTTOM));
    }

    // Vertical list row (search results, lectures, collections).
    View listRow(Item it, List<Item> ctx, int pos) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), dp(7), dp(12), dp(7));
        FrameLayout th = new FrameLayout(this);
        Ui.round(th, 6);
        if (it.kind.equals("EVENT")) {
            th.setBackgroundColor(Ui.SURF2);
            ImageView img = new ImageView(this);
            img.setScaleType(ImageView.ScaleType.CENTER_CROP);
            Ui.Img.load(img, it.thumb);
            th.addView(img, new FrameLayout.LayoutParams(-1, -1));
            addBar(th, Lists.watched(this, it.id));
        } else {
            th.setBackground(Ui.tile(it.title));
            if (it.thumb != null) {
                ImageView pic = new ImageView(this);
                pic.setScaleType(ImageView.ScaleType.CENTER_CROP);
                Ui.Img.load(pic, it.thumb);
                th.addView(pic, new FrameLayout.LayoutParams(-1, -1));
            }
        }
        if (it.kind.equals("SERIES")) addBar(th, Lists.courseProgress(this, it.id)[1]);
        r.addView(th, new LinearLayout.LayoutParams(dp(136), dp(77)));
        LinearLayout col = column();
        col.setPadding(dp(12), 0, dp(8), 0);
        TextView t = Ui.tv(this, (it.locked && user == null ? "🔒 " : "") + it.title, 15, Ui.WHITE, true);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(t);
        if (!it.sub.isEmpty()) {
            TextView s = Ui.tv(this, it.sub, 12, Ui.MUTED, false);
            s.setMaxLines(1);
            s.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(s);
        }
        String m = meta(it);
        if (!m.isEmpty()) col.addView(Ui.tv(this, m, 12, Ui.MUTED, false));
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        if (it.kind.equals("EVENT")) r.addView(badge(it, 36));
        else r.addView(Ui.icon(this, R.drawable.ic_chevron, 24, Ui.MUTED));
        r.setOnClickListener(v -> open(it, ctx, pos));
        r.setOnLongClickListener(v -> { longPress(it, null); return true; });
        Ui.ripple(r);
        return r;
    }

    View empty(String title, String text) {
        LinearLayout c = column();
        c.setGravity(Gravity.CENTER);
        c.setPadding(dp(32), dp(48), dp(32), dp(24));
        TextView t = Ui.tv(this, title, 18, Ui.WHITE, true);
        t.setGravity(Gravity.CENTER);
        TextView s = Ui.tv(this, text, 14, Ui.MUTED, false);
        s.setGravity(Gravity.CENTER);
        s.setPadding(0, dp(8), 0, 0);
        c.addView(t);
        c.addView(s);
        return c;
    }

    View backBar(String title) {
        LinearLayout b = new LinearLayout(this);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(4), dp(4), dp(8), dp(4));
        ImageView back = Ui.iconBtn(this, R.drawable.ic_back, Ui.WHITE);
        back.setOnClickListener(v -> pop());
        b.addView(back);
        b.addView(Ui.tv(this, title, 18, Ui.WHITE, true));
        return b;
    }

    // ---- Home

    private View homeScreen() {
        LinearLayout col = column();
        heroHolder = new FrameLayout(this);
        fillHero(heroHolder);
        col.addView(heroHolder, new LinearLayout.LayoutParams(-1, heroH()));
        List<Item> cont = continueItems(), saved = fromList(Lists.saved(this)), dl = downloadItems(true);
        if (!cont.isEmpty()) col.addView(row("Continue watching", cont));
        if (!dl.isEmpty()) col.addView(row("Downloaded", dl));
        if (!saved.isEmpty()) col.addView(row("My List", saved));
        newBox = column();
        col.addView(newBox);
        showNew();
        loadNew();
        remoteBox = column();
        for (int i = 0; i < rowTitles.size(); i++) remoteBox.addView(deptRow(i));
        col.addView(remoteBox);
        loadDepartments();
        return scroll(col);
    }

    private boolean heroIsPlaceholder;

    private void fillHero(FrameLayout h) {
        h.removeAllViews();
        Item it = null;
        String tag = "FEATURED";
        List<Item> cont = continueItems();
        if (!cont.isEmpty()) { it = cont.get(0); tag = "CONTINUE WATCHING"; }
        else {
            for (Item s : fromList(Lists.saved(this))) if (s.kind.equals("EVENT")) { it = s; tag = "FROM YOUR LIST"; break; }
            if (it == null && !newItems.isEmpty()) { it = newItems.get(0); tag = "NEW IN YOUR COURSES"; }
        }
        heroIsPlaceholder = it == null;
        ImageView img = new ImageView(this);
        img.setScaleType(ImageView.ScaleType.CENTER_CROP);
        h.setBackground(Ui.tile("Hörsaal"));
        if (it != null) Ui.Img.load(img, it.thumb);
        h.addView(img, new FrameLayout.LayoutParams(-1, -1));
        View fade = new View(this);
        fade.setBackground(Ui.fade(0x990D1520, 0x000D1520, 0xFF0D1520));
        h.addView(fade, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout info = column();
        info.setPadding(dp(16), 0, dp(16), dp(12));
        info.addView(Ui.tv(this, it == null ? "ETH LECTURES" : tag, 11, Ui.ACCENT2, true));
        TextView t = Ui.tv(this, it == null ? "Watch ETH Zürich lectures" : it.title, 26, Ui.WHITE, true);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(t);
        TextView s = Ui.tv(this, it == null ? "Stream or download for offline" : it.sub, 13, 0xCCFFFFFF, false);
        s.setSingleLine();
        s.setEllipsize(TextUtils.TruncateAt.END);
        info.addView(s);
        LinearLayout btns = new LinearLayout(this);
        btns.setPadding(0, dp(12), 0, 0);
        if (it != null) {
            final Item hero = it;
            boolean resume = hero.pos > 0;
            LinearLayout play = Ui.button(this, resume ? "Resume" : "Play", R.drawable.ic_play, true);
            play.setOnClickListener(v -> { queue = new ArrayList<>(); play(hero); });
            boolean saved = Lists.isSaved(this, hero.id);
            LinearLayout list = Ui.button(this, "My List", saved ? R.drawable.ic_check : R.drawable.ic_add, false);
            list.setOnClickListener(v -> {
                boolean now = Lists.toggleSaved(this, toJson(hero));
                Ui.setButton(list, "My List", now ? R.drawable.ic_check : R.drawable.ic_add);
            });
            btns.addView(play);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(dp(10), 0, 0, 0);
            btns.addView(list, lp);
        } else {
            LinearLayout go = Ui.button(this, "Search", R.drawable.ic_search, true);
            go.setOnClickListener(v -> selectTab(1));
            btns.addView(go);
        }
        info.addView(btns);
        h.addView(info, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
    }

    private View deptRow(int i) {
        String code = rowCodes.get(i), name = rowTitles.get(i);
        return row(name, rowItems.get(i), () -> push(() -> departmentScreen(code, name)));
    }

    private static final String SERIES_Q = "series{id title thumbnailStack{thumbnails{url}}}";

    private String stackThumb(JSONObject o) {
        JSONObject ts = o == null ? null : o.optJSONObject("thumbnailStack");
        JSONArray a = ts == null ? null : ts.optJSONArray("thumbnails");
        return a != null && a.length() > 0 ? a.optJSONObject(0).optString("url", null) : null;
    }

    private List<Item> courses(JSONObject realm, String code) {
        List<Item> l = new ArrayList<>();
        JSONArray ch = realm == null ? null : realm.optJSONArray("children");
        if (ch == null) return l;
        for (int i = 0; i < ch.length(); i++) {
            JSONArray bl = ch.optJSONObject(i).optJSONArray("blocks");
            if (bl == null) continue;
            for (int j = 0; j < bl.length(); j++) {
                JSONObject sr = bl.optJSONObject(j).optJSONObject("series");
                if (sr == null) continue;
                Item it = new Item();
                it.kind = "SERIES";
                it.id = sr.optString("id");
                it.title = sr.optString("title");
                it.group = code;
                it.sub = "Course";
                it.thumb = stackThumb(sr);
                l.add(it);
                break;
            }
        }
        l.sort((a, b) -> a.title.compareToIgnoreCase(b.title));
        return l;
    }

    // One row per department: courses of the current semester (previous one if empty).
    private void loadDepartments() {
        if (loading || !rowTitles.isEmpty() && today().equals(rowDay)) return;
        loading = true;
        java.time.LocalDate d = java.time.LocalDate.now();
        int y = d.getYear(), m = d.getMonthValue();
        String s1, s2;
        if (m >= 9) { s1 = y + "/autumn"; s2 = y + "/spring"; }
        else if (m == 1) { s1 = (y - 1) + "/autumn"; s2 = (y - 1) + "/spring"; }
        else { s1 = y + "/spring"; s2 = (y - 1) + "/autumn"; }
        String body = "{children{name blocks{... on SeriesBlock{" + SERIES_Q + "}}}} ";
        StringBuilder q = new StringBuilder("{");
        for (int i = 0; i < DEPTS.length; i++) {
            String path = "/lectures/" + DEPTS[i][0].toLowerCase() + "/";
            q.append("c").append(i).append(":realmByPath(path:\"").append(path).append(s1).append("\")").append(body);
            q.append("p").append(i).append(":realmByPath(path:\"").append(path).append(s2).append("\")").append(body);
        }
        q.append("}");
        io.execute(() -> {
            try {
                JSONObject data = Api.gql(q.toString(), new JSONObject());
                List<String> names = new ArrayList<>(), codes = new ArrayList<>();
                List<List<Item>> rows = new ArrayList<>();
                for (int i = 0; i < DEPTS.length; i++) {
                    List<Item> l = courses(data.optJSONObject("c" + i), DEPTS[i][0]);
                    if (l.isEmpty()) l = courses(data.optJSONObject("p" + i), DEPTS[i][0]);
                    if (l.isEmpty()) continue;
                    names.add(DEPTS[i][1]);
                    codes.add(DEPTS[i][0]);
                    rows.add(l);
                }
                if (!rows.isEmpty()) ui.post(() -> {
                    rowTitles.clear(); rowItems.clear(); rowCodes.clear();
                    rowTitles.addAll(names); rowItems.addAll(rows); rowCodes.addAll(codes);
                    rowDay = today();
                    if (remoteBox == null) return;
                    remoteBox.removeAllViews();
                    for (int i = 0; i < rowTitles.size(); i++) remoteBox.addView(deptRow(i));
                });
            } catch (Exception ignored) {}
            ui.post(() -> loading = false);
        });
    }

    private void showNew() {
        if (newBox == null) return;
        newBox.removeAllViews();
        if (!newItems.isEmpty()) newBox.addView(row("New in your courses", newItems));
        if (heroIsPlaceholder && heroHolder != null && heroHolder.isAttachedToWindow()) fillHero(heroHolder);
    }

    // Lectures from the last 30 days in courses saved to My List. Empty if there are none.
    private void loadNew() {
        List<Item> series = new ArrayList<>();
        for (Item s : fromList(Lists.saved(this))) if (s.kind.equals("SERIES")) series.add(s);
        StringBuilder k = new StringBuilder(today()); // new lectures appear the next day at the latest
        for (Item s : series) k.append(s.id).append(',');
        String key = k.toString();
        if (key.equals(newKey) || newLoading) return;
        newLoading = true;
        io.execute(() -> {
            List<Item> out = new ArrayList<>();
            String since = java.time.Instant.now().minus(30, java.time.temporal.ChronoUnit.DAYS).toString();
            int[] loaded = {0};
            Map<String, List<String>> ids = new HashMap<>();
            Set<String> blocked = new HashSet<>();
            for (Item s : series) {
                try {
                    JSONArray a = Api.seriesEvents(s.id);
                    loaded[0]++;
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        if (!o.getString("__typename").equals("AuthorizedEvent")) { blocked.add(s.id); continue; }
                        ids.computeIfAbsent(s.id, x -> new ArrayList<>()).add(o.getString("id"));
                        if (o.optString("created").compareTo(since) < 0) continue;
                        Item e = new Item();
                        e.kind = "EVENT";
                        e.id = o.getString("id");
                        e.title = o.optString("title");
                        e.sub = s.title;
                        e.date = o.optString("created");
                        e.thumb = Api.thumb(o).isEmpty() ? null : Api.thumb(o);
                        JSONObject sd = o.optJSONObject("syncedData");
                        e.dur = sd == null ? 0 : (long) sd.optDouble("duration", 0);
                        out.add(e);
                    }
                } catch (Exception ignored) {}
            }
            out.sort((x, y) -> y.date.compareTo(x.date));
            List<Item> top = new ArrayList<>(out.subList(0, Math.min(out.size(), 20)));
            ui.post(() -> { // all requests failed (offline): keep the old row and try again next time
                if (loaded[0] > 0 || series.isEmpty()) { newKey = key; newItems = top; }
                newLoading = false;
                boolean changed = false;
                for (Map.Entry<String, List<String>> c : ids.entrySet())
                    changed |= Lists.course(this, c.getKey(), c.getValue(), blocked.contains(c.getKey()));
                if (changed && tab == 0 && stack.size() == 1) refresh(); // Home's course bars are already drawn
                else showNew();
            });
        });
    }

    // ---- Browse by department > semester > course

    View deptGrid() {
        LinearLayout box = column();
        box.addView(sectionTitle("Browse by department"));
        int cols = Math.max(2, getResources().getConfiguration().screenWidthDp / 170);
        int w = (getResources().getDisplayMetrics().widthPixels - dp(12) * 2 - dp(8) * cols) / cols;
        LinearLayout grid = column();
        grid.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout line = null;
        for (int i = 0; i < DEPTS.length; i++) {
            if (i % cols == 0) { line = new LinearLayout(this); grid.addView(line); }
            String code = DEPTS[i][0], name = DEPTS[i][1];
            FrameLayout tile = new FrameLayout(this);
            tile.setBackground(Ui.tile(code));
            Ui.round(tile, 8);
            LinearLayout in = column();
            in.setPadding(dp(12), dp(10), dp(12), dp(10));
            in.addView(Ui.tv(this, code, 18, Ui.WHITE, true));
            TextView n = Ui.tv(this, name, 11, 0xCCFFFFFF, false);
            n.setMaxLines(2);
            n.setEllipsize(TextUtils.TruncateAt.END);
            in.addView(n);
            tile.addView(in, new FrameLayout.LayoutParams(-1, -1));
            Ui.ripple(tile);
            tile.setOnClickListener(v -> push(() -> departmentScreen(code, name)));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, dp(84));
            lp.setMargins(dp(4), dp(4), dp(4), dp(4));
            line.addView(tile, lp);
        }
        box.addView(grid);
        return box;
    }

    private View navRow(String title, Runnable go) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(16), dp(16), dp(12), dp(16));
        r.addView(Ui.tv(this, title, 16, Ui.WHITE, true), new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(Ui.icon(this, R.drawable.ic_chevron, 24, Ui.MUTED));
        r.setOnClickListener(v -> go.run());
        Ui.ripple(r);
        return r;
    }

    private View departmentScreen(String code, String name) {
        LinearLayout col = column();
        col.addView(backBar(name));
        LinearLayout box = column();
        TextView ld = Ui.tv(this, "Loading semesters…", 14, Ui.MUTED, false);
        ld.setPadding(dp(16), dp(16), 0, 0);
        box.addView(ld);
        col.addView(box);
        io.execute(() -> {
            try {
                JSONObject r = Api.gql("query($p:String!){realmByPath(path:$p){children{name path children{name path}}}}",
                    new JSONObject().put("p", "/lectures/" + code.toLowerCase())).optJSONObject("realmByPath");
                List<String[]> sems = new ArrayList<>(); // {label, path, sort key}
                JSONArray years = r == null ? new JSONArray() : r.getJSONArray("children");
                for (int i = 0; i < years.length(); i++) {
                    JSONObject y = years.getJSONObject(i);
                    if (!y.optString("name").matches("\\d{4}")) continue; // skips "Materials"
                    JSONArray ss = y.optJSONArray("children");
                    for (int j = 0; ss != null && j < ss.length(); j++) {
                        JSONObject sm = ss.getJSONObject(j);
                        int key = Integer.parseInt(y.getString("name")) * 2 + (sm.optString("name").equalsIgnoreCase("Autumn") ? 1 : 0);
                        sems.add(new String[]{sm.optString("name") + " " + y.getString("name"), sm.getString("path"), String.valueOf(key)});
                    }
                }
                sems.sort((a, b) -> Integer.parseInt(b[2]) - Integer.parseInt(a[2]));
                ui.post(() -> {
                    if (!box.isAttachedToWindow()) return;
                    box.removeAllViews();
                    if (sems.isEmpty()) box.addView(empty("No semesters", "This department has no lectures yet."));
                    for (String[] sm : sems) box.addView(navRow(sm[0], () -> push(() -> semesterScreen(code, sm[0], sm[1]))));
                });
            } catch (Exception e) { ui.post(() -> ld.setText("Could not load: " + e.getMessage())); }
        });
        return scroll(col);
    }

    private View semesterScreen(String code, String label, String path) {
        LinearLayout col = column();
        col.addView(backBar(code + " · " + label));
        LinearLayout box = column();
        TextView ld = Ui.tv(this, "Loading courses…", 14, Ui.MUTED, false);
        ld.setPadding(dp(16), dp(16), 0, 0);
        box.addView(ld);
        col.addView(box);
        io.execute(() -> {
            try {
                JSONObject r = Api.gql("query($p:String!){realmByPath(path:$p){children{name blocks{... on SeriesBlock{" + SERIES_Q + "}}}}}",
                    new JSONObject().put("p", path)).optJSONObject("realmByPath");
                List<Item> l = courses(r, code);
                ui.post(() -> {
                    if (!box.isAttachedToWindow()) return;
                    box.removeAllViews();
                    if (l.isEmpty()) box.addView(empty("No courses", "Nothing published for this semester."));
                    for (int i = 0; i < l.size(); i++) box.addView(listRow(l.get(i), null, i));
                });
            } catch (Exception e) { ui.post(() -> ld.setText("Could not load: " + e.getMessage())); }
        });
        return scroll(col);
    }

    // ---- Downloads

    // ---- My List / playlists

    private View libraryScreen() {
        LinearLayout col = column();
        TextView h = Ui.tv(this, "My List", 26, Ui.WHITE, true);
        h.setPadding(dp(16), dp(8), dp(16), 0);
        col.addView(h);
        List<Item> saved = fromList(Lists.saved(this));
        if (saved.isEmpty()) col.addView(empty("Nothing saved yet", "Long-press a lecture or course to add it to your list."));
        else {
            // Grid wraps by screen width so it also works on tablets.
            int cols = Math.max(2, getResources().getConfiguration().screenWidthDp / 180);
            int w = (getResources().getDisplayMetrics().widthPixels - dp(16) * 2 - dp(8) * cols) / cols;
            LinearLayout line = null;
            LinearLayout grid = column();
            grid.setPadding(dp(12), dp(8), dp(12), 0);
            for (int i = 0; i < saved.size(); i++) {
                if (i % cols == 0) { line = new LinearLayout(this); grid.addView(line); }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(w, -2);
                lp.setMargins(dp(4), dp(4), dp(4), dp(8));
                line.addView(card(saved.get(i), w), lp);
            }
            col.addView(grid);
        }
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(sectionTitle("Playlists"), new LinearLayout.LayoutParams(0, -2, 1));
        ImageView add = Ui.iconBtn(this, R.drawable.ic_add, Ui.WHITE);
        add.setOnClickListener(v -> askName("New playlist", "", n -> { Lists.put(this, "playlists", plWith(n)); render(); }));
        head.addView(add);
        col.addView(head);
        List<String> names = Lists.playlistNames(this);
        if (names.isEmpty()) col.addView(Ui.tv(this, "  No playlists. Tap + to create one.", 13, Ui.MUTED, false));
        for (String n : names) {
            Item p = new Item();
            p.kind = "PLAYLIST";
            p.id = p.title = n;
            p.sub = Lists.playlist(this, n).size() + " items";
            col.addView(listRow(p, null, 0));
        }
        return scroll(col);
    }

    private JSONObject plWith(String n) {
        JSONObject o = Lists.obj(this, "playlists");
        if (!o.has(n)) try { o.put(n, new JSONArray()); } catch (JSONException ignored) {}
        return o;
    }

    private View collectionScreen(String name) {
        LinearLayout col = column();
        col.addView(backBar(name));
        List<Item> l = fromList(Lists.playlist(this, name));
        if (l.isEmpty()) col.addView(empty("Empty playlist", "Long-press a lecture and choose \"Add to playlist\"."));
        else {
            LinearLayout play = Ui.button(this, "Play all", R.drawable.ic_play, true);
            play.setOnClickListener(v -> open(l.get(0), l, 0));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(dp(16), dp(4), 0, dp(8));
            col.addView(play, lp);
        }
        for (int i = 0; i < l.size(); i++) {
            Item it = l.get(i);
            View r = listRow(it, l, i);
            r.setOnLongClickListener(v -> { longPress(it, name); return true; });
            col.addView(r);
        }
        return scroll(col);
    }

    // Android refuses to start downloads from a background job, so this runs when the app is opened.
    void autoSetup() {
        syncedDay = today();
        if (Lists.flag(this, "auto")) io.execute(() -> AutoSync.run(this));
    }

    private static String today() { return java.time.LocalDate.now().toString(); }

    // ---- actions

    // ctx: list the item was tapped in; later EVENTs in it are queued so the next lecture auto-plays.
    void open(Item it, List<Item> ctx, int pos) {
        switch (it.kind) {
            case "SERIES": push(() -> SeriesScreen.build(this, it)); break;
            case "PLAYLIST": push(() -> collectionScreen(it.id)); break;
            default:
                queue = new ArrayList<>();
                if (ctx != null) for (int j = pos + 1; j < ctx.size(); j++) if (ctx.get(j).kind.equals("EVENT")) queue.add(ctx.get(j));
                play(it);
        }
    }

    private Intent base(String id, String title, String series, String thumb) {
        return new Intent(this, PlayerActivity.class).putExtra("id", id).putExtra("title", title)
            .putExtra("series", series).putExtra("thumb", thumb).putExtra("hasNext", !queue.isEmpty());
    }

    // Downloaded copy if there is one (works offline), else stream.
    private void play(Item it) {
        String k = Store.readyKey(this, it.id);
        if (k != null) {
            JSONObject m = Store.meta(this, k);
            startActivityForResult(base(it.id, m.optString("title"), m.optString("series"), m.optString("thumb"))
                .putExtra("path", new File(Store.dir(this), k + ".mp4").getPath()), 1);
            return;
        }
        io.execute(() -> {
            try {
                JSONObject ev = Api.event(it.id);
                List<JSONObject> ts = Dl.tracks(ev);
                if (ts == null) {
                    denied(ev, () -> play(it));
                    return;
                }
                if (ts.isEmpty()) { toast("No playable mp4 track."); return; }
                String series = ev.optJSONObject("series") == null ? "" : ev.getJSONObject("series").optString("title");
                Intent i = base(it.id, ev.optString("title"), series, Api.thumb(ev))
                    .putExtra("tracks", new JSONArray(ts).toString()).putExtra("idx", ts.indexOf(Dl.pick(this, ts)));
                ui.post(() -> startActivityForResult(i, 1));
            } catch (Exception e) { toast("Cannot load video: " + e.getMessage()); }
        });
    }

    // No tracks: ask for the lecture's own password, else point to the ETH sign-in.
    void denied(JSONObject ev, Runnable retry) {
        ui.post(() -> {
            if (!Api.needsPassword(ev)) {
                toast("Not allowed. Sign in with your ETH account.");
                if (user == null) startActivity(new Intent(this, LoginActivity.class));
                return;
            }
            EditText name = new EditText(this), pw = new EditText(this);
            name.setHint("User name");
            name.setSingleLine();
            pw.setHint("Password");
            pw.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
            LinearLayout box = column();
            box.setPadding(dp(20), dp(8), dp(20), 0);
            box.addView(name);
            box.addView(pw);
            AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle("Lecture password")
                .setMessage(Api.lectureLogin == null ? "Enter the user name and password from your lecturer."
                    : "The last user name and password did not work here.")
                .setView(box).setNegativeButton("Cancel", null)
                .setPositiveButton("OK", (d, w) -> {
                    Api.lectureLogin = new String[]{name.getText().toString().trim(), pw.getText().toString()};
                    retry.run();
                });
            if (user == null) b.setNeutralButton("ETH sign-in", (d, w) -> startActivity(new Intent(this, LoginActivity.class)));
            b.show();
        });
    }

    // Download button on a thumbnail.
    void resumeAllUi() {
        io.execute(() -> offer(Dl.resumeAll(this, true), "Resuming downloads", this::resumeAllUi));
    }

    // Shows the result of starting a download. If Wi-Fi only blocked it, asks whether to use mobile data anyway.
    void offer(String r, String ok, Runnable retry) {
        if (r == null) toast(ok);
        else if (r.startsWith("Wi-Fi only")) ui.post(() -> new AlertDialog.Builder(this)
            .setTitle("Wi-Fi only is on")
            .setMessage("You are not on Wi-Fi. Download over mobile data anyway until you close the app? Roaming charges may apply.")
            .setPositiveButton("Download anyway", (d, w) -> { Dl.allowMobile = true; retry.run(); })
            .setNegativeButton("Cancel", null).show());
        else toast(r);
    }

    private void thumbDl(Item it) {
        String st = states.get(it.id);
        if ("✓".equals(st)) { toast("Already downloaded"); return; }
        if (st != null && !st.equals("⏸")) { toast("Downloading…"); return; }
        io.execute(() -> {
            try {
                if (st != null) { // paused partial: resume it
                    for (JSONObject m : Store.list(this))
                        if (it.id.equals(m.optString("event"))) { offer(Dl.startMeta(this, m), "Resuming download", () -> thumbDl(it)); return; }
                }
                JSONObject ev = Api.event(it.id);
                List<JSONObject> ts = Dl.tracks(ev);
                if (ts == null) { denied(ev, () -> thumbDl(it)); return; }
                if (ts.isEmpty()) { toast("No downloadable mp4 track."); return; }
                String series = ev.optJSONObject("series") == null ? "" : ev.getJSONObject("series").optString("title");
                String r = Dl.start(this, it.id, ev.optString("title"), series,
                    Api.thumb(ev), Dl.pick(this, ts));
                offer(r, "Download started", () -> thumbDl(it));
            } catch (Exception e) { toast("Failed: " + e.getMessage()); }
        });
    }

    private void longPress(Item it, String collection) {
        if (it.kind.equals("PLAYLIST")) {
            new AlertDialog.Builder(this).setTitle(it.title).setItems(new String[]{"Rename", "Delete"}, (d, w) -> {
                if (w == 0) askName("Rename playlist", it.title, n -> {
                    if (!Lists.renamePlaylist(this, it.title, n)) toast("A playlist with this name already exists");
                    refresh();
                });
                else { Lists.deletePlaylist(this, it.title); refresh(); }
            }).show();
            return;
        }
        boolean saved = Lists.isSaved(this, it.id);
        List<String> o = new ArrayList<>();
        o.add(saved ? "Remove from My List" : "Add to My List");
        o.add("Add to playlist…");
        if (collection != null) o.add("Remove from this playlist");
        if (states.containsKey(it.id)) o.add("Delete download");
        if (Lists.pos(this, it.id) > 0) o.add("Remove from Continue watching");
        new AlertDialog.Builder(this).setTitle(it.title).setItems(o.toArray(new String[0]), (d, w) -> {
            String c = o.get(w);
            if (c.endsWith("My List")) { toast(Lists.toggleSaved(this, toJson(it)) ? "Added to My List" : "Removed"); }
            else if (c.startsWith("Add to playlist")) { addToPlaylist(it); return; }
            else if (c.endsWith("playlist")) Lists.removeFrom(this, collection, it.id);
            else if (c.equals("Delete download")) { for (JSONObject m : Store.list(this)) if (it.id.equals(m.optString("event"))) Store.delete(this, m.optString("key")); }
            else { Lists.recentRemove(this, it.id); Lists.forgetUnfinished(this, it.id); }
            refresh();
        }).show();
    }

    private void addToPlaylist(Item it) {
        List<String> n = Lists.playlistNames(this);
        n.add("New playlist…");
        new AlertDialog.Builder(this).setTitle("Add to playlist").setItems(n.toArray(new String[0]), (d, w) -> {
            if (w < n.size() - 1) { Lists.addTo(this, n.get(w), toJson(it)); toast("Added"); }
            else askName("New playlist", "", name -> { Lists.addTo(this, name, toJson(it)); toast("Added"); });
        }).show();
    }

    private void askName(String title, String init, java.util.function.Consumer<String> ok) {
        EditText e = new EditText(this);
        e.setText(init);
        new AlertDialog.Builder(this).setTitle(title).setView(e).setPositiveButton("OK", (d, w) -> {
            String s = e.getText().toString().trim();
            if (!s.isEmpty()) ok.accept(s);
        }).setNegativeButton("Cancel", null).show();
    }
}
