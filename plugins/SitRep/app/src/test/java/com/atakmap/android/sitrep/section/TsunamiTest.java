package com.atakmap.android.sitrep.section;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

/** NOAA run-ups read safely, one line per tsunami, names readable. */
public class TsunamiTest {

    private static final String RUNUPS = "{\"items\":["
            + "{\"year\":1930,\"tsunamiEventId\":1627,\"locationName\":\"SANTA MONICA, CA\",\"latitude\":34.008,"
            + "\"longitude\":-118.5,\"runupHt\":3.05,\"sourceEqMagnitude\":5.2,\"doubtful\":\"n\",\"sourceEventValidity\":3},"
            + "{\"year\":1930,\"tsunamiEventId\":1627,\"locationName\":\"VENICE, CA\",\"latitude\":33.988,"
            + "\"longitude\":-118.472,\"runupHt\":2.9,\"sourceEventValidity\":3},"
            + "{\"year\":1960,\"tsunamiEventId\":1902,\"locationName\":\"SANTA MONICA, CA\",\"latitude\":34.008,"
            + "\"longitude\":-118.5,\"runupHt\":1.4,\"sourceEventValidity\":4},"
            + "{\"year\":1934,\"tsunamiEventId\":1675,\"locationName\":\"NEWPORT BEACH, CA\",\"latitude\":33.6,\"longitude\":-117.9,\"runupHt\":12,\"sourceEventValidity\":0},"
            // Left out: no height, doubtful, bad position.
            + "{\"year\":1879,\"tsunamiEventId\":1115,\"locationName\":\"SANTA MONICA, CA\",\"latitude\":34,\"longitude\":-118.5},"
            + "{\"year\":1900,\"tsunamiEventId\":9,\"locationName\":\"X\",\"latitude\":34,\"longitude\":-118.5,\"runupHt\":9,\"doubtful\":\"y\"},"
            + "{\"year\":1901,\"tsunamiEventId\":8,\"locationName\":\"X\",\"latitude\":134,\"longitude\":-118.5,\"runupHt\":9}"
            + "]}";

    @Test
    public void runupsAreCheckedAndOnePerTsunami() throws Exception {
        final List<Tsunami.Runup> all = Tsunami.parse(RUNUPS);
        assertEquals(3, all.size());
        final List<Tsunami.Runup> top = Tsunami.highestPerEvent(all, 5);
        assertEquals(2, top.size());
        assertEquals(3.05, top.get(0).height, 0.001);
        assertEquals("Santa Monica, CA", top.get(0).place);
        assertEquals(1960, top.get(1).year);
    }

    @Test
    public void namesReadNaturally() {
        assertEquals("S. California", Tsunami.title("S. CALIFORNIA"));
        assertEquals("Gulf Of Alaska", Tsunami.title("GULF OF ALASKA"));
        assertEquals("Hilo, Hawaii, HI", Tsunami.title("HILO, HAWAII, HI"));
    }

    @Test
    public void hostedZoneRingsAreRead() throws Exception {
        final com.atakmap.android.sitrep.Area a = new com.atakmap.android.sitrep.Area(
                new double[][] { { 34.0, -118.6 }, { 34.1, -118.6 }, { 34.1, -118.4 }, { 34.0, -118.4 } });
        // A zone over the area's south edge, rings flat lon, lat.
        final org.json.JSONArray in = new org.json.JSONArray(
                "[[[-118.55,33.95,-118.45,33.95,-118.45,34.02,-118.55,34.02]]]");
        final org.json.JSONArray away = new org.json.JSONArray(
                "[[[-117.0,33.0,-116.9,33.0,-116.9,33.1,-117.0,33.1]]]");
        org.junit.Assert.assertTrue(Tsunami.touches(a, in));
        org.junit.Assert.assertFalse(Tsunami.touches(a, away));
    }

    @Test(expected = java.io.IOException.class)
    public void notJsonIsAPlainFailure() throws Exception {
        Tsunami.parse("<html>Request Rejected</html>");
    }
}
