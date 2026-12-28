package com.atakmap.android.ipaws.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Notifications and the When setting (ops #2157): picking a time must never silence or
 * add a notification. Uses the real feed parser, so an alert here is built the way a
 * feed alert is.
 */
public class AnnouncerTest {

    private static final long H = 3_600_000L;

    private static String iso(long ms) {
        final SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'+00:00'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    /** One feed alert. {@code onset} 0 leaves the field out. */
    private static Alert alert(String id, String severity, long effective, long onset, long ends) {
        final StringBuilder p = new StringBuilder();
        p.append("{\"id\":\"").append(id).append("\",\"event\":\"Tornado Warning\"")
                .append(",\"severity\":\"").append(severity).append("\"")
                .append(",\"effective\":\"").append(iso(effective)).append("\"");
        if (onset > 0)
            p.append(",\"onset\":\"").append(iso(onset)).append("\"");
        if (ends > 0)
            p.append(",\"ends\":\"").append(iso(ends)).append("\"");
        p.append("}");
        try {
            final JSONObject feature = new JSONObject("{\"properties\":" + p + "}");
            final JSONObject collection = new JSONObject();
            collection.put("features", new org.json.JSONArray().put(feature));
            return Alert.parseAll(collection).get(0);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static final Comparator<Alert> WORST_FIRST = new Comparator<Alert>() {
        @Override
        public int compare(Alert a, Alert b) {
            return Integer.compare(a.severityRank(), b.severityRank());
        }
    };

    /** AlertManager's "map" mode: exactly what the list and the map show. */
    private static final Announcer.Where MAP = new Announcer.Where() {
        @Override
        public boolean accepts(Alert a, Set<String> keptIds) {
            return keptIds.contains(a.id);
        }
    };

    /** AlertManager's "states" mode: the states picked, whatever the list shows. */
    private static final Announcer.Where STATES = new Announcer.Where() {
        @Override
        public boolean accepts(Alert a, Set<String> keptIds) {
            return true;
        }
    };

    private static Filter notifying(long viewAt) {
        final Filter f = Filter.defaults();
        f.areas.add("CA");
        f.notify = true;
        f.viewAt = viewAt;
        return f;
    }

    private static List<String> ids(List<Alert> l) {
        final List<String> out = new ArrayList<>();
        for (Alert a : l)
            out.add(a.id);
        Collections.sort(out);
        return out;
    }

    @Test
    public void alertTheWindowHidesStillAnnounces() {
        final long now = System.currentTimeMillis();
        final long at = now + 2 * H;
        final Alert live = alert("live", "Extreme", now - H, 0, now + 30 * H);
        // Starts in 10 hours, so a window set 2 hours ahead hides it.
        final Alert later = alert("later", "Extreme", now - H, now + 10 * H, now + 20 * H);
        assertTrue(live.activeAt(at));
        assertFalse(later.activeAt(at));

        final Filter f = notifying(at);
        final Announcer an = new Announcer();
        an.fresh(list(live), list(live), f, MAP, WORST_FIRST);       // first pass primes
        // keptAnyTime is what AlertManager passes: the filter's list before the window.
        final List<Alert> fresh = an.fresh(list(live, later), list(live, later), f, MAP, WORST_FIRST);
        assertEquals(Collections.singletonList("later"), ids(fresh));
    }

    @Test
    public void passingTheWindowedListWouldHideItInMapMode() {
        // The mistake the split protects against: hand Announcer the list AFTER the
        // window and a hidden alert never reaches the "map" check. This is the red
        // case for the test above.
        final long now = System.currentTimeMillis();
        final long at = now + 2 * H;
        final Alert live = alert("live", "Extreme", now - H, 0, now + 30 * H);
        final Alert later = alert("later", "Extreme", now - H, now + 10 * H, now + 20 * H);
        final Filter f = notifying(at);
        final Announcer an = new Announcer();
        an.fresh(list(live), list(live), f, MAP, WORST_FIRST);
        final List<Alert> fresh = an.fresh(list(live, later), list(live), f, MAP, WORST_FIRST);
        assertTrue(fresh.isEmpty());
    }

    @Test
    public void sameNotificationsWithAndWithoutATimeSet() {
        final long now = System.currentTimeMillis();
        final Alert a1 = alert("a1", "Extreme", now - H, 0, now + 30 * H);
        final Alert a2 = alert("a2", "Severe", now - H, now + 6 * H, now + 12 * H);
        final Alert a3 = alert("a3", "Extreme", now - H, now + 40 * H, now + 50 * H);
        final Alert a4 = alert("a4", "Minor", now - H, 0, now + 5 * H);
        for (Announcer.Where where : new Announcer.Where[] { MAP, STATES }) {
            final Announcer nowAn = new Announcer();
            final Announcer atAn = new Announcer();
            final Filter fNow = notifying(WhenView.NOW);
            final Filter fAt = notifying(now + 3 * H);
            nowAn.fresh(list(a1), list(a1), fNow, where, WORST_FIRST);
            atAn.fresh(list(a1), list(a1), fAt, where, WORST_FIRST);
            final List<Alert> raw = list(a1, a2, a3, a4);
            // Same filter-kept list for both: the window is not an input.
            assertEquals(ids(nowAn.fresh(raw, raw, fNow, where, WORST_FIRST)),
                    ids(atAn.fresh(raw, raw, fAt, where, WORST_FIRST)));
        }
    }

    @Test
    public void firstPassOnlyRecords() {
        final long now = System.currentTimeMillis();
        final Alert a = alert("a", "Extreme", now - H, 0, now + 5 * H);
        final Announcer an = new Announcer();
        assertTrue(an.fresh(list(a), list(a), notifying(0), STATES, WORST_FIRST).isEmpty());
        // Seen already, so not news on the next pass either.
        assertTrue(an.fresh(list(a), list(a), notifying(0), STATES, WORST_FIRST).isEmpty());
    }

    @Test
    public void newAlertAnnouncesAndWorstComesFirst() {
        final long now = System.currentTimeMillis();
        final Alert a = alert("a", "Extreme", now - H, 0, now + 5 * H);
        final Alert b = alert("b", "Severe", now - H, 0, now + 5 * H);
        final Alert c = alert("c", "Extreme", now - H, 0, now + 5 * H);
        final Filter f = notifying(0);
        f.notifySeverities.add("Severe");
        final Announcer an = new Announcer();
        an.fresh(list(a), list(a), f, STATES, WORST_FIRST);
        final List<Alert> fresh = an.fresh(list(a, b, c), list(a, b, c), f, STATES, WORST_FIRST);
        assertEquals(2, fresh.size());
        assertEquals("Extreme", fresh.get(0).severity);
        assertEquals("Severe", fresh.get(1).severity);
    }

    @Test
    public void changingAreasPrimesAgainInsteadOfAnnouncing() {
        final long now = System.currentTimeMillis();
        final Alert a = alert("a", "Extreme", now - H, 0, now + 5 * H);
        final Alert b = alert("b", "Extreme", now - H, 0, now + 5 * H);
        final Filter f = notifying(0);
        final Announcer an = new Announcer();
        an.fresh(list(a), list(a), f, STATES, WORST_FIRST);
        f.areas.add("NV");
        assertTrue(an.fresh(list(a, b), list(a, b), f, STATES, WORST_FIRST).isEmpty());
    }

    @Test
    public void notifyOffAnnouncesNothing() {
        final long now = System.currentTimeMillis();
        final Alert a = alert("a", "Extreme", now - H, 0, now + 5 * H);
        final Alert b = alert("b", "Extreme", now - H, 0, now + 5 * H);
        final Filter f = notifying(0);
        f.notify = false;
        final Announcer an = new Announcer();
        an.fresh(list(a), list(a), f, STATES, WORST_FIRST);
        assertTrue(an.fresh(list(a, b), list(a, b), f, STATES, WORST_FIRST).isEmpty());
    }

    @Test
    public void alertThatLeftTheFeedAndCameBackIsNewAgain() {
        final long now = System.currentTimeMillis();
        final Alert a = alert("a", "Extreme", now - H, 0, now + 5 * H);
        final Alert b = alert("b", "Extreme", now - H, 0, now + 5 * H);
        final Filter f = notifying(0);
        final Announcer an = new Announcer();
        an.fresh(list(a, b), list(a, b), f, STATES, WORST_FIRST);
        an.fresh(list(a), list(a), f, STATES, WORST_FIRST);          // b left the feed
        assertEquals(Collections.singletonList("b"),
                ids(an.fresh(list(a, b), list(a, b), f, STATES, WORST_FIRST)));
    }

    private static List<Alert> list(Alert... a) {
        final List<Alert> out = new ArrayList<>();
        Collections.addAll(out, a);
        return out;
    }
}
