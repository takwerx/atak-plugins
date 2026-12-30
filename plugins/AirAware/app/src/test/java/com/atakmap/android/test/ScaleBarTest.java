package com.atakmap.android.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.atakmap.android.airaware.ui.ScaleBar;

import org.junit.Test;

public class ScaleBarTest {

    /** Bar off: ATAK stops updating the widget, so its value is old (ops #3009). */
    @Test
    public void barOffTheDistanceFollowsTheZoomNotTheOldWidgetValue() {
        assertEquals(7000, ScaleBar.barMeters(false, 230200, 0, 35, 200), 0.001);
        assertEquals(1000, ScaleBar.barMeters(false, 230200, 0, 5, 200), 0.001);
    }

    @Test
    public void barOnTheWidgetValueIsStillUsed() {
        assertEquals(6710, ScaleBar.barMeters(true, 6710, 0, 35, 200), 0.001);
    }

    @Test
    public void barOnButNoReadingFallsBackToTheZoom() {
        for (double none : new double[] { Double.NaN, 0, -1, Double.POSITIVE_INFINITY })
            assertEquals(7000, ScaleBar.barMeters(true, none, 0, 35, 200), 0.001);
    }

    @Test
    public void barOffTheTextComesFromTheZoom() {
        final String t = ScaleBar.barOffText(0, 35, 200);
        assertTrue(t, t.matches(".*\\d.*"));
        assertNotEquals(ScaleBar.barOffText(0, 5, 200), t);
    }

    /** Bar off in hills: the zoom gave 866 m where ATAK's bar read 765 m (ops #3010). */
    @Test
    public void barOffTheGroundUnderTheBarWinsOverTheZoom() {
        assertEquals(765, ScaleBar.barMeters(false, 230200, 765, 866.0 / 420, 420), 0.001);
        assertEquals(ScaleBar.describe(765), ScaleBar.barOffText(765, 866.0 / 420, 420));
    }

    /** From a 967 km view the live pair gave 146 px, and Go to landed at 46 km, not 16. */
    @Test
    public void aVeryWideViewDoesNotThrowOffGoTo() {
        assertEquals(420, ScaleBar.pixelsPerBar(967100, 6640, 420), 0.001);
        assertEquals(765 * 420 / 866.0, ScaleBar.pixelsPerBar(765, 866.0 / 420, 420), 0.001);
    }
}
