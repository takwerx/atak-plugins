package com.atakmap.android.ipaws.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** The When setting's time rule. Pure Java, so it runs without ATAK or Android. */
public class WhenViewTest {

    private static final long H = 3_600_000L;
    private static final long T0 = 1_800_000_000_000L;

    @Test
    public void nowKeepsEverything() {
        assertTrue(WhenView.activeAt(T0 + 10 * H, T0 + 20 * H, WhenView.NOW));
        assertTrue(WhenView.activeAt(0, 0, WhenView.NOW));
        assertTrue(WhenView.activeAt(T0 - 5 * H, T0 - 1 * H, WhenView.NOW));
    }

    @Test
    public void notYetStartedIsHidden() {
        assertFalse(WhenView.activeAt(T0 + 10 * H, T0 + 20 * H, T0 + 5 * H));
    }

    @Test
    public void insideTheWindowIsShown() {
        assertTrue(WhenView.activeAt(T0 + 10 * H, T0 + 20 * H, T0 + 15 * H));
        assertTrue(WhenView.activeAt(T0 + 10 * H, T0 + 20 * H, T0 + 10 * H));
    }

    @Test
    public void endIsExclusive() {
        assertFalse(WhenView.activeAt(T0, T0 + 20 * H, T0 + 20 * H));
        assertTrue(WhenView.activeAt(T0, T0 + 20 * H, T0 + 20 * H - 1));
        assertFalse(WhenView.activeAt(T0, T0 + 20 * H, T0 + 30 * H));
    }

    @Test
    public void noEndTimeIsNeverHiddenForEnding() {
        assertTrue(WhenView.activeAt(T0, 0, T0 + 500 * H));
        assertFalse(WhenView.activeAt(T0 + 10 * H, 0, T0 + 5 * H));
    }

    @Test
    public void noStartTimeIsNeverHiddenForStarting() {
        assertTrue(WhenView.activeAt(0, T0 + 20 * H, T0 + 5 * H));
        assertFalse(WhenView.activeAt(0, T0 + 20 * H, T0 + 25 * H));
        assertTrue(WhenView.activeAt(0, 0, T0 + 5 * H));
    }

    @Test
    public void startIsOnsetThenEffective() {
        assertEquals(7, WhenView.startOf(7, 3));
        assertEquals(3, WhenView.startOf(0, 3));
        assertEquals(0, WhenView.startOf(0, 0));
    }

    @Test
    public void aTimeAlreadyGoneIsNow() {
        assertEquals(WhenView.NOW, WhenView.clean(T0 - 1, T0));
        assertEquals(WhenView.NOW, WhenView.clean(T0, T0));
        assertEquals(WhenView.NOW, WhenView.clean(0, T0));
        assertEquals(T0 + 1, WhenView.clean(T0 + 1, T0));
    }

    @Test
    public void buttonSaysNowOrTheTime() {
        assertEquals("Now", WhenView.button(WhenView.NOW));
        assertTrue(WhenView.button(T0).length() > 5);
    }
}
