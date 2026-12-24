package io.github.vogtflo.hoersaal;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.media.MediaPlayer;
import android.media.PlaybackParams;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.widget.*;
import org.json.*;

// Full-screen player with Netflix-style overlay. Plays a downloaded file ("path") or streams "tracks".
public class PlayerActivity extends Activity {
    private final Handler h = new Handler(Looper.getMainLooper());
    private VideoView vv;
    private MediaPlayer mp;
    private View controls, spin;
    private ImageView playBtn;
    private SeekBar seek;
    private TextView cur, tot, qual;
    private String id, title, series, thumb;
    private JSONArray tracks;
    private int idx, seekTo = -1, si;
    private boolean done, dragging, paused, shown = true;
    private final float[] speeds = {1f, 1.25f, 1.5f, 2f};
    private final Runnable hide = () -> show(false);
    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!dragging && vv.getDuration() > 0) {
                seek.setMax(vv.getDuration());
                seek.setProgress(vv.getCurrentPosition());
                cur.setText(fmt(vv.getCurrentPosition()));
                tot.setText(fmt(vv.getDuration()));
            }
            playBtn.setImageResource(vv.isPlaying() ? R.drawable.ic_pause : R.drawable.ic_play);
            h.postDelayed(this, 500);
        }
    };

    private int dp(float v) { return Ui.dp(this, v); }

    private static String fmt(int ms) {
        int s = ms / 1000;
        return s >= 3600 ? String.format("%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String.format("%d:%02d", s / 60, s % 60);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        if (Build.VERSION.SDK_INT >= 28) getWindow().getAttributes().layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        android.content.Intent in = getIntent();
        id = in.getStringExtra("id");
        title = in.getStringExtra("title");
        series = in.getStringExtra("series");
        thumb = in.getStringExtra("thumb");
        idx = in.getIntExtra("idx", 0);
        try { if (in.getStringExtra("tracks") != null) tracks = new JSONArray(in.getStringExtra("tracks")); }
        catch (JSONException ignored) {}

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        vv = new VideoView(this);
        vv.setKeepScreenOn(true);
        root.addView(vv, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER));
        spin = new ProgressBar(this);
        ((ProgressBar) spin).setIndeterminateTintList(ColorStateList.valueOf(Ui.ACCENT2));
        root.addView(spin, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));

        FrameLayout c = new FrameLayout(this);
        controls = c;
        c.setBackgroundColor(0x88000000);
        root.addView(c, new FrameLayout.LayoutParams(-1, -1));

        // top bar
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(dp(8), dp(8), dp(8), 0);
        ImageView back = Ui.iconBtn(this, R.drawable.ic_back, Ui.WHITE);
        back.setOnClickListener(v -> finish());
        TextView t = Ui.tv(this, title == null ? "" : title, 17, Ui.WHITE, true);
        t.setSingleLine();
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        top.addView(back);
        top.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        if (tracks != null) {
            qual = Ui.tv(this, "", 14, Ui.WHITE, true);
            qual.setPadding(dp(12), dp(8), dp(12), dp(8));
            qual.setOnClickListener(v -> pickTrack());
            ImageView dl = Ui.iconBtn(this, R.drawable.ic_download, Ui.WHITE);
            dl.setOnClickListener(v -> startDl(dl));
            top.addView(qual);
            top.addView(dl);
        }
        c.addView(top, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));

        // center
        LinearLayout mid = new LinearLayout(this);
        mid.setGravity(Gravity.CENTER);
        mid.addView(skipBtn(R.drawable.ic_replay, -10000));
        playBtn = Ui.iconBtn(this, R.drawable.ic_pause, Ui.WHITE);
        playBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        playBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(80), dp(80)));
        playBtn.setOnClickListener(v -> { if (vv.isPlaying()) vv.pause(); else vv.start(); show(true); });
        LinearLayout.LayoutParams mp1 = new LinearLayout.LayoutParams(dp(80), dp(80));
        mp1.setMargins(dp(36), 0, dp(36), 0);
        mid.addView(playBtn, mp1);
        mid.addView(skipBtn(R.drawable.ic_forward, 10000));
        c.addView(mid, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        // bottom: seekbar row, then speed / next
        LinearLayout bot = new LinearLayout(this);
        bot.setOrientation(LinearLayout.VERTICAL);
        bot.setPadding(dp(16), 0, dp(16), dp(10));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        cur = Ui.tv(this, "0:00", 12, Ui.WHITE, false);
        tot = Ui.tv(this, "0:00", 12, Ui.WHITE, false);
        seek = new SeekBar(this);
        seek.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT2));
        seek.setThumbTintList(ColorStateList.valueOf(Ui.ACCENT2));
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar s, int p, boolean user) { if (user) cur.setText(fmt(p)); }
            public void onStartTrackingTouch(SeekBar s) { dragging = true; h.removeCallbacks(hide); }
            public void onStopTrackingTouch(SeekBar s) { dragging = false; vv.seekTo(s.getProgress()); show(true); }
        });
        row.addView(cur);
        row.addView(seek, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(tot);
        LinearLayout opts = new LinearLayout(this);
        opts.setGravity(Gravity.END);
        TextView sp = Ui.tv(this, "Speed 1x", 14, Ui.WHITE, true);
        sp.setPadding(dp(12), dp(8), dp(12), dp(8));
        sp.setOnClickListener(v -> {
            si = (si + 1) % speeds.length;
            sp.setText("Speed " + (speeds[si] == (int) speeds[si] ? String.valueOf((int) speeds[si]) : String.valueOf(speeds[si])) + "x");
            if (mp != null) mp.setPlaybackParams(new PlaybackParams().setSpeed(speeds[si]));
            show(true);
        });
        opts.addView(sp);
        if (in.getBooleanExtra("hasNext", false)) {
            TextView nx = Ui.tv(this, "Next lecture ▶", 14, Ui.WHITE, true);
            nx.setPadding(dp(12), dp(8), dp(12), dp(8));
            nx.setOnClickListener(v -> next());
            opts.addView(nx);
        }
        bot.addView(row);
        bot.addView(opts);
        c.addView(bot, new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM));
        setContentView(root);

        // tap toggles controls, double tap seeks 10 s
        GestureDetector gd = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { show(!shown); return true; }
            @Override public boolean onDoubleTap(MotionEvent e) {
                skip(e.getX() < root.getWidth() / 2f ? -10000 : 10000);
                return true;
            }
        });
        root.setOnTouchListener((v, e) -> { gd.onTouchEvent(e); return true; });

        vv.setOnPreparedListener(m -> {
            mp = m;
            spin.setVisibility(View.GONE);
            int s = Lists.startPos(seekTo, Lists.pos(this, id), Lists.watchedPos(this, id), Lists.watched(this, id));
            seekTo = -1;
            if (s > 0 && s < m.getDuration() - 5000) vv.seekTo(s);
            if (si > 0) m.setPlaybackParams(new PlaybackParams().setSpeed(speeds[si]));
            if (paused) vv.pause(); else vv.start();
            paused = false;
            show(true);
        });
        vv.setOnInfoListener((m, what, extra) -> {
            if (what == MediaPlayer.MEDIA_INFO_BUFFERING_START) spin.setVisibility(View.VISIBLE);
            else if (what == MediaPlayer.MEDIA_INFO_BUFFERING_END || what == MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START)
                spin.setVisibility(View.GONE);
            return true;
        });
        vv.setOnCompletionListener(m -> {
            int d = Math.max(1, vv.getDuration());
            Lists.watch(this, id, d, d);
            Lists.recentRemove(this, id); done = true; setResult(RESULT_OK); finish(); });
        vv.setOnErrorListener((m, w, e) -> {
            spin.setVisibility(View.GONE);
            String local = in.getStringExtra("path");
            if (local != null) {
                java.io.File f = new java.io.File(local);
                long size = Store.meta(this, f.getName().replaceAll("\\.mp4$", "")).optLong("size", -1);
                if (Dl.truncated(f.length(), size)) { // shorter than when it finished: as .part it resumes from its end
                    f.renameTo(new java.io.File(local.replaceAll("\\.mp4$", ".part")));
                    Toast.makeText(this, "File is damaged. It will download again.", Toast.LENGTH_LONG).show();
                    finish();
                } else Toast.makeText(this, "Cannot play video. If it keeps failing, delete the download and get it again.", Toast.LENGTH_LONG).show();
                return true;
            }
            Toast.makeText(this, "Cannot play video", Toast.LENGTH_LONG).show();
            return true;
        });
        if (tracks != null) load(idx, -1);
        else vv.setVideoPath(in.getStringExtra("path"));
        h.post(tick);
    }

    private void startDl(ImageView dl) {
        try {
            String r = Dl.start(this, id, title, series, thumb, tracks.getJSONObject(idx));
            if (r == null) {
                Toast.makeText(this, "Downloading in background", Toast.LENGTH_LONG).show();
                dl.setImageResource(R.drawable.ic_check);
                dl.setColorFilter(Ui.ACCENT2);
                dl.setEnabled(false);
            } else if (r.startsWith("Wi-Fi only")) {
                new AlertDialog.Builder(this).setTitle("Wi-Fi only is on")
                    .setMessage("You are not on Wi-Fi. Download over mobile data anyway until you close the app? Roaming charges may apply.")
                    .setPositiveButton("Download anyway", (d, w) -> { Dl.allowMobile = true; startDl(dl); })
                    .setNegativeButton("Cancel", null).show();
            } else Toast.makeText(this, r, Toast.LENGTH_LONG).show();
        } catch (JSONException ignored) {}
    }

    private View skipBtn(int res, int ms) {
        FrameLayout f = new FrameLayout(this);
        ImageView i = Ui.icon(this, res, 44, Ui.WHITE);
        TextView t = Ui.tv(this, "10", 10, Ui.WHITE, true);
        t.setGravity(Gravity.CENTER);
        f.addView(i, new FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER));
        f.addView(t, new FrameLayout.LayoutParams(-1, -1));
        f.setOnClickListener(v -> skip(ms));
        Ui.ripple(f);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(64), dp(64)));
        return f;
    }

    private void skip(int ms) {
        vv.seekTo(Math.max(0, Math.min(vv.getDuration(), vv.getCurrentPosition() + ms)));
        show(true);
    }

    private void next() {
        saveWatched();
        Lists.recentRemove(this, id);
        done = true;
        setResult(RESULT_OK);
        finish();
    }

    private void show(boolean on) {
        shown = on;
        controls.animate().alpha(on ? 1f : 0f).setDuration(150).start();
        controls.setVisibility(View.VISIBLE);
        controls.setClickable(on);
        h.removeCallbacks(hide);
        if (on && vv.isPlaying()) h.postDelayed(hide, 3500);
        if (!on) setImmersive();
    }

    private void setImmersive() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    @Override public void onWindowFocusChanged(boolean f) {
        super.onWindowFocusChanged(f);
        if (f) setImmersive();
    }

    private void load(int i, int seekMs) {
        try {
            idx = i;
            seekTo = seekMs;
            spin.setVisibility(View.VISIBLE);
            qual.setText(Dl.label(tracks.getJSONObject(i)));
            vv.setVideoURI(Uri.parse(tracks.getJSONObject(i).getString("uri")));
        } catch (JSONException ignored) {}
    }

    private void pickTrack() {
        String[] l = new String[tracks.length()];
        for (int i = 0; i < l.length; i++) l[i] = Dl.label(tracks.optJSONObject(i));
        new AlertDialog.Builder(this).setTitle("Quality").setItems(l, (d, i) -> load(i, vv.getDuration() > 0 ? vv.getCurrentPosition() : seekTo)).show();
    }

    @Override protected void onPause() {
        super.onPause();
        int p = vv.getCurrentPosition(), d = vv.getDuration();
        paused = d > 0 && !vv.isPlaying(); // d <= 0: still loading, so it may start
        if (!done && p > 0 && d > 0) {
            saveWatched();
            Lists.recent(this, id, title, series, thumb, p, d);
        }
    }

    private void saveWatched() {
        int p = vv.getCurrentPosition(), d = vv.getDuration();
        if (p > 0 && d > 0) Lists.watch(this, id, p, d);
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        h.removeCallbacksAndMessages(null);
    }
}
