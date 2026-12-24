package io.github.vogtflo.hoersaal;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public class ProgressTest {
    @Test public void fraction() {
        assertEquals(0f, Lists.fraction(0, 100), 0);
        assertEquals(0f, Lists.fraction(5, 0), 0);
        assertEquals(0f, Lists.fraction(5, -1), 0);
        assertEquals(0.94f, Lists.fraction(94, 100), 1e-6);
        assertEquals(1f, Lists.fraction(95, 100), 0);
        assertEquals(0.5f, Lists.fraction(12_600_000, 25_200_000), 1e-6); // 7 h video
    }

    @Test public void furthestPositionWinsAndCourseAdds() {
        JSONObject w = new JSONObject();
        Lists.mark(w, "a", 96, 100);
        Lists.mark(w, "a", 10, 100);
        Lists.mark(w, "b", 50, 100);
        assertEquals(1f, Lists.fraction(w, "a"), 0);
        float[] p = Lists.summary(new JSONArray().put("a").put("b").put("c").put("d"), w);
        assertEquals(1f, p[0], 0);
        assertEquals(0.375f, p[1], 1e-6);
        assertEquals(0f, Lists.summary(null, w)[1], 0);
    }

    @Test public void onlyFinishedAndNotRewatchedCanBeDeleted() {
        JSONObject w = new JSONObject();
        Lists.mark(w, "done", 100, 100);
        Lists.mark(w, "half", 50, 100);
        assertTrue(Lists.finished(w, "done", 0));
        assertTrue(Lists.finished(w, "done", 97));
        assertFalse(Lists.finished(w, "done", 10)); // watching it again
        assertFalse(Lists.finished(w, "half", 0));
        assertFalse(Lists.finished(w, "unknown", 0));
    }

    @Test public void renameNeverOverwrites() throws Exception {
        org.json.JSONObject all = new org.json.JSONObject("{\"Exam\":[1],\"Later\":[2]}");
        assertFalse(Lists.rename(all, "Exam", "Later"));
        assertEquals("[2]", all.getJSONArray("Later").toString());
        assertTrue(Lists.rename(all, "Exam", "Now"));
        assertEquals("[1]", all.getJSONArray("Now").toString());
        assertFalse(all.has("Exam"));
    }

    @Test public void whereToStart() {
        assertEquals(0, Lists.startPos(0, 50, 80, 0.8f)); // quality change at 0 stays at 0
        assertEquals(50, Lists.startPos(-1, 50, 80, 0.8f)); // Continue watching wins
        assertEquals(80, Lists.startPos(-1, 0, 80, 0.8f)); // only the furthest point is known
        assertEquals(0, Lists.startPos(-1, 0, 100, 1f)); // finished: from the beginning
    }

    @Test public void hiddenLecturesNeverShrinkACourse() {
        assertTrue(Lists.keepKnown(12, 3, true));
        assertFalse(Lists.keepKnown(12, 3, false)); // lectures really removed
        assertFalse(Lists.keepKnown(12, 13, true));
    }
}
