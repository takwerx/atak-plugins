package com.atakmap.android.firecast.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;

public class StitchTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    /** A whole tile on disk: every grid, cut from the fake ground the way the service cuts it, and the OK marker. */
    private void tile(File tiles, int row, int col) throws IOException {
        final File d = Stitch.tileDir(tiles, row, col);
        assertTrue(d.mkdirs() || d.isDirectory());
        for (String g : Stitch.GRIDS)
            TestTiff.writeBox(new File(d, g), Tiles.requestBox(row, col));
        assertTrue(new File(d, Stitch.OK).createNewFile());
    }

    private File tiles() throws IOException {
        return tmp.newFolder("tiles");
    }

    @Test
    public void aTiffTheWayTheServiceWritesItReadsBack() throws Exception {
        final File f = tmp.newFile("g.tif");
        TestTiff.writeBox(f, new double[] { 0.1, 0.2, 0.2, 0.3 });
        final Landscape.Raster r = Landscape.parse(f);
        assertEquals(10, r.width);
        assertEquals(10, r.height);
        assertEquals(32767, r.nodata);
        // The cell under a point is the fake ground's value there.
        assertEquals(TestTiff.truth(0.155, 0.255), r.at(0.155, 0.255));
        assertEquals(TestTiff.truth(0.105, 0.295), r.at(0.105, 0.295));
        // Outside the grid is nodata.
        assertEquals(r.nodata, r.at(0.5, 0.5));
    }

    @Test
    public void aBoxAcrossFourTilesReadsLikeOneGrid() throws Exception {
        final File tiles = tiles();
        for (int r = 0; r <= 1; r++)
            for (int c = 0; c <= 1; c++)
                tile(tiles, r, c);
        // 0.2..0.3 each way crosses the seams at 0.25 north and east.
        final double s = 0.2, w = 0.2, n = 0.3, e = 0.3;
        assertTrue(Stitch.covers(tiles, s, w, n, e));
        final Landscape.Raster g = Stitch.grid(tiles, "fuel.tif", s, w, n, e);
        assertNotNull(g);
        assertTrue(g.width >= 10 && g.height >= 10);
        // Every cell of the stitched grid is what one grid cut from the whole ground holds there.
        int checked = 0;
        for (int r = 0; r < g.height; r++)
            for (int c = 0; c < g.width; c++) {
                final double lat = g.lat0 + (r + 0.5) * g.dLat, lon = g.lon0 + (c + 0.5) * g.dLon;
                assertEquals("row " + r + " col " + c, TestTiff.truth(lat, lon), g.data[r * g.width + c]);
                checked++;
            }
        assertEquals(g.width * g.height, checked);
        // And a point read through at(), the call the spread model makes, on both sides of the seam.
        assertEquals(TestTiff.truth(0.2501, 0.2499), g.at(0.2501, 0.2499));
        assertEquals(TestTiff.truth(0.2499, 0.2501), g.at(0.2499, 0.2501));
        assertEquals(TestTiff.truth(0.2501, 0.2501), g.at(0.2501, 0.2501));
        assertEquals(TestTiff.truth(0.2499, 0.2499), g.at(0.2499, 0.2499));
    }

    @Test
    public void aBoxInOneTileReadsLikeOneGrid() throws Exception {
        final File tiles = tiles();
        tile(tiles, 0, 0);
        final Landscape.Raster g = Stitch.grid(tiles, "slope.tif", 0.05, 0.05, 0.15, 0.15);
        assertNotNull(g);
        assertEquals(TestTiff.truth(0.1, 0.1), g.at(0.1, 0.1));
    }

    @Test
    public void aBoxWestOfTheMeridianReadsAcrossNegativeColumns() throws Exception {
        final File tiles = tiles();
        tile(tiles, 0, -1);
        tile(tiles, 0, -2);
        final Landscape.Raster g = Stitch.grid(tiles, "fuel.tif", 0.1, -0.3, 0.2, -0.2);
        assertNotNull(g);
        // Both sides of the seam at -0.25 (points kept off the 0.01 cell edges, where float division picks either cell).
        assertEquals(TestTiff.truth(0.155, -0.2501), g.at(0.155, -0.2501));
        assertEquals(TestTiff.truth(0.155, -0.2499), g.at(0.155, -0.2499));
    }

    @Test
    public void aMissingTileMeansNoOfflineGround() throws Exception {
        final File tiles = tiles();
        tile(tiles, 0, 0);
        tile(tiles, 0, 1);
        tile(tiles, 1, 0);
        // The fourth tile of the box is not there.
        assertFalse(Stitch.covers(tiles, 0.2, 0.2, 0.3, 0.3));
        assertNull(Stitch.grid(tiles, "fuel.tif", 0.2, 0.2, 0.3, 0.3));
        assertNull(Landscape.fromTiles(tiles, 0.2, 0.2, 0.3, 0.3));
    }

    @Test
    public void aTileCutShortIsNotWhole() throws Exception {
        final File tiles = tiles();
        tile(tiles, 0, 0);
        // A tile that lost its signal after four grids: no OK marker, so it is not read.
        final File d = Stitch.tileDir(tiles, 0, 1);
        assertTrue(d.mkdirs());
        for (int i = 0; i < 4; i++)
            TestTiff.writeBox(new File(d, Stitch.GRIDS[i]), Tiles.requestBox(0, 1));
        assertEquals(Stitch.MISSING, Stitch.state(tiles, 0, 1));
        assertFalse(Stitch.covers(tiles, 0.1, 0.2, 0.2, 0.3));
    }

    @Test
    public void aTempFileIsNeverATile() throws Exception {
        final File tiles = tiles();
        final File d = Stitch.tileDir(tiles, 0, 0);
        assertTrue(d.mkdirs());
        TestTiff.writeBox(new File(d, "fuel.tif.tmp"), Tiles.requestBox(0, 0));
        assertEquals(Stitch.MISSING, Stitch.state(tiles, 0, 0));
    }

    @Test
    public void anEmptyTileReadsAsNoData() throws Exception {
        final File tiles = tiles();
        tile(tiles, 0, 0);
        final File d = Stitch.tileDir(tiles, 0, 1);
        assertTrue(d.mkdirs());
        assertTrue(new File(d, Stitch.EMPTY).createNewFile());
        assertEquals(Stitch.NONE, Stitch.state(tiles, 0, 1));
        assertTrue(Stitch.covers(tiles, 0.1, 0.2, 0.2, 0.3));
        final Landscape.Raster g = Stitch.grid(tiles, "fuel.tif", 0.1, 0.2, 0.2, 0.3);
        assertNotNull(g);
        // West of the seam there is ground, east of it the service had none.
        assertEquals(TestTiff.truth(0.155, 0.205), g.at(0.155, 0.205));
        assertEquals(g.nodata, g.at(0.155, 0.275));
    }

    @Test
    public void aBoxOfOnlyEmptyTilesFallsBackToTheNetwork() throws Exception {
        final File tiles = tiles();
        final File d = Stitch.tileDir(tiles, 0, 0);
        assertTrue(d.mkdirs());
        assertTrue(new File(d, Stitch.EMPTY).createNewFile());
        assertTrue(Stitch.covers(tiles, 0.1, 0.1, 0.2, 0.2));
        assertNull(Stitch.grid(tiles, "fuel.tif", 0.1, 0.1, 0.2, 0.2));
        assertNull(Landscape.fromTiles(tiles, 0.1, 0.1, 0.2, 0.2));
    }

    @Test
    public void aBoxAcrossTilesBuildsALandscapeMarkedOffline() throws Exception {
        final File tiles = tiles();
        for (int r = 0; r <= 1; r++)
            for (int c = 0; c <= 1; c++)
                tile(tiles, r, c);
        final Landscape l = Landscape.fromTiles(tiles, 0.2, 0.2, 0.3, 0.3);
        assertNotNull(l);
        assertTrue(l.offline);
        assertNotNull(l.cc);
        assertEquals(TestTiff.truth(0.265, 0.245), l.fuel.at(0.265, 0.245));
        assertEquals(TestTiff.truth(0.265, 0.245), l.cbd.at(0.265, 0.245));
    }

    @Test
    public void aPointReadsFromItsTile() throws Exception {
        final File tiles = tiles();
        tile(tiles, 0, 0);
        // The fake fuel is the same number in every grid, so the site's fuel model is that number.
        final Landfire.Site s = Landscape.tileSite(tiles, 0.1234, 0.1234);
        assertNotNull(s);
        assertNull(Landscape.tileSite(tiles, 0.5, 0.5));
    }
}
