package io.github.vogtflo.hoersaal;

import static org.junit.Assert.*;

import java.util.*;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class DlTest {
    private static JSONObject ev(String tracks) throws Exception {
        return new JSONObject("{\"authorizedData\":{\"tracks\":" + tracks + "}}");
    }

    private static final String T = "[{\"uri\":\"https://x/a1080\",\"flavor\":\"presentation/delivery\",\"mimetype\":\"video/mp4\",\"resolution\":[1920,1080]},"
        + "{\"uri\":\"https://x/a360\",\"flavor\":\"presentation/delivery\",\"mimetype\":\"video/mp4\",\"resolution\":[640,360]},"
        + "{\"uri\":\"https://x/b720\",\"flavor\":\"presenter/delivery\",\"mimetype\":\"video/mp4\",\"resolution\":[1280,720]},"
        + "{\"uri\":\"https://x/live\",\"flavor\":\"presentation/delivery\",\"mimetype\":\"application/x-mpegURL\",\"resolution\":[1920,1080]},"
        + "{\"uri\":\"http://x/plain\",\"flavor\":\"presentation/delivery\",\"mimetype\":\"video/mp4\",\"resolution\":[1920,1080]}]";

    @Test public void tracksKeepOnlyHttpsMp4() throws Exception {
        List<JSONObject> ts = Dl.tracks(ev(T));
        assertEquals(3, ts.size());
        assertEquals("https://x/a1080", ts.get(0).getString("uri")); // first flavor, best height first
    }

    @Test public void onlyLockedPasswordLecturesAsk() throws Exception {
        assertTrue(Api.needsPassword(new JSONObject("{\"hasPassword\":true,\"authorizedData\":null}")));
        assertFalse(Api.needsPassword(new JSONObject("{\"hasPassword\":true,\"authorizedData\":{}}")));
        assertFalse(Api.needsPassword(new JSONObject("{\"hasPassword\":false}")));
    }

    @Test public void readTakesTheWholeStream() throws Exception {
        byte[] data = new byte[50_000];
        for (int i = 0; i < data.length; i++) data[i] = (byte) i;
        assertArrayEquals(data, Api.read(new java.io.ByteArrayInputStream(data)));
    }

    @Test public void oneIsSingular() {
        assertEquals("1 video", Ui.count(1, "video"));
        assertEquals("0 videos", Ui.count(0, "video"));
    }

    @Test public void searchSkipsPortalPages() throws Exception {
        JSONArray a = new JSONArray("[{\"__typename\":\"SearchRealm\"},"
            + "{\"__typename\":\"SearchEvent\",\"id\":\"esAB\",\"title\":\"T\"},"
            + "{\"__typename\":\"SearchSeries\",\"id\":\"ssCD\",\"title\":\"C\"}]");
        List<MainActivity.Item> l = MainActivity.parse(a);
        assertEquals(2, l.size());
        assertEquals("evAB", l.get(0).id);
        assertEquals("srCD", l.get(1).id);
    }

    @Test public void errorPageGivesAReadableMessage() {
        try { Api.json("<!DOCTYPE html>", 503); fail(); }
        catch (java.io.IOException e) { assertEquals("The video portal is not reachable (HTTP 503)", e.getMessage()); }
    }

    @Test public void notAuthorizedGivesNull() throws Exception {
        assertNull(Dl.tracks(new JSONObject("{}")));
    }

    @Test public void pickHonoursCapAndFallsBackToSmallest() throws Exception {
        List<JSONObject> ts = Dl.tracks(ev(T));
        assertEquals("https://x/a1080", Dl.pick(0, ts).getString("uri"));
        assertEquals("https://x/a360", Dl.pick(720, ts).getString("uri"));
        assertEquals("https://x/a360", Dl.pick(144, ts).getString("uri")); // nothing fits: smallest
    }

    private static JSONObject m(String key, boolean dead) throws Exception {
        return new JSONObject().put("key", key).put("dead", dead);
    }

    @Test public void pausedSkipsDoneRunningAndDead() throws Exception {
        List<JSONObject> all = Arrays.asList(m("done", false), m("run", false), m("stop", true), m("wait", false));
        Set<String> running = new HashSet<>(Arrays.asList("run"));
        List<JSONObject> auto = Dl.paused(all, running, "done"::equals, false);
        assertEquals(1, auto.size());
        assertEquals("wait", auto.get(0).getString("key"));
        assertEquals(2, Dl.paused(all, running, "done"::equals, true).size()); // manual resume adds the stopped one
    }

    @Test public void signedOutSyncsOnlyOpenCourses() throws Exception {
        JSONArray open = new JSONArray("[{\"__typename\":\"AuthorizedEvent\"}]");
        JSONArray locked = new JSONArray("[{\"__typename\":\"AuthorizedEvent\"},{\"__typename\":\"NotAllowed\"}]");
        assertTrue(AutoSync.canSync(false, open));
        assertFalse(AutoSync.canSync(false, locked));
        assertTrue(AutoSync.canSync(true, locked));
    }

    @Test public void unseenIgnoresKnownAndNotAllowed() throws Exception {
        JSONArray es = new JSONArray("[{\"__typename\":\"AuthorizedEvent\",\"id\":\"a\"},"
            + "{\"__typename\":\"NotAllowed\"},{\"__typename\":\"AuthorizedEvent\",\"id\":\"b\"}]");
        List<JSONObject> u = AutoSync.unseen(new JSONArray("[\"a\"]"), es);
        assertEquals(1, u.size());
        assertEquals("b", u.get(0).getString("id"));
    }

    @Test public void truncatedOnlyWhenShorterThanRecorded() {
        assertTrue(Dl.truncated(100, 200));
        assertFalse(Dl.truncated(200, 200)); // healthy file: never renamed
        assertFalse(Dl.truncated(100, -1)); // old file without a recorded size: left alone
    }
}
