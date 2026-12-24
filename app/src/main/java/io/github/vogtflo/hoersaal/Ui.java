package io.github.vogtflo.hoersaal;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.*;
import android.widget.*;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

// Theme (ETH blue on dark) and small view helpers.
class Ui {
    static final int BG = 0xFF0D1520, SURF = 0xFF16202F, SURF2 = 0xFF22304A, MUTED = 0xFF9AA7B8,
        ACCENT = 0xFF215CAF, ACCENT2 = 0xFF5B9BF0, WHITE = 0xFFFFFFFF;
    // ETH corporate colors, used for course tiles without a picture.
    static final int[] PALETTE = {0xFF1F407A, 0xFF215CAF, 0xFF007894, 0xFF627313, 0xFF8E6713, 0xFFB7352D, 0xFFA7117A, 0xFF6F6F6F};

    static String count(int n, String word) { return n + " " + word + (n == 1 ? "" : "s"); }

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static TextView tv(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    static ImageView icon(Context c, int res, int sizeDp, int tint) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(tint);
        v.setLayoutParams(new ViewGroup.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        return v;
    }

    // Square touch target with a centered icon.
    static ImageView iconBtn(Context c, int res, int tint) {
        ImageView v = new ImageView(c);
        v.setImageResource(res);
        v.setColorFilter(tint);
        v.setPadding(dp(c, 10), dp(c, 10), dp(c, 10), dp(c, 10));
        v.setLayoutParams(new ViewGroup.LayoutParams(dp(c, 44), dp(c, 44)));
        ripple(v);
        return v;
    }

    static void ripple(View v) {
        v.setForeground(new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, new ColorDrawable(WHITE)));
    }

    static void round(View v, int rDp) {
        float r = dp(v.getContext(), rDp);
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View x, Outline o) { o.setRoundRect(0, 0, x.getWidth(), x.getHeight(), r); }
        });
        v.setClipToOutline(true);
    }

    static GradientDrawable rect(Context c, int color, int rDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(c, rDp));
        return g;
    }

    static GradientDrawable circle(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    static Drawable tile(String key) { return new Art(key); }

    // Deterministic artwork per key: ETH-colored gradient plus one of five patterns.
    static class Art extends Drawable {
        private final int c1, c2, kind;
        private final float a, b, c;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Art(String key) {
            java.util.Random r = new java.util.Random(key.hashCode());
            int i = r.nextInt(PALETTE.length), j;
            do { j = r.nextInt(PALETTE.length); } while (j == i);
            c1 = PALETTE[i];
            c2 = PALETTE[j];
            kind = r.nextInt(5);
            a = r.nextFloat();
            b = r.nextFloat();
            c = r.nextFloat();
        }

        @Override public void draw(Canvas cv) {
            Rect r = getBounds();
            float w = r.width(), h = r.height();
            cv.save();
            cv.clipRect(r);
            cv.translate(r.left, r.top);
            p.setStyle(Paint.Style.FILL);
            p.setShader(new LinearGradient(0, 0, w, h, c1, darker(c2), Shader.TileMode.CLAMP));
            cv.drawRect(0, 0, w, h, p);
            p.setShader(null);
            p.setColor(0xFFFFFFFF);
            switch (kind) {
                case 0: // rings
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(h * 0.04f);
                    p.setAlpha(46);
                    for (int i = 1; i <= 6; i++) cv.drawCircle(w * a, h * b, i * h * 0.26f, p);
                    break;
                case 1: // diagonal stripes
                    p.setStyle(Paint.Style.STROKE);
                    float gap = h * (0.18f + 0.12f * c);
                    p.setStrokeWidth(gap * 0.4f);
                    p.setAlpha(34);
                    for (float x = -h; x < w + h; x += gap) cv.drawLine(x, h, x + h, 0, p);
                    break;
                case 2: // dot grid
                    p.setAlpha(46);
                    float s = h * 0.2f;
                    for (float y = s * a; y < h; y += s) for (float x = s * b; x < w; x += s) cv.drawCircle(x, y, h * 0.045f, p);
                    break;
                case 3: // soft blobs
                    p.setAlpha(36);
                    cv.drawCircle(w * a, h * 0.2f, h * (0.5f + 0.3f * b), p);
                    p.setAlpha(26);
                    cv.drawCircle(w * (1 - a), h * 0.9f, h * (0.4f + 0.4f * c), p);
                    cv.drawCircle(w * 0.5f, h * b, h * 0.25f, p);
                    break;
                default: // waves
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(h * 0.035f);
                    p.setAlpha(50);
                    for (int k = 0; k < 5; k++) {
                        Path path = new Path();
                        for (float x = 0; x <= w; x += w / 40) {
                            float y = h * (0.2f + 0.16f * k) + h * 0.1f * (float) Math.sin(x / w * 6.28f * (1 + c) + a * 6.28f + k);
                            if (x == 0) path.moveTo(x, y); else path.lineTo(x, y);
                        }
                        cv.drawPath(path, p);
                    }
            }
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x40000000); // same dimming as photo thumbnails
            cv.drawRect(0, 0, w, h, p);
            cv.restore();
        }

        private static int darker(int c) { return Color.rgb((int) (Color.red(c) * .55), (int) (Color.green(c) * .55), (int) (Color.blue(c) * .55)); }
        @Override public void setAlpha(int x) {}
        @Override public void setColorFilter(ColorFilter f) {}
        @Override public int getOpacity() { return PixelFormat.OPAQUE; }
    }

    static GradientDrawable fade(int... colors) { return new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors); }

    // Netflix-style button: white (primary) or translucent (secondary). Children: icon, label.
    static LinearLayout button(Context c, String text, int icon, boolean primary) {
        LinearLayout b = new LinearLayout(c);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 16), dp(c, 9), dp(c, 18), dp(c, 9));
        int fg = primary ? BG : WHITE;
        b.setBackground(rect(c, primary ? WHITE : 0xDD22304A, 6));
        b.addView(icon(c, icon, 22, fg));
        TextView t = tv(c, text, 15, fg, true);
        t.setPadding(dp(c, 6), 0, 0, 0);
        b.addView(t);
        ripple(b);
        return b;
    }

    static void setButton(LinearLayout b, String text, int icon) {
        ((ImageView) b.getChildAt(0)).setImageResource(icon);
        ((TextView) b.getChildAt(1)).setText(text);
    }

    // Thin progress bar.
    static class Bar extends View {
        private final Paint track = new Paint(), fill = new Paint();
        private float f;

        Bar(Context c) {
            super(c);
            track.setColor(0x66FFFFFF);
            fill.setColor(ACCENT2);
        }

        void set(float f) { this.f = Math.max(0, Math.min(1, f)); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            c.drawRect(0, 0, getWidth(), getHeight(), track);
            c.drawRect(0, 0, getWidth() * f, getHeight(), fill);
        }
    }

    // Download state circle: null = download icon, "✓" done, "⏸" paused, "…" queued (spinner), "NN%" progress.
    static class Badge extends FrameLayout {
        private final ImageView ic;
        private final TextView pct;
        private final ProgressBar spin;
        private final int px;

        Badge(Context c, int sizeDp) {
            super(c);
            px = dp(c, sizeDp);
            setBackground(circle(0xB0000000));
            int in = dp(c, sizeDp * 5 / 9);
            ic = icon(c, R.drawable.ic_download, sizeDp * 5 / 9, WHITE);
            pct = tv(c, "", 9, WHITE, true);
            pct.setGravity(Gravity.CENTER);
            pct.setIncludeFontPadding(false); // else the text sits low in the circle
            pct.setPadding(0, 0, 0, 0);
            spin = new ProgressBar(c);
            spin.setIndeterminateTintList(ColorStateList.valueOf(WHITE));
            addView(ic, new LayoutParams(in, in, Gravity.CENTER));
            addView(spin, new LayoutParams(in, in, Gravity.CENTER));
            addView(pct, new LayoutParams(-1, -1));
            set(null);
        }

        // Always an exact square, so children (centered) never depend on the parent's layout params.
        @Override protected void onMeasure(int w, int h) {
            int s = MeasureSpec.makeMeasureSpec(px, MeasureSpec.EXACTLY);
            super.onMeasure(s, s);
        }

        void set(String st) {
            boolean queued = "…".equals(st);
            boolean text = st != null && !queued && !st.equals("✓") && !st.equals("⏸");
            spin.setVisibility(queued ? VISIBLE : GONE);
            pct.setVisibility(text ? VISIBLE : GONE);
            ic.setVisibility(text || queued ? GONE : VISIBLE);
            if (text) pct.setText(st);
            else if (st == null) { ic.setImageResource(R.drawable.ic_download); ic.setColorFilter(WHITE); }
            else if ("✓".equals(st)) { ic.setImageResource(R.drawable.ic_check); ic.setColorFilter(ACCENT2); }
            else if ("⏸".equals(st)) { ic.setImageResource(R.drawable.ic_pause); ic.setColorFilter(WHITE); }
        }
    }

    // Image loader: memory cache, disk cache (survives restarts), downsampled decoding, shared downloads
    // for the same URL, and tasks for screens that are already gone are dropped.
    static class Img {
        private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>((int) (Runtime.getRuntime().maxMemory() / 8)) {
            @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
        };
        private static final ExecutorService EX = Executors.newFixedThreadPool(8);
        private static final Handler UI = new Handler(Looper.getMainLooper());
        private static final Map<String, List<ImageView>> WAIT = new ConcurrentHashMap<>(); // url -> views waiting for it

        // Drops cached files older than 30 days; called once at app start.
        static void trim(File cacheDir) {
            File[] fs = new File(cacheDir, "img").listFiles();
            if (fs != null) for (File f : fs) if (f.lastModified() < System.currentTimeMillis() - 30L * 86400000) f.delete();
        }

        static void load(ImageView v, String src) {
            v.setTag(src);
            v.setColorFilter(0x66000000); // 40% black over every thumbnail keeps white text readable
            v.setImageDrawable(null);
            if (src == null || src.isEmpty()) return;
            Bitmap hit = CACHE.get(src);
            if (hit != null) { v.setImageBitmap(hit); return; }
            List<ImageView> fresh = new CopyOnWriteArrayList<>();
            fresh.add(v);
            List<ImageView> running = WAIT.putIfAbsent(src, fresh);
            if (running != null) { running.add(v); return; } // already loading: just wait for it
            File dir = new File(v.getContext().getCacheDir(), "img");
            long t0 = System.currentTimeMillis();
            EX.execute(() -> {
                if (System.currentTimeMillis() - t0 > 300) { // queued a while: is anyone still showing it?
                    boolean wanted = false;
                    for (ImageView x : WAIT.get(src)) if (x.isAttachedToWindow() && src.equals(x.getTag())) wanted = true;
                    if (!wanted) {
                        UI.post(() -> { // on the UI thread, so no view can join while the entry goes away
                            List<ImageView> ws = WAIT.remove(src);
                            if (ws != null) for (ImageView x : ws) if (x.isAttachedToWindow() && src.equals(x.getTag())) load(x, src);
                        });
                        return;
                    }
                }
                Bitmap b = null;
                try { b = fetch(src, dir); } catch (Exception ignored) {}
                Bitmap done = b;
                UI.post(() -> {
                    List<ImageView> ws = WAIT.remove(src);
                    if (done == null || ws == null) return;
                    CACHE.put(src, done);
                    for (ImageView x : ws) if (src.equals(x.getTag())) {
                        x.setImageBitmap(done);
                        x.setAlpha(0f);
                        x.animate().alpha(1f).setDuration(120).start();
                    }
                });
            });
        }

        private static String sha(String s) throws Exception {
            StringBuilder h = new StringBuilder();
            for (byte x : java.security.MessageDigest.getInstance("SHA-1").digest(s.getBytes("UTF-8"))) h.append(String.format("%02x", x));
            return h.toString();
        }

        private static Bitmap fetch(String src, File dir) throws Exception {
            byte[] data;
            File cached = null;
            if (src.startsWith("https://")) {
                cached = new File(dir, sha(src));
                if (cached.exists()) data = java.nio.file.Files.readAllBytes(cached.toPath());
                else {
                    HttpURLConnection c = (HttpURLConnection) new URL(src).openConnection();
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(10000);
                    try (java.io.InputStream in = c.getInputStream()) { data = Api.read(in); }
                    dir.mkdirs();
                    File tmp = new File(dir, cached.getName() + ".tmp");
                    java.nio.file.Files.write(tmp.toPath(), data);
                    tmp.renameTo(cached);
                }
            } else data = java.nio.file.Files.readAllBytes(new File(src).toPath());
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, o);
            int s = 1;
            while (o.outWidth / (s * 2) >= 720) s *= 2; // cards are never wider than ~720 px
            o = new BitmapFactory.Options();
            o.inSampleSize = s;
            Bitmap b = BitmapFactory.decodeByteArray(data, 0, data.length, o);
            if (b == null && cached != null) cached.delete(); // corrupt cache entry
            return b;
        }
    }
}
