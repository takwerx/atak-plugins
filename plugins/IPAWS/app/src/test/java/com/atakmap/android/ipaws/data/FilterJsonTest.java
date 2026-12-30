package com.atakmap.android.ipaws.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

/**
 * The saved filter and the When setting (ops #2157). The JSON below is what plugin 0.7
 * wrote: the keys of {@code Filter.toJson()} at 0.7, with no {@code viewAt}.
 */
public class FilterJsonTest {

    private static final long H = 3_600_000L;

    /** A filter file as 0.7 saved it, every key it wrote. */
    private static final String V07 = "{"
            + "\"areas\":[\"CA\",\"NV\"],"
            + "\"severities\":[\"Extreme\",\"Severe\"],"
            + "\"events\":[\"Tornado Warning\"],"
            + "\"counties\":[\"006025\"],"
            + "\"offCategories\":[\"Marine\"],"
            + "\"pollMinutes\":10,"
            + "\"notify\":true,"
            + "\"notifySeverities\":[\"Extreme\"],"
            + "\"notifyWhere\":\"near\","
            + "\"notifyRadiusM\":40233.6,"
            + "\"notifyUpdates\":true,"
            + "\"mapOn\":true,"
            + "\"gateBarM\":-1,"
            + "\"scope\":\"radius\","
            + "\"scopeRadiusM\":16093.4,"
            + "\"scopeFrom\":\"center\""
            + "}";

    @Test
    public void filterSavedBy07ReadsAsNowAndKeepsEverythingElse() throws Exception {
        final Filter f = Filter.fromJson(new JSONObject(V07));
        assertEquals(WhenView.NOW, f.viewAt);
        assertTrue(f.areas.contains("CA") && f.areas.contains("NV"));
        assertEquals(2, f.severities.size());
        assertTrue(f.events.contains("Tornado Warning"));
        assertTrue(f.counties.contains("006025"));
        assertTrue(f.offCategories.contains("Marine"));
        assertEquals(10, f.pollMinutes);
        assertTrue(f.notify);
        assertEquals("near", f.notifyWhere);
        assertTrue(f.notifyUpdates);
        assertTrue(f.mapOn);
        assertEquals(Double.MAX_VALUE, f.gateBarM, 0);
        assertEquals("radius", f.scope);
        assertEquals("center", f.scopeFrom);
    }

    @Test
    public void futureTimeIsKeptAndSurvivesASaveAndLoad() throws Exception {
        final long at = System.currentTimeMillis() + 5 * H;
        final Filter f = Filter.fromJson(new JSONObject(V07));
        f.viewAt = at;
        final Filter back = Filter.fromJson(new JSONObject(f.toJson().toString()));
        assertEquals(at, back.viewAt);
        assertEquals(f.areas, back.areas);
        assertEquals(f.notifyWhere, back.notifyWhere);
    }

    @Test
    public void timeThatHasPassedReadsAsNow() throws Exception {
        final JSONObject o = new JSONObject(V07);
        o.put("viewAt", System.currentTimeMillis() - H);
        assertEquals(WhenView.NOW, Filter.fromJson(o).viewAt);
    }

    @Test
    public void junkTimeReadsAsNow() throws Exception {
        final JSONObject o = new JSONObject(V07);
        o.put("viewAt", "not a number");
        assertEquals(WhenView.NOW, Filter.fromJson(o).viewAt);
        o.put("viewAt", -5);
        assertEquals(WhenView.NOW, Filter.fromJson(o).viewAt);
    }

    @Test
    public void emptyOrMissingFileFallsBackToDefaultsAtNow() throws Exception {
        assertEquals(WhenView.NOW, Filter.fromJson(null).viewAt);
        assertEquals(WhenView.NOW, Filter.fromJson(new JSONObject("{}")).viewAt);
    }

    @Test
    public void filterWrittenNowIsReadByTheOldKeysToo() throws Exception {
        // Rollback to 0.7: the new file has every old key, so 0.7's reader (opt* calls
        // on those keys) loses nothing, and the one new key is ignored.
        final Filter f = Filter.fromJson(new JSONObject(V07));
        f.viewAt = System.currentTimeMillis() + H;
        final JSONObject now = f.toJson();
        final JSONObject old = new JSONObject(V07);
        final java.util.Iterator<String> keys = old.keys();
        while (keys.hasNext()) {
            final String key = keys.next();
            assertTrue("key lost: " + key, now.has(key));
        }
    }
}
