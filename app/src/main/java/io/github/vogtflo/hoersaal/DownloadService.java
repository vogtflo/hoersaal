package io.github.vogtflo.hoersaal;

import android.app.*;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.IBinder;
import java.io.*;
import java.net.URL;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class DownloadService extends Service {
    // key -> {bytesDone, bytesTotal}; read by the UI. An entry means "queued or running".
    static final Map<String, long[]> PROGRESS = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newSingleThreadExecutor();
    private final AtomicInteger pending = new AtomicInteger(), ok = new AtomicInteger(), bad = new AtomicInteger();
    private volatile String lastTitle = "";
    private volatile int lastId; // newest start command; stopSelfResult ignores a stop when a newer one exists

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
        PROGRESS.clear(); // nothing runs any more, so the UI must show them as paused
    }

    private PendingIntent openApp() {
        return PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class),
            PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
    }

    private Notification progress(String text, String title, int done, int total, int queued) {
        Notification.Builder b = new Notification.Builder(this, "dl").setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(queued > 1 ? "Downloading " + queued + " lectures" : "Downloading lecture")
            .setContentText(text == null ? title : title + " · " + text).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(openApp()).addAction(new Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Stop all",
                PendingIntent.getService(this, 1, new Intent(this, DownloadService.class).setAction("stop"),
                    PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
        if (total > 0) b.setProgress(total, done, false); else b.setProgress(0, 0, true);
        return b.build();
    }

    // One notification when the queue is empty, instead of one per lecture.
    private void summary() {
        int n = ok.getAndSet(0), m = bad.getAndSet(0);
        if (n + m == 0) return;
        String head = n == 1 && m == 0 ? "Download complete" : n + " downloaded";
        String body = n == 1 && m == 0 ? lastTitle : m > 0 ? m + " stopped, open the app to resume" : "All lectures are ready";
        getSystemService(NotificationManager.class).notify(2, new Notification.Builder(this, "result")
            .setSmallIcon(android.R.drawable.stat_sys_download_done).setContentTitle(head).setContentText(body)
            .setAutoCancel(true).setContentIntent(openApp()).build());
    }

    // START_REDELIVER_INTENT: if Android kills the service, the unfinished downloads start again.
    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (i != null && "stop".equals(i.getAction())) { // "Stop all": keep the .part files, mark as stopped
            for (String k : PROGRESS.keySet()) markDead(k);
            pool.shutdownNow();
            stopSelf(id);
            return START_NOT_STICKY;
        }
        lastId = id;
        NotificationManager nm = getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("dl", "Download progress", NotificationManager.IMPORTANCE_LOW));
        nm.deleteNotificationChannel("done");
        nm.createNotificationChannel(new NotificationChannel("result", "Download results", NotificationManager.IMPORTANCE_LOW));
        Notification first = progress(null, "Starting…", 0, 0, 1);
        if (android.os.Build.VERSION.SDK_INT >= 29) startForeground(1, first, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        else startForeground(1, first);
        if (pool.isShutdown()) { stopSelf(id); return START_NOT_STICKY; } // closing after "Stop all": stays paused, resumes later
        if (i == null || i.getStringExtra("key") == null) { if (pending.get() == 0) stopSelf(id); return START_NOT_STICKY; }
        String key = i.getStringExtra("key"), url = i.getStringExtra("url"), thumb = i.getStringExtra("thumb");
        String title = i.getStringExtra("title");
        if (PROGRESS.containsKey(key)) return START_REDELIVER_INTENT; // already queued or running
        pending.incrementAndGet();
        long[] mine = {0, 0};
        PROGRESS.put(key, mine);
        pool.execute(() -> {
            try { run(key, url, thumb, title); }
            catch (InterruptedException ignored) {}
            finally {
                PROGRESS.remove(key, mine); // arrays compare by identity
                if (pending.decrementAndGet() == 0) { summary(); stopSelfResult(lastId); }
            }
        });
        return START_REDELIVER_INTENT;
    }

    private void markDead(String key) {
        if (!new File(Store.dir(this), key + ".json").exists()) return; // deleted meanwhile: do not bring it back
        try { Store.writeMeta(this, key, Store.meta(this, key).put("dead", true)); } catch (Exception ignored) {}
    }

    private void run(String key, String url, String thumb, String title) throws InterruptedException {
        File dir = Store.dir(this), part = new File(dir, key + ".part"), mp4 = new File(dir, key + ".mp4");
        File meta = new File(dir, key + ".json"), jpg = new File(dir, key + ".jpg");
        if (mp4.exists() || !meta.exists()) return; // finished already, or deleted by the user
        if (thumb != null && !thumb.isEmpty() && !jpg.exists()) {
            File tmp = new File(dir, key + ".jpg.tmp");
            try {
                java.net.URLConnection c = new URL(thumb).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(10000);
                try (InputStream in = c.getInputStream()) {
                    java.nio.file.Files.copy(in, tmp.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                tmp.renameTo(jpg);
            } catch (Exception e) { tmp.delete(); }
        }
        for (int attempt = 0; ; attempt++) {
            try {
                fetch(key, part, mp4, meta, url, title);
                try { Store.writeMeta(this, key, Store.meta(this, key).put("size", mp4.length())); } catch (Exception ignored) {}
                ok.incrementAndGet();
                lastTitle = title;
                return;
            } catch (Transfer.Stop e) {
                markDead(key);
                bad.incrementAndGet();
                return;
            } catch (IOException e) {
                if (pool.isShutdown()) return; // stopped by the user
                if (!meta.exists()) { part.delete(); return; } // deleted while downloading
                if (attempt >= 7 || Dl.wifiBlocked(this)) { // give up; the app resumes it on the next start or tap
                    bad.incrementAndGet();
                    return;
                }
                Thread.sleep(Math.min(60000, 4000L << attempt)); // 4 s, 8 s, ... 60 s, then resume from the .part file
            }
        }
    }

    private void fetch(String key, File part, File mp4, File meta, String url, String title) throws IOException, InterruptedException {
        if (Dl.wifiBlocked(this)) throw new IOException("Wi-Fi only"); // also checked after each retry sleep
        NotificationManager nm = getSystemService(NotificationManager.class);
        long[] last = {0};
        boolean ok = Transfer.run(url, part, mp4, new Transfer.Watch() {
            @Override public boolean cancelled() { return !meta.exists() || !PROGRESS.containsKey(key); }
            @Override public void progress(long done, long total) {
                long[] p = PROGRESS.get(key);
                if (p == null) return;
                p[0] = done;
                p[1] = total;
                long now = System.currentTimeMillis();
                if (now - last[0] > 1000) {
                    last[0] = now;
                    nm.notify(1, DownloadService.this.progress(total > 0 ? 100 * done / total + "%" : null, title,
                        (int) (done / 1024), (int) (total / 1024), pending.get()));
                }
            }
        });
        if (!ok) { // cancelled: deleted by the user (drop the partial file) or stopped (keep it)
            if (!meta.exists()) part.delete();
            throw new InterruptedException();
        }
    }
}
