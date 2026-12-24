package io.github.vogtflo.hoersaal;

import android.content.Context;
import java.io.*;
import java.util.*;
import org.json.JSONObject;

// Files live in the app-private filesDir. key.json = metadata, key.part = partial, key.mp4 = done, key.jpg = thumbnail.
class Store {
    private static File dir;

    static synchronized File dir(Context c) {
        if (dir == null) {
            dir = new File(c.getFilesDir(), "videos");
            dir.mkdirs();
        }
        return dir;
    }

    // The list is read from disk once, then kept until a write or delete (the UI asks for it every second).
    private static List<JSONObject> cache;

    static synchronized void writeMeta(Context c, String key, JSONObject m) throws IOException {
        File f = new File(dir(c), key + ".json"), tmp = new File(dir(c), key + ".json.tmp");
        try (Writer w = new OutputStreamWriter(new FileOutputStream(tmp), "UTF-8")) { w.write(m.toString()); }
        java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
            java.nio.file.StandardCopyOption.REPLACE_EXISTING); // a crash mid-write never leaves a half file
        cache = null;
    }

    static synchronized List<JSONObject> list(Context c) {
        if (cache == null) cache = load(c);
        return new ArrayList<>(cache);
    }

    private static List<JSONObject> load(Context c) {
        List<JSONObject> out = new ArrayList<>();
        File[] fs = dir(c).listFiles((d, n) -> n.endsWith(".json"));
        if (fs == null) return out;
        for (File f : fs) {
            try (FileInputStream in = new FileInputStream(f)) {
                out.add(new JSONObject(new String(in.readAllBytes(), "UTF-8")));
            } catch (Exception ignored) {}
        }
        out.sort((a, b) -> a.optString("title").compareToIgnoreCase(b.optString("title")));
        return out;
    }

    static synchronized void delete(Context c, String key) {
        cache = null;
        File[] fs = dir(c).listFiles((d, n) -> n.startsWith(key + "."));
        if (fs != null) for (File f : fs) f.delete();
    }

    static JSONObject meta(Context c, String key) {
        try (FileInputStream in = new FileInputStream(new File(dir(c), key + ".json"))) {
            return new JSONObject(new String(in.readAllBytes(), "UTF-8"));
        } catch (Exception e) { return new JSONObject(); }
    }

    // Key of a finished download for this event, or null.
    static String readyKey(Context c, String ev) {
        for (JSONObject m : list(c))
            if (ev.equals(m.optString("event")) && new File(dir(c), m.optString("key") + ".mp4").exists())
                return m.optString("key");
        return null;
    }

    static long size(Context c) {
        long s = 0;
        File[] fs = dir(c).listFiles();
        if (fs != null) for (File f : fs) s += f.length();
        return s;
    }
}
