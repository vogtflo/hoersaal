package io.github.vogtflo.hoersaal;

import android.content.Context;
import java.util.*;
import org.json.*;

// Downloads lectures that appear in saved series after the first check.
class AutoSync {
    static synchronized void run(Context c) {
        if (!Lists.flag(c, "auto")) return;
        String u = Api.user();
        if (u == null) return; // offline
        JSONObject seen = Lists.obj(c, "seen");
        for (JSONObject s : Lists.saved(c)) {
            if (!"SERIES".equals(s.optString("kind"))) continue;
            try {
                String sid = s.getString("id");
                JSONArray es = Api.seriesEvents(sid);
                if (!canSync(!u.isEmpty(), es)) continue;
                JSONArray old = seen.optJSONArray(sid);
                boolean first = old == null; // first check only records the current lectures
                if (first) old = new JSONArray();
                for (JSONObject e : unseen(old, es)) {
                    String id = e.getString("id");
                    if (!first) {
                        JSONObject ev = Api.event(id);
                        List<JSONObject> ts = Dl.tracks(ev);
                        // Not marked seen on failure, so the next run retries.
                        if (ts == null || ts.isEmpty() || Dl.start(c, id, ev.optString("title"), s.optString("title"),
                            Api.thumb(e), Dl.pick(c, ts)) != null) continue;
                    }
                    old.put(id);
                }
                seen.put(sid, old);
            } catch (Exception ignored) {}
        }
        Lists.put(c, "seen", seen);
    }

    // Signed out, locked lectures are invisible and would all count as new after the next sign-in.
    static boolean canSync(boolean signedIn, JSONArray entries) {
        for (int i = 0; !signedIn && i < entries.length(); i++)
            if (!"AuthorizedEvent".equals(entries.optJSONObject(i).optString("__typename"))) return false;
        return true;
    }

    // Authorized lectures whose id is not in `seen` yet.
    static List<JSONObject> unseen(JSONArray seen, JSONArray entries) throws JSONException {
        Set<String> have = new HashSet<>();
        for (int i = 0; i < seen.length(); i++) have.add(seen.getString(i));
        List<JSONObject> out = new ArrayList<>();
        for (int i = 0; i < entries.length(); i++) {
            JSONObject e = entries.getJSONObject(i);
            if ("AuthorizedEvent".equals(e.getString("__typename")) && !have.contains(e.getString("id"))) out.add(e);
        }
        return out;
    }
}
