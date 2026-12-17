package com.atakmap.android.firecast.model;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class TilesTest {

    private static Set<String> keys(List<int[]> ts) {
        final Set<String> s = new HashSet<>();
        for (int[] t : ts)
            s.add(Tiles.key(t[0], t[1]));
        return s;
    }

    private static double[] ring(double... xy) {
        return xy;
    }

    @Test
    public void rowAndColumnFloorTowardSouthAndWest() {
        assertEquals(0, Tiles.row(0.0));
        assertEquals(0, Tiles.row(0.2499));
        assertEquals(1, Tiles.row(0.25));
        assertEquals(-1, Tiles.row(-0.0001));
        // Flagstaff, Arizona: west longitude is a negative column.
        assertEquals(139, Tiles.row(34.963));
        assertEquals(-447, Tiles.col(-111.635));
    }

    @Test
    public void keyRoundTripsAndHasNoMinusSign() {
        assertEquals("r139_cn447", Tiles.key(139, -447));
        assertArrayEquals(new int[] { 139, -447 }, Tiles.parseKey("r139_cn447"));
        assertArrayEquals(new int[] { -2, 5 }, Tiles.parseKey(Tiles.key(-2, 5)));
        assertNull(Tiles.parseKey("fuel.tif"));
        assertNull(Tiles.parseKey("r1_cx"));
        assertNull(Tiles.parseKey(null));
    }

    @Test
    public void aTileIsAskedForLargerThanItself() {
        final double[] b = Tiles.box(2, -3), q = Tiles.requestBox(2, -3);
        assertEquals(0.5, b[0], 1e-12);
        assertEquals(-0.75, b[1], 1e-12);
        assertEquals(b[0] - Tiles.PAD, q[0], 1e-12);
        assertEquals(b[1] - Tiles.PAD, q[1], 1e-12);
        assertEquals(b[2] + Tiles.PAD, q[2], 1e-12);
        assertEquals(b[3] + Tiles.PAD, q[3], 1e-12);
    }

    @Test
    public void coveringListsEveryTileTheBoxTouches() {
        // Inside one tile.
        assertEquals(1, Tiles.covering(0.1, 0.1, 0.2, 0.2).size());
        // Across one seam each way: 2 x 2.
        final List<int[]> four = Tiles.covering(0.2, 0.2, 0.3, 0.3);
        assertEquals(4, four.size());
        assertEquals(new HashSet<>(java.util.Arrays.asList("r0_c0", "r0_c1", "r1_c0", "r1_c1")), keys(four));
        // West of the prime meridian, across a seam: the columns are -1 and -2.
        assertEquals(new HashSet<>(java.util.Arrays.asList("r0_cn1", "r0_cn2")),
                keys(Tiles.covering(0.1, -0.3, 0.2, -0.2)));
    }

    @Test
    public void aBoxEdgeOnASeamStillGetsTheTileOnTheFarSide() {
        // The box's east edge is exactly on the seam: the cell at the edge is in the east tile.
        assertEquals(2, Tiles.covering(0.1, 0.1, 0.2, 0.25).size());
    }

    @Test
    public void aSquareStateGetsItsInteriorTilesToo() {
        // 2 degrees square: the tiles inside have no outline edge through them.
        final List<double[]> sq = new ArrayList<>();
        sq.add(ring(0.01, 0.01, 2.01, 0.01, 2.01, 2.01, 0.01, 2.01));
        final List<int[]> ts = Tiles.touching(sq, 0.004);
        // 0.01..2.01 is rows and columns 0..8 (2.01 / 0.25 = 8.04).
        assertEquals(81, ts.size());
        assertTrue(keys(ts).contains("r4_c4"));
    }

    @Test
    public void aNotchInTheCoastIsNotDownloaded() {
        // A square with a bay cut in from the north: the bay's middle tiles hold no state.
        final List<double[]> u = new ArrayList<>();
        u.add(ring(0, 0, 2, 0, 2, 2, 1.4, 2, 1.4, 1.0, 0.6, 1.0, 0.6, 2, 0, 2));
        final Set<String> k = keys(Tiles.touching(u, 0.004));
        assertFalse(k.contains("r6_c3"));
        assertTrue(k.contains("r6_c1"));
        assertTrue(k.contains("r6_c6"));
        assertTrue(k.contains("r3_c3"));
    }

    @Test
    public void aHoleInAStateIsNotDownloaded() {
        // A lake as a second ring: the even-odd rule leaves it out when no edge reaches the tile.
        final List<double[]> lake = new ArrayList<>();
        lake.add(ring(0, 0, 4, 0, 4, 4, 0, 4));
        lake.add(ring(1, 1, 3, 1, 3, 3, 1, 3));
        final Set<String> k = keys(Tiles.touching(lake, 0.004));
        assertFalse(k.contains("r8_c8"));
        assertTrue(k.contains("r1_c1"));
        assertTrue(k.contains("r4_c4"));
    }

    @Test
    public void growingTheStateCatchesATileTheSimplifiedEdgeJustMissed() {
        // The simplified edge is at 0.2499 north: the true coast may reach into the next row.
        final List<double[]> r = new ArrayList<>();
        r.add(ring(0.1, 0.05, 0.4, 0.05, 0.4, 0.2499, 0.1, 0.2499));
        assertFalse(keys(Tiles.touching(r, 0.0)).contains("r1_c0"));
        assertTrue(keys(Tiles.touching(r, 0.004)).contains("r1_c0"));
    }

    @Test
    public void aStateNeverLosesATileToTheGrow() {
        // Superset: the grown answer holds every tile the plain answer does.
        final List<double[]> r = new ArrayList<>();
        r.add(ring(-111.9, 34.8, -111.4, 34.7, -111.2, 35.2, -111.7, 35.4));
        assertTrue(keys(Tiles.touching(r, 0.004)).containsAll(keys(Tiles.touching(r, 0.0))));
    }

    @Test
    public void noRingsNoTiles() {
        assertEquals(0, Tiles.touching(new ArrayList<double[]>(), 0.004).size());
    }

    @Test
    public void segmentRectangleTest() {
        assertTrue(Tiles.segmentTouches(0, 0, 2, 2, 0.5, 0.5, 1, 1));
        assertFalse(Tiles.segmentTouches(0, 0, 2, 0, 0.5, 0.5, 1, 1));
        // Ends inside.
        assertTrue(Tiles.segmentTouches(0.7, 0.7, 5, 5, 0.5, 0.5, 1, 1));
        // Along an edge.
        assertTrue(Tiles.segmentTouches(0.5, 0, 0.5, 2, 0.5, 0.5, 1, 1));
    }
}
