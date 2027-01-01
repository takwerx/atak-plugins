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

    /** A ratio from the start view landed Go to at 46 km for a 16 km gate (ops #3010). */
    @Test
    public void goToLandsAtTheGateByTheBarWidth() {
        assertEquals(16093 / 420.0, ScaleBar.resolutionFor(16093, 420), 0.001);
    }

    /** With rounding on, ATAK drew 25 km where Go to aimed at a 16 km gate (ops #3011). */
    @Test
    public void goToLandsInsideTheGateWithRoundingOn() {
        final double min = 360, max = 800;
        final double res = ScaleBar.resolutionFor(16093, ScaleBar.landingWidth(true, min, max));
        for (double drawn = min; drawn <= max; drawn += 20)
            assertTrue("bar of " + drawn + " px", drawn * res <= 16093.001);
    }

    @Test
    public void landingWidthIsTheFixedWidthWithRoundingOff() {
        assertEquals(360, ScaleBar.landingWidth(false, 360, 800), 0);
        assertEquals(360, ScaleBar.landingWidth(true, 360, 0), 0);
    }
}
