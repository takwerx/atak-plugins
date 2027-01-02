package com.atakmap.android.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;

import com.atakmap.android.atmosphere.compat.ScaleBar;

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
        assertEquals("Zones drawn at 5 mi or closer  ·  hidden at this zoom",
                ScaleBar.gateLine("Zones", "5 mi", ScaleBar.HIDDEN, false));
        assertEquals("Zones drawn at 5 mi or closer",
                ScaleBar.gateLine("Zones", "5 mi", ScaleBar.HIDDEN, true));
        assertEquals("Zones always drawn",
                ScaleBar.gateLine("Zones", null, ScaleBar.HIDDEN, true));
    }

    @Test
    public void tooWideAlsoSaysHiddenOneTime() {
        final String want = "Zones drawn at 5 mi or closer  — hidden, the view is too wide; "
                + "zones draw at 90 mi or closer";
        assertEquals(want, ScaleBar.tooWide(
                ScaleBar.gateLine("Zones", "5 mi", ScaleBar.HIDDEN, false), "zones", "90 mi"));
        assertEquals(want, ScaleBar.tooWide(
                ScaleBar.gateLine("Zones", "5 mi", ScaleBar.HIDDEN, true), "zones", "90 mi"));
    }

    @Test
    public void withAReadingTheLineIsUnchanged() {
        assertEquals("Zones drawn at 5 mi or closer  ·  scale bar now 2 mi",
                ScaleBar.gateLine("Zones", "5 mi", "2 mi", true));
        assertEquals("Zones drawn at 5 mi or closer  ·  scale bar now 9 mi  — hidden",
                ScaleBar.gateLine("Zones", "5 mi", "9 mi", false));
        assertEquals("Zones always drawn  ·  scale bar now 9 mi",
                ScaleBar.gateLine("Zones", null, "9 mi", true));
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

    /** Rounding on: a 13.7 km bar is drawn wider and reads 25 km; the limit must say 25 (ops #3011). */
    @Test
    public void withRoundingOnTheWidthIsTheOneAtakDrew() {
        assertEquals(766, ScaleBar.barWidth(true, 25000, 766, 420, 0), 0);
        assertEquals(420, ScaleBar.barWidth(false, 25000, 766, 420, 766), 0);
    }

    /** In hills the map zoom is not the ground under the bar: never work the width out from it. */
    @Test
    public void withRoundingOnInHillsTheWidthIsNotWorkedOutFromTheZoom() {
        assertEquals(520, ScaleBar.barWidth(true, 25000, 520, 420, 0), 0);
    }

    /** ATAK draws a set past its own limit, so the plugin must write nothing there (ops #3176). */
    @Test
    public void pastTheLimitIsNotWithinIt() {
        assertFalse(ScaleBar.within(300, 200));
        assertFalse(ScaleBar.within(205, 200));
        assertTrue(ScaleBar.within(200, 200));
        assertTrue(ScaleBar.within(100, 200));
    }

    /** The limit is saved as a float: the zoom just picked must still be within it. */
    @Test
    public void theZoomJustPickedIsWithinItsOwnLimit() {
        assertTrue(ScaleBar.within(305.7481131, (float) 305.7481131));
    }

    @Test
    public void alwaysIsWithinAtAnyZoom() {
        assertTrue(ScaleBar.within(100_000, Float.MAX_VALUE));
        assertTrue(ScaleBar.within(100_000, Double.MAX_VALUE));
    }

    /** Globe view has no reading: keep the last drawn width, so the limit text does not change. */
    @Test
    public void withRoundingOnTheGlobeKeepsTheLastWidth() {
        assertEquals(766, ScaleBar.barWidth(true, Double.NaN, 9000, 420, 766), 0);
        assertEquals(420, ScaleBar.barWidth(true, Double.NaN, 9000, 420, 0), 0);
        assertEquals(200, ScaleBar.barWidth(true, 25000, 0, 0, 0), 0);
    }
}
