package io.github.vogtflo.hoersaal;

import android.webkit.CookieManager;
import java.io.*;
import java.net.HttpURLConnection;
import java.net.URL;
import org.json.*;

class Api {
    static final String HOST = "https://video.ethz.ch";

    // Session cookie comes from the login WebView; it is sent to video.ethz.ch only.
    static JSONObject gql(String query, JSONObject vars) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(HOST + "/graphql").openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestMethod("POST");
        c.setDoOutput(true);
        c.setRequestProperty("Content-Type", "application/json");
        String ck = null;
        try { ck = CookieManager.getInstance().getCookie(HOST); } catch (Exception ignored) {}
        if (ck != null) c.setRequestProperty("Cookie", ck);
        try (OutputStream o = c.getOutputStream()) {
            o.write(new JSONObject().put("query", query).put("variables", vars).toString().getBytes("UTF-8"));
        }
        int code = c.getResponseCode();
        InputStream in = code < 400 ? c.getInputStream() : c.getErrorStream();
        String body = in == null ? "" : new String(read(in), "UTF-8");
        JSONObject r = json(body, code);
        if (r.optJSONObject("data") == null) throw new IOException(r.optString("errors", body));
        return r.getJSONObject("data");
    }

    static JSONObject json(String body, int code) throws IOException {
        try { return new JSONObject(body); }
        catch (JSONException e) { throw new IOException("The video portal is not reachable (HTTP " + code + ")"); }
    }

    // Display name, "" if the server says signed out (expired or never signed in), null if unreachable.
    static String user() {
        try {
            JSONObject u = gql("{currentUser{displayName}}", new JSONObject()).optJSONObject("currentUser");
            return u == null ? "" : u.getString("displayName");
        } catch (Exception e) { return null; }
    }

    // type: "EVENT", "SERIES" or null; start: ISO time or null. Query "*" matches everything.
    static JSONArray search(String q, String type, String start) throws Exception {
        JSONObject f = new JSONObject();
        if (type != null) f.put("itemType", type);
        if (start != null) f.put("start", start);
        JSONObject s = gql("query($q:String!,$f:Filters!){search(query:$q,filters:$f){... on SearchResults{items{__typename"
            + " ... on SearchEvent{id title seriesTitle creators thumbnail duration created userIsAuthorized}"
            + " ... on SearchSeries{id title sCreated:created thumbnailStack{thumbnails{url}}}}}}}",
            new JSONObject().put("q", q).put("f", f)).getJSONObject("search");
        return s.has("items") ? s.getJSONArray("items") : new JSONArray();
    }

    static JSONArray seriesEvents(String srId) throws Exception {
        return gql("query($id:ID!){seriesById(id:$id){entries{__typename ... on AuthorizedEvent{id title created creators"
            + " syncedData{duration thumbnail}}}}}", new JSONObject().put("id", srId))
            .getJSONObject("seriesById").getJSONArray("entries");
    }

    // "" if the event has no preview data (yet).
    static String thumb(JSONObject ev) {
        JSONObject sd = ev.optJSONObject("syncedData");
        return sd == null || sd.isNull("thumbnail") ? "" : sd.optString("thumbnail");
    }

    // InputStream.readAllBytes exists only from Android 13.
    static byte[] read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[16 * 1024];
        for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
        return out.toByteArray();
    }

    // {user, password} of a password lecture: kept in memory only, so one entry covers a course.
    static volatile String[] lectureLogin;

    static boolean needsPassword(JSONObject ev) { return ev.optBoolean("hasPassword") && ev.isNull("authorizedData"); }

    static JSONObject event(String evId) throws Exception {
        JSONObject ev = event(evId, new JSONObject().put("id", evId));
        String[] l = lectureLogin;
        if (l == null || !needsPassword(ev)) return ev;
        return event(evId, new JSONObject().put("id", evId).put("u", l[0]).put("p", l[1]));
    }

    private static JSONObject event(String evId, JSONObject vars) throws Exception {
        return gql("query($id:ID!,$u:String,$p:String){eventById(id:$id){__typename ... on AuthorizedEvent{title hasPassword series{title}"
            + " syncedData{thumbnail} authorizedData(user:$u,password:$p){tracks{uri flavor mimetype resolution}}}}}",
            vars).getJSONObject("eventById");
    }
}
