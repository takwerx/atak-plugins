package com.atakmap.android.sitrep.section;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.util.List;

/** The USGS feed read safely, and the record list one line per event. */
public class EarthquakesTest {

    private static final String FEED = "{\"features\":["
            // Northridge and its M5.9 the same morning, 10 km away: one event.
            + "{\"properties\":{\"mag\":6.7,\"place\":\"Northridge, California, earthquake\",\"time\":758809831000,"
            + "\"url\":\"https://earthquake.usgs.gov/earthquakes/eventpage/ci3144585\"},"
            + "\"geometry\":{\"coordinates\":[-118.537,34.213,18.2]}},"
            + "{\"properties\":{\"mag\":5.89,\"place\":\"1km ENE of Granada Hills\",\"time\":758810800000,"
            + "\"url\":\"https://evil.example/x\"},\"geometry\":{\"coordinates\":[-118.5,34.28,10]}},"
            // San Fernando 1971: a different event.
            + "{\"properties\":{\"mag\":6.6,\"place\":\"1971 San Fernando Earthquake\",\"time\":34945440000},"
            + "\"geometry\":{\"coordinates\":[-118.37,34.416,8.95]}},"
            // Rejected: no magnitude, bad position.
            + "{\"properties\":{\"mag\":null,\"time\":1},\"geometry\":{\"coordinates\":[-118,34]}},"
            + "{\"properties\":{\"mag\":3,\"time\":5},\"geometry\":{\"coordinates\":[-218,34]}}"
            + "]}";

    @Test
    public void feedIsReadAndCheckedFieldByField() throws Exception {
        final List<Earthquakes.Quake> q = Earthquakes.parse(FEED);
        assertEquals(3, q.size());
        assertEquals("https://earthquake.usgs.gov/earthquakes/eventpage/ci3144585", q.get(0).url);
        assertNull("only USGS event pages are linked", q.get(1).url);
        assertEquals("M6.7", Earthquakes.mag(q.get(0)));
    }

    @Test
    public void recordListsOneLinePerEvent() throws Exception {
        final List<Earthquakes.Quake> top = Earthquakes.distinct(Earthquakes.parse(FEED), 5);
        assertEquals(2, top.size());
        assertEquals("M6.7", Earthquakes.mag(top.get(0)));
        assertEquals("M6.6", Earthquakes.mag(top.get(1)));
    }

    @Test
    public void reachGrowsWithMagnitude() {
        final double mi = 1609.344, nearby = 5 * mi;
        // The Manhattan Beach M5.0, about 12 mi from Santa Monica, counts.
        org.junit.Assert.assertTrue(Earthquakes.reach(5.01, nearby) >= 12 * mi);
        assertEquals(nearby, Earthquakes.reach(2.1, nearby), 0.1);
        assertEquals(400 * mi, Earthquakes.reach(7.3, nearby), 0.1);
        assertEquals(30 * mi, Earthquakes.reach(3.0, nearby), 0.1);
    }

    @Test
    public void nearbyQuakeShookHarderThanAFarBigOne() {
        // Santa Monica: Northridge M6.7 at 18.5 km about VII; El Mayor M7.2 at 353 km about III.
        assertEquals("VII", QuakeImpact.ROMAN[QuakeImpact.level(Earthquakes.shakingAt(6.7, 18.5))]);
        assertEquals("III", QuakeImpact.ROMAN[QuakeImpact.level(Earthquakes.shakingAt(7.2, 353))]);
    }

    @Test(expected = java.io.IOException.class)
    public void notJsonIsAPlainFailure() throws Exception {
        Earthquakes.parse("<html>Request Rejected</html>");
    }
}
