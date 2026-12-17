package com.atakmap.android.firecast.model;

import java.io.File;
import java.util.Arrays;
import java.util.List;

/**
 * Reads the ground for a box off the downloaded tiles: one grid, made by laying the
 * tiles the box touches side by side. The result is an ordinary {@link Landscape.Raster},
 * so the model reads it exactly as it reads a grid fetched from the network, and a box
 * that crosses a tile seam (or a state line) has no seam in it.
 *
 * <p>A tile folder holds the eight grids as the service sent them. It is written file by
 * file and gets the {@link #OK} marker last, so a tile that was cut short by a lost
 * signal or a restart is never read. A tile the service has no ground for (open ocean)
 * gets {@link #EMPTY} instead: it is done, and it reads as no data.
 */
final class Stitch {

    static final String OK = "ok", EMPTY = "empty";
    static final String[] GRIDS = { "fuel.tif", "slope.tif", "aspect.tif", "evt.tif", "cc.tif", "ch.tif", "cbh.tif",
            "cbd.tif" };

    static final int MISSING = 0, HAVE = 1, NONE = 2;

    private Stitch() {
    }

    static File tileDir(File tiles, int row, int col) {
        return new File(tiles, Tiles.key(row, col));
    }

    /** {@link #HAVE} when the tile is whole, {@link #NONE} when the service has no ground there, else {@link #MISSING}. */
    static int state(File tiles, int row, int col) {
        final File d = tileDir(tiles, row, col);
        if (new File(d, OK).isFile())
            return HAVE;
        if (new File(d, EMPTY).isFile())
            return NONE;
        return MISSING;
    }

    /** True when every tile the box touches is on disk. */
    static boolean covers(File tiles, double s, double w, double n, double e) {
        if (!tiles.isDirectory())
            return false;
        for (int[] t : Tiles.covering(s, w, n, e))
            if (state(tiles, t[0], t[1]) == MISSING)
                return false;
        return true;
    }

    /**
     * One grid of the box, south, west, north, east, laid together from the tiles; null
     * when a tile is missing or when the whole box is ground the service has none for.
     * Worker thread: it parses each tile once and keeps none.
     */
    static Landscape.Raster grid(File tiles, String file, double s, double w, double n, double e) throws Exception {
        final List<int[]> need = Tiles.covering(s, w, n, e);
        for (int[] t : need)
            if (state(tiles, t[0], t[1]) == MISSING)
                return null;

        Landscape.Raster first = null;
        int width = 0, height = 0, nodata = 32767;
        short[] data = null;
        double lat0 = 0, lon0 = w, dLon = 0, dLat = 0;
        int[] rowTile = null, colTile = null;
        for (int[] t : need) {
            if (state(tiles, t[0], t[1]) != HAVE)
                continue;
            final Landscape.Raster tile = Landscape.parse(new File(tileDir(tiles, t[0], t[1]), file));
            if (first == null) {
                // The first tile read sets the cell size; the others are sampled onto it.
                first = tile;
                dLon = tile.dLon;
                dLat = tile.dLat;
                nodata = tile.nodata;
                final double cols = Math.ceil((e - w) / dLon), rows = Math.ceil((n - s) / Math.abs(dLat));
                if (!(cols < Landscape.MAX_TIFF_CELLS) || !(rows < Landscape.MAX_TIFF_CELLS)
                        || Math.max(1d, cols) * Math.max(1d, rows) > Landscape.MAX_TIFF_CELLS)
                    throw new IllegalStateException("The box is too big to read off the tiles");
                width = Math.max(1, (int) cols);
                height = Math.max(1, (int) rows);
                lat0 = dLat < 0 ? n : s;
                data = new short[width * height];
                Arrays.fill(data, (short) nodata);
                rowTile = new int[height];
                colTile = new int[width];
                for (int r = 0; r < height; r++)
                    rowTile[r] = Tiles.row(lat0 + (r + 0.5d) * dLat);
                for (int c = 0; c < width; c++)
                    colTile[c] = Tiles.col(lon0 + (c + 0.5d) * dLon);
            }
            for (int r = 0; r < height; r++) {
                if (rowTile[r] != t[0])
                    continue;
                final double lat = lat0 + (r + 0.5d) * dLat;
                for (int c = 0; c < width; c++) {
                    if (colTile[c] != t[1])
                        continue;
                    data[r * width + c] = (short) tile.at(lat, lon0 + (c + 0.5d) * dLon);
                }
            }
        }
        if (first == null)
            return null;
        return new Landscape.Raster(width, height, data, lon0, lat0, dLon, dLat, nodata);
    }
}
