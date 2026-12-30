package com.atakmap.android.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.atakmap.android.lces.ui.ScaleBar;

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
        assertEquals("Lessons hidden at this zoom", ScaleBar.gateLine(ScaleBar.HIDDEN, false, true, true));
        assertEquals("Lessons drawn", ScaleBar.gateLine(ScaleBar.HIDDEN, false, true, false));
        assertEquals("Always drawn", ScaleBar.gateLine(ScaleBar.HIDDEN, true, true, false));
        assertEquals("Lessons Learned is OFF", ScaleBar.gateLine(ScaleBar.HIDDEN, false, false, false));
    }

    @Test
    public void withAReadingTheLineIsUnchanged() {
        assertEquals("Scale bar now 9 mi - lessons hidden on the map", ScaleBar.gateLine("9 mi", false, true, true));
        assertEquals("Scale bar now 2 mi - lessons drawn", ScaleBar.gateLine("2 mi", false, true, false));
        assertEquals("Scale bar now 2 mi - Lessons Learned is OFF", ScaleBar.gateLine("2 mi", false, false, false));
        assertEquals("Scale bar now 2 mi", ScaleBar.gateLine("2 mi", true, true, false));
    }
}
