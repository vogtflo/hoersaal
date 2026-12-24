package io.github.vogtflo.hoersaal;

import android.content.Context;
import android.content.Intent;
import android.net.ConnectivityManager;
import java.util.*;
import org.json.*;

// Track choice and download start, shared by the list, the player and auto-sync.
class Dl {
    static int h(JSONObject t) {
        JSONArray r = t.optJSONArray("resolution");
        return r == null ? 0 : r.optInt(1);
    }

    static String label(JSONObject t) { return t.optString("flavor").split("/")[0] + " " + h(t) + "p"; }

    // mp4 tracks sorted by flavor, then height descending. Null if the event is not authorized.
    static List<JSONObject> tracks(JSONObject ev) throws JSONException {
        JSONObject ad = ev.optJSONObject("authorizedData");
        if (ad == null) return null;
        JSONArray a = ad.getJSONArray("tracks");
        List<JSONObject> ts = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            JSONObject t = a.getJSONObject(i);
            if (t.optString("mimetype").startsWith("video/mp4") && t.optString("uri").startsWith("https://")) ts.add(t);
        }
        ts.sort(Comparator.comparing((JSONObject t) -> t.optString("flavor")).thenComparingInt(t -> -h(t)));
        return ts;
    }

    // First flavor (slides come first), best quality within the user's cap, else the smallest.
    static JSONObject pick(Context c, List<JSONObject> ts) { return pick(Lists.maxH(c), ts); }

    static JSONObject pick(int max, List<JSONObject> ts) {
        String fl = ts.get(0).optString("flavor");
        JSONObject last = ts.get(0);
        for (JSONObject t : ts) {
            if (!t.optString("flavor").equals(fl)) continue;
            last = t;
            if (max == 0 || h(t) <= max) return t;
        }
        return last;
    }

    // Set when the user chose "download anyway"; lasts until the app process ends.
    static volatile boolean allowMobile;

    static boolean wifiBlocked(Context c) {
        return Lists.flag(c, "wifi") && !allowMobile && c.getSystemService(ConnectivityManager.class).isActiveNetworkMetered();
    }

    // Returns null on success, else an error text.
    static String start(Context c, String ev, String title, String series, String thumb, JSONObject t) {
        try {
            if (wifiBlocked(c)) return "Wi-Fi only is on";
            String key = ev + "-" + label(t).replace(' ', '-');
            JSONObject m = new JSONObject().put("key", key).put("title", title).put("series", series)
                .put("label", label(t)).put("event", ev).put("thumb", thumb).put("url", t.getString("uri"));
            Store.writeMeta(c, key, m);
            return startMeta(c, m);
        } catch (Exception e) { return "Failed: " + e.getMessage(); }
    }

    // Downloads that are neither finished nor running. "dead" ones (HTTP 4xx, no space) wait for a manual tap.
    // withDead: also the ones that were stopped or failed (only a manual resume does that).
    static List<JSONObject> paused(Context c, boolean withDead) {
        return paused(Store.list(c), DownloadService.PROGRESS.keySet(),
            k -> new java.io.File(Store.dir(c), k + ".mp4").exists(), withDead);
    }

    static List<JSONObject> paused(List<JSONObject> all, java.util.Set<String> running,
                                   java.util.function.Predicate<String> ready, boolean withDead) {
        List<JSONObject> l = new ArrayList<>();
        for (JSONObject m : all) {
            String key = m.optString("key");
            if ((withDead || !m.optBoolean("dead")) && !ready.test(key) && !running.contains(key)) l.add(m);
        }
        return l;
    }

    // A finished file that is now shorter than the size recorded at completion was damaged.
    static boolean truncated(long fileLen, long recordedSize) { return recordedSize > 0 && fileLen < recordedSize; }

    static void stopAll(Context c) {
        if (!DownloadService.PROGRESS.isEmpty()) c.startService(new Intent(c, DownloadService.class).setAction("stop"));
    }

    // Restarts the paused downloads (manual: stopped and failed ones too). Returns an error text, or null.
    static String resumeAll(Context c, boolean manual) {
        for (JSONObject m : paused(c, manual)) {
            String r = startMeta(c, m);
            if (r != null) return r;
        }
        return null;
    }

    static String startMeta(Context c, JSONObject m) {
        try {
            if (wifiBlocked(c)) return "Wi-Fi only is on";
            String key = m.getString("key");
            if (DownloadService.PROGRESS.containsKey(key)) return null;
            if (m.optBoolean("dead")) { m.remove("dead"); Store.writeMeta(c, key, m); }
            c.startForegroundService(new Intent(c, DownloadService.class).putExtra("key", key)
                .putExtra("url", m.getString("url")).putExtra("thumb", m.optString("thumb"))
                .putExtra("title", m.optString("title")));
            return null;
        } catch (Exception e) { return "Failed: " + e.getMessage(); }
    }
}
