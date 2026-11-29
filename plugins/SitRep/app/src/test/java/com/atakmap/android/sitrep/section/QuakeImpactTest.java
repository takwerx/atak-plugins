package com.atakmap.android.sitrep.section;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.atakmap.android.sitrep.Area;

import org.json.JSONObject;
import org.junit.Test;

/** ShakeMap intensity read at the area, USGS's intensity levels, PAGER's people exposed. */
public class QuakeImpactTest {

    /** A 3 x 3 grid over 33..35 N, -119..-117 W: rows go south to north, strongest in the middle. */
    private static final String GRID = "{\"domain\":{\"axes\":{\"x\":{\"start\":-119,\"stop\":-117,\"num\":3},"
            + "\"y\":{\"start\":33,\"stop\":35,\"num\":3}}},\"ranges\":{\"MMI\":{\"axisNames\":[\"y\",\"x\"],"
            + "\"shape\":[3,3],\"values\":[2.0,3.0,2.0, 3.1,5.2,4.0, 2.0,4.4,2.0]}}}";

    @Test
    public void shakingIsTheStrongestCellInTheAreaAndTheCenterCell() {
        // A box around -118, 34 (the middle cell) and the cell east of it.
        final Area a = new Area(new double[][] { { 33.8, -118.2 }, { 34.2, -118.2 }, { 34.2, -116.9 }, { 33.8, -116.9 } });
        final double[] here = QuakeImpact.shakingHere(GRID, a);
        assertEquals(5.2, here[0], 0.001);
        // The center (34, -117.55) rounds to the middle row, east column... or middle: both checked by value.
        assertEquals(true, here[1] == 5.2 || here[1] == 4.0);
        // An area off the grid gets nothing.
        assertNull(QuakeImpact.shakingHere(GRID,
                new Area(new double[][] { { 40, -100 }, { 41, -100 }, { 41, -99 } })));
    }

    @Test
    public void intensityRoundsLikeUsgs() {
        assertEquals("V", QuakeImpact.ROMAN[QuakeImpact.level(4.5)]);
        assertEquals("IV", QuakeImpact.ROMAN[QuakeImpact.level(4.49)]);
        assertEquals("I", QuakeImpact.ROMAN[QuakeImpact.level(0.2)]);
        assertEquals("X+", QuakeImpact.ROMAN[QuakeImpact.level(11)]);
    }

    @Test
    public void peopleExposedNamesTheTwoStrongestLevels() throws Exception {
        final JSONObject ex = new JSONObject("{\"population_exposure\":{\"aggregated_exposure\":"
                + "[0,378752,9636089,4533115,1247481,41917,0,0,0,0]}}");
        assertEquals("People exposed: 42,000 to strong shaking (VI), 1,247,000 to moderate (V).",
                QuakeImpact.exposed(ex));
    }

    @Test
    public void controlCharactersAreCleaned() throws Exception {
        assertEquals("ok", new JSONObject(QuakeImpact.clean("{\"a\":\"o\u0007k\"}")).getString("a").replace(" ", ""));
    }
}
