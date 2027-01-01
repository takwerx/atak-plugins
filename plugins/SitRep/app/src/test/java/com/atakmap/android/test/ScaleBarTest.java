package com.atakmap.android.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import com.atakmap.android.sitrep.ScaleBar;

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

    @Test
    public void globeViewSaysHiddenOneTime() {
        assertEquals("Places hidden at this zoom.", ScaleBar.gateLine(ScaleBar.HIDDEN, true));
        assertEquals("Places shown.", ScaleBar.gateLine(ScaleBar.HIDDEN, false));
    }

    @Test
    public void withAReadingTheLineIsUnchanged() {
        assertEquals("Scale bar now 9 mi: places hidden.", ScaleBar.gateLine("9 mi", true));
        assertEquals("Scale bar now 2 mi: places shown.", ScaleBar.gateLine("2 mi", false));
    }

    /**
     * Scale bar turned off in ATAK's settings: ATAK stops updating the widget, so it kept
     * 230.2 km while the true zoom was about 7 km (ops #3009). The distance must follow
     * the zoom.
     */
    @Test
    public void barOffTheDistanceFollowsTheZoomNotTheOldWidgetValue() {
        // true zoom: 35 m per pixel x 200 px = 7 km; the widget still says 230.2 km
        assertEquals(7000, ScaleBar.barMeters(false, 230200, 0, 35, 200), 0.001);
        // zoomed in further, the widget value is the same old one
        assertEquals(1000, ScaleBar.barMeters(false, 230200, 0, 5, 200), 0.001);
    }

    @Test
    public void barOnTheWidgetValueIsStillUsed() {
        assertEquals(6710, ScaleBar.barMeters(true, 6710, 0, 35, 200), 0.001);
    }

    @Test
    public void barOnButNoReadingFallsBackToTheZoom() {
        assertEquals(7000, ScaleBar.barMeters(true, Double.NaN, 0, 35, 200), 0.001);
        assertEquals(7000, ScaleBar.barMeters(true, 0, 0, 35, 200), 0.001);
        assertEquals(7000, ScaleBar.barMeters(true, -1, 0, 35, 200), 0.001);
        assertEquals(7000, ScaleBar.barMeters(true, Double.POSITIVE_INFINITY, 0, 35, 200), 0.001);
    }

    @Test
    public void barOffTheTextIsNotTheOldReading() {
        final String t = ScaleBar.barOffText(0, 35, 200);
        assertNotEquals("230.2 km", t);
        assertNotEquals(ScaleBar.HIDDEN, t);
        assertTrue(t, t.matches(".*\\d.*"));
        assertNotEquals(ScaleBar.barOffText(0, 5, 200), t);
    }

    /** Bar off in hills: the zoom gave 866 m where ATAK's bar read 765 m (ops #3010). */
    @Test
    public void barOffTheGroundUnderTheBarWinsOverTheZoom() {
        assertEquals(765, ScaleBar.barMeters(false, 230200, 765, 866.0 / 420, 420), 0.001);
        assertEquals(ScaleBar.describe(765), ScaleBar.barOffText(765, 866.0 / 420, 420));
    }
}
