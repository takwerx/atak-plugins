package com.atakmap.android.test;

import static org.junit.Assert.assertEquals;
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
}
