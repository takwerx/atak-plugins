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

    @Test(expected = java.io.IOException.class)
    public void notJsonIsAPlainFailure() throws Exception {
        Earthquakes.parse("<html>Request Rejected</html>");
    }
}
