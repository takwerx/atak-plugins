package com.atakmap.android.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.atakmap.android.comms.data.ScaleBar;

import org.junit.Test;

/**
 * What counts as a scale bar reading.
 *
 * <p>Zoomed out to the whole globe, ATAK 5.9 hides its bar but the widget still holds
 * the text "NaN", and panels showed "scale bar now NaN" (ops #1967).
 */
public class ScaleBarTest {

    @Test
    public void globeViewNaNIsNotAReading() {
        assertNull(ScaleBar.reading("NaN"));
        assertNull(ScaleBar.reading(" NaN "));
        assertNull(ScaleBar.reading("nan"));
        assertNull(ScaleBar.reading("NaN km"));
        assertNull(ScaleBar.reading("NaN mi"));
    }

    @Test
    public void emptyOrNoDigitIsNotAReading() {
        assertNull(ScaleBar.reading(null));
        assertNull(ScaleBar.reading(""));
        assertNull(ScaleBar.reading("   "));
        assertNull(ScaleBar.reading("Infinity"));
        assertNull(ScaleBar.reading("-"));
    }

    @Test
    public void realReadingsComeThroughTrimmed() {
        assertEquals("5 mi", ScaleBar.reading("5 mi"));
        assertEquals("245.7 km", ScaleBar.reading(" 245.7 km "));
        assertEquals("1,5 km", ScaleBar.reading("1,5 km"));
        assertEquals("500 m", ScaleBar.reading("500 m"));
        assertEquals("2 NM", ScaleBar.reading("2 NM"));
        assertEquals("1000 ft", ScaleBar.reading("1000 ft"));
    }

    /** The quoted distance moved with the zoom: globe view has no reading (ops #2996). */
    @Test
    public void barWidthDoesNotComeFromTheZoom() {
        assertEquals(200, ScaleBar.barPixels(null), 0);
        assertEquals(527, ScaleBar.fixedWidth(527), 0);
        assertEquals(200, ScaleBar.fixedWidth(0), 0);
        assertEquals(200, ScaleBar.fixedWidth(Double.NaN), 0);
    }

    @Test
    public void globeViewSaysHiddenOneTime() {
        assertEquals("Sites draw when the scale bar reads 5 mi or less · hidden at this zoom (zoom in to see them)",
                ScaleBar.gateLine("5 mi", ScaleBar.HIDDEN, false));
        assertEquals("Sites draw when the scale bar reads 5 mi or less",
                ScaleBar.gateLine("5 mi", ScaleBar.HIDDEN, true));
        assertEquals("Sites are always drawn", ScaleBar.gateLine(null, ScaleBar.HIDDEN, true));
    }

    @Test
    public void withAReadingTheLineIsUnchanged() {
        assertEquals("Sites draw when the scale bar reads 5 mi or less · now 2 mi",
                ScaleBar.gateLine("5 mi", "2 mi", true));
        assertEquals("Sites draw when the scale bar reads 5 mi or less · now 9 mi (zoom in to see them)",
                ScaleBar.gateLine("5 mi", "9 mi", false));
        assertEquals("Sites are always drawn · scale bar now 9 mi", ScaleBar.gateLine(null, "9 mi", true));
    }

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

    /** Rounding on: a 13.7 km bar is drawn wider and reads 25 km; the limit must say 25 (ops #3011). */
    @Test
    public void withRoundingOnTheWidthIsTheOneAtakDrew() {
        final double res = 13700.0 / 420;
        assertEquals(25000, res * ScaleBar.barWidth(true, 25000, res, 420, 0), 0.001);
        assertEquals(420, ScaleBar.barWidth(false, 25000, res, 420, 766), 0);
    }

    /** Globe view has no reading: keep the last drawn width, so the limit text does not change. */
    @Test
    public void withRoundingOnTheGlobeKeepsTheLastWidth() {
        assertEquals(766, ScaleBar.barWidth(true, Double.NaN, 9000, 420, 766), 0);
        assertEquals(420, ScaleBar.barWidth(true, Double.NaN, 9000, 420, 0), 0);
        assertEquals(200, ScaleBar.barWidth(true, 25000, 0, 0, 0), 0);
    }
}
