package com.atakmap.android.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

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
}
