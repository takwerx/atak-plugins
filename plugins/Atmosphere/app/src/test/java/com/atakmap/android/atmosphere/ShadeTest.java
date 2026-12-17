package com.atakmap.android.atmosphere;

import com.atakmap.android.atmosphere.astro.Shade;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

public class ShadeTest {

    private static double[] wall(int w, int h, int col, double height) {
        final double[] z = new double[w * h];
        for (int r = 0; r < h; r++)
            z[r * w + col] = height;
        return z;
    }

    @Test
    public void aWallCastsAShadowAwayFromTheSunOfTheRightLength() {
        // 100 m wall, 100 m cells, sun low in the west: tan(10) = 0.176, so about
        // 567 m (5.7 cells) of shadow east of the wall and none west of it.
        final int w = 40, h = 5;
        final byte[] s = Shade.compute(wall(w, h, 10, 100), w, h, 100, 100, 270, 10);
        final int row = 2 * w;
        assertEquals(Shade.LIT, s[row + 5]);
        assertEquals(Shade.LIT, s[row + 9]);
        for (int c = 11; c <= 15; c++)
            assertNotEquals("col " + c, Shade.LIT, s[row + c]);
        assertEquals(Shade.LIT, s[row + 17]);
        assertEquals(Shade.LIT, s[row + 30]);
    }

    @Test
    public void theSunHighOverheadCastsAlmostNothing() {
        final int w = 40, h = 5;
        final byte[] s = Shade.compute(wall(w, h, 10, 100), w, h, 100, 100, 270, 80);
        assertEquals(Shade.LIT, s[2 * w + 12]);
    }

    @Test
    public void theSunDownShadesEverythingAndNoDataStaysNoData() {
        final double[] z = new double[9];
        z[4] = Double.NaN;
        final byte[] s = Shade.compute(z, 3, 3, 30, 30, 180, -2);
        assertEquals(Shade.CAST, s[0]);
        assertEquals(Shade.NO_DATA, s[4]);
        assertEquals(1.0, Shade.shadedShare(s), 1e-9);
    }

    @Test
    public void aNorthSlopeIsSelfShadedUnderALowSouthernSun() {
        // Ground falling 50 m per 100 m toward the north, sun in the south at 15 degrees.
        final int w = 5, h = 5;
        final double[] z = new double[w * h];
        for (int r = 0; r < h; r++)
            for (int c = 0; c < w; c++)
                z[r * w + c] = r * 50;
        final byte[] s = Shade.compute(z, w, h, 100, 100, 180, 15);
        assertEquals(Shade.SELF, s[2 * w + 2]);
        assertEquals("WSW", Shade.compass(247));
    }

    @Test
    public void flatGroundUnderALowSunIsFullyLit() {
        final int w = 6, h = 6;
        final double[] z = new double[w * h];
        final byte[] st = Shade.compute(z, w, h, 30, 30, 120, 12);
        final float[] l = Shade.light(z, w, h, 30, 30, 120, 12, st);
        assertEquals(1f, l[2 * w + 2], 1e-6f);
    }
}
