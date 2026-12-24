package io.github.vogtflo.hoersaal;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;
import org.json.*;

// Saved items, playlists, watch positions and flags. Items are {kind,id,title,sub,thumb}.
class Lists {
    private static SharedPreferences p(Context c) { return c.getSharedPreferences("data", Context.MODE_PRIVATE); }

    static JSONArray arr(Context c, String k) {
        try { return new JSONArray(p(c).getString(k, "[]")); } catch (JSONException e) { return new JSONArray(); }
    }

    static JSONObject obj(Context c, String k) {
        try { return new JSONObject(p(c).getString(k, "{}")); } catch (JSONException e) { return new JSONObject(); }
    }

    static void put(Context c, String k, Object v) { p(c).edit().putString(k, v.toString()).apply(); }
    // Default quality cap in pixels of height; 0 = highest available.
    static int maxH(Context c) { return p(c).getInt("maxh", 0); }
    static void setMaxH(Context c, int h) { p(c).edit().putInt("maxh", h).apply(); }
    // "wifi" (Wi-Fi only downloads) is on unless the user turns it off, so nothing uses mobile data by surprise.
    static boolean flag(Context c, String k) { return p(c).getBoolean(k, k.equals("wifi")); }
    static void setFlag(Context c, String k, boolean v) { p(c).edit().putBoolean(k, v).apply(); }

    static List<JSONObject> list(JSONArray a) {
        List<JSONObject> l = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) l.add(a.optJSONObject(i));
        return l;
    }

    static List<JSONObject> saved(Context c) { return list(arr(c, "saved")); }

    static boolean isSaved(Context c, String id) {
        for (JSONObject o : saved(c)) if (id.equals(o.optString("id"))) return true;
        return false;
    }

    // Returns true if the item is now saved.
    static boolean toggleSaved(Context c, JSONObject item) {
        List<JSONObject> l = saved(c);
        boolean removed = l.removeIf(o -> o.optString("id").equals(item.optString("id")));
        if (!removed) l.add(item);
        put(c, "saved", new JSONArray(l));
        return !removed;
    }

    static List<String> playlistNames(Context c) {
        List<String> n = new ArrayList<>();
        for (Iterator<String> it = obj(c, "playlists").keys(); it.hasNext(); ) n.add(it.next());
        Collections.sort(n, String.CASE_INSENSITIVE_ORDER);
        return n;
    }

    static List<JSONObject> playlist(Context c, String name) {
        JSONArray a = obj(c, "playlists").optJSONArray(name);
        return a == null ? new ArrayList<>() : list(a);
    }

    private static void setPlaylist(Context c, String name, List<JSONObject> l) {
        try { put(c, "playlists", obj(c, "playlists").put(name, new JSONArray(l))); } catch (JSONException ignored) {}
    }

    static void addTo(Context c, String name, JSONObject item) {
        List<JSONObject> l = playlist(c, name);
        for (JSONObject o : l) if (o.optString("id").equals(item.optString("id"))) return;
        l.add(item);
        setPlaylist(c, name, l);
    }

    static void removeFrom(Context c, String name, String id) {
        List<JSONObject> l = playlist(c, name);
        l.removeIf(o -> o.optString("id").equals(id));
        setPlaylist(c, name, l);
    }

    static void deletePlaylist(Context c, String name) {
        JSONObject all = obj(c, "playlists");
        all.remove(name);
        put(c, "playlists", all);
    }

    // False if another playlist already has the new name.
    static boolean renamePlaylist(Context c, String old, String nu) {
        JSONObject all = obj(c, "playlists");
        if (!rename(all, old, nu)) return false;
        put(c, "playlists", all);
        return true;
    }

    static boolean rename(JSONObject all, String old, String nu) {
        if (old.equals(nu)) return true;
        if (all.has(nu) || !all.has(old)) return false;
        try { all.put(nu, all.remove(old)); } catch (JSONException e) { return false; }
        return true;
    }

    static int pos(Context c, String id) {
        for (JSONObject o : list(arr(c, "recent"))) if (id.equals(o.optString("id"))) return o.optInt("pos");
        return 0;
    }

    static void recent(Context c, String id, String title, String sub, String thumb, int pos, int dur) {
        List<JSONObject> l = list(arr(c, "recent"));
        l.removeIf(o -> id.equals(o.optString("id")));
        try {
            l.add(0, new JSONObject().put("id", id).put("title", title).put("sub", sub).put("thumb", thumb)
                .put("pos", pos).put("dur", dur));
        } catch (JSONException ignored) {}
        put(c, "recent", new JSONArray(l.subList(0, Math.min(l.size(), 30))));
    }

    // ---- progress: "watched" {eventId:[furthestPos,dur]}, "courses" {seriesId:[eventIds]}; never trimmed

    private static JSONObject watched, courses; // parsed once; many cards ask during one render

    static synchronized JSONObject watched(Context c) {
        if (watched == null) {
            watched = obj(c, "watched");
            if (!p(c).contains("watched")) { // first run: take over what "recent" knows
                for (JSONObject o : list(arr(c, "recent")))
                    mark(watched, o.optString("id"), o.optLong("pos"), o.optLong("dur"));
                put(c, "watched", watched);
            }
        }
        return watched;
    }

    private static synchronized JSONObject courses(Context c) {
        if (courses == null) courses = obj(c, "courses");
        return courses;
    }

    static float fraction(long pos, long dur) {
        if (dur <= 0 || pos <= 0) return 0;
        float f = (float) pos / dur;
        return f >= 0.95f ? 1 : f; // lectures often end with questions: 95 % counts as watched
    }

    // Keeps the furthest position, so watching again never lowers the progress.
    static void mark(JSONObject w, String id, long pos, long dur) {
        JSONArray old = w.optJSONArray(id);
        try { w.put(id, new JSONArray().put(Math.max(pos, old == null ? 0 : old.optLong(0))).put(dur)); }
        catch (JSONException ignored) {}
    }

    static float fraction(JSONObject w, String id) {
        JSONArray a = w.optJSONArray(id);
        return a == null ? 0 : fraction(a.optLong(0), a.optLong(1));
    }

    static void watch(Context c, String id, long pos, long dur) {
        mark(watched(c), id, pos, dur);
        put(c, "watched", watched);
    }

    static float watched(Context c, String id) { return fraction(watched(c), id); }

    static int watchedPos(Context c, String id) {
        JSONArray a = watched(c).optJSONArray(id);
        return a == null ? 0 : a.optInt(0);
    }

    // Where playback starts. asked >= 0: a quality change; recent: from Continue watching, else 0.
    static int startPos(int asked, int recent, int furthest, float furthestFraction) {
        if (asked >= 0) return asked;
        if (recent > 0) return recent;
        return furthestFraction < 1 ? furthest : 0;
    }

    // Finished, and not in the middle of being watched again (resumePos = position in "recent", else 0).
    static boolean finished(JSONObject w, String id, long resumePos) {
        if (fraction(w, id) < 1) return false;
        return resumePos <= 0 || fraction(resumePos, w.optJSONArray(id).optLong(1)) >= 1;
    }

    // Finished lectures stay, else the course count would drop.
    static void forgetUnfinished(Context c, String id) {
        if (watched(c, id) >= 1) return;
        watched(c).remove(id);
        put(c, "watched", watched);
    }

    // A signed-out answer hides lectures; it must not shrink what is already known.
    static boolean keepKnown(int known, int now, boolean blocked) { return blocked && now < known; }

    // Returns true if the stored lectures changed.
    static boolean course(Context c, String id, List<String> events, boolean blocked) {
        JSONArray old = courses(c).optJSONArray(id);
        if (events.isEmpty() || keepKnown(old == null ? 0 : old.length(), events.size(), blocked)) return false;
        JSONArray now = new JSONArray(events);
        if (old != null && old.toString().equals(now.toString())) return false;
        try { courses(c).put(id, now); } catch (JSONException ignored) {}
        put(c, "courses", courses);
        return true;
    }

    // {number of watched lectures, bar 0..1}
    static float[] summary(JSONArray events, JSONObject w) {
        int n = events == null ? 0 : events.length(), done = 0;
        float sum = 0;
        for (int i = 0; i < n; i++) {
            float f = fraction(w, events.optString(i));
            sum += f;
            if (f >= 1) done++;
        }
        return new float[]{done, n == 0 ? 0 : sum / n};
    }

    static float[] courseProgress(Context c, String id) { return summary(courses(c).optJSONArray(id), watched(c)); }

    static void recentRemove(Context c, String id) {
        List<JSONObject> l = list(arr(c, "recent"));
        l.removeIf(o -> id.equals(o.optString("id")));
        put(c, "recent", new JSONArray(l));
    }
}
