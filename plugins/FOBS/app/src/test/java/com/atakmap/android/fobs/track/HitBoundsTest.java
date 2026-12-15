package com.atakmap.android.fobs.track;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** ATAK 5.9 removed Marker.setMarkerHitBounds; FOBS must work with and without it (ops #1959). */
public class HitBoundsTest {

    /** Stands in for a 5.6 to 5.8 Marker. */
    public static class MarkerWithSetter {
        int[] got;
        public void setMarkerHitBounds(int l, int t, int r, int b) { got = new int[] {l, t, r, b}; }
    }

    /** Stands in for a 5.9 Marker: no setter. */
    public static class MarkerWithoutSetter { }

    @Test
    public void callsTheSetterWhenAtakHasIt() {
        MarkerWithSetter m = new MarkerWithSetter();
        assertTrue(HitBounds.set(m, -32, -32, 32, 32));
        assertArrayEquals(new int[] {-32, -32, 32, 32}, m.got);
    }

    @Test
    public void doesNothingWhenAtakHasNoSetter() {
        assertFalse(HitBounds.set(new MarkerWithoutSetter(), -32, -32, 32, 32));
    }

    @Test
    public void nullMarkerIsIgnored() {
        assertFalse(HitBounds.set(null, 1, 2, 3, 4));
    }
}
