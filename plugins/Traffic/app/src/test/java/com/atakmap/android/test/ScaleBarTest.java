package com.atakmap.android.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.atakmap.android.traffic.incidents.ScaleBar;

import org.junit.Test;

public class ScaleBarTest {

    /** Bar off: ATAK stops updating the widget, so its value is old (ops #3009). */
    @Test
    public void barOffTheDistanceFollowsTheZoomNotTheOldWidgetValue() {
        assertEquals(7000, ScaleBar.barMeters(false, 230200, 35, 200), 0.001);
        assertEquals(1000, ScaleBar.barMeters(false, 230200, 5, 200), 0.001);
    }

    @Test
    public void barOnTheWidgetValueIsStillUsed() {
        assertEquals(6710, ScaleBar.barMeters(true, 6710, 35, 200), 0.001);
    }

    @Test
    public void barOnButNoReadingFallsBackToTheZoom() {
        for (double none : new double[] { Double.NaN, 0, -1, Double.POSITIVE_INFINITY })
            assertEquals(7000, ScaleBar.barMeters(true, none, 35, 200), 0.001);
    }

    @Test
    public void barOffTheTextComesFromTheZoom() {
        final String t = ScaleBar.barOffText(35, 200);
        assertTrue(t, t.matches(".*\\d.*"));
        assertNotEquals(ScaleBar.barOffText(5, 200), t);
    }
}
