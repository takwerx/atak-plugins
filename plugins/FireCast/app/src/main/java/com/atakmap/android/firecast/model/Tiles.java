package com.atakmap.android.firecast.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The one tile grid every offline LANDFIRE download is cut on: squares of
 * {@link #SIZE} degrees, numbered from 0 degrees by row (south to north) and column (west
 * to east). Two states that share a border share the tiles on it, so a tile is stored
 * once and Delete on one state leaves it for the other.
 *
 * <p>Plain Java, no Android: the math is unit tested on the build machine.
 */
final class Tiles {

    /** A tile is this many degrees on a side: about 28 km north to south. */
    static final double SIZE = 0.25d;
    /**
     * A tile is asked for a little larger than itself, so its grid reaches past its own
     * edge by a few 30 m cells and a read that lands on the seam always finds a cell
     * (about five cells at the equator).
     */
    static final double PAD = 0.0015d;

    private Tiles() {
    }

    static int row(double lat) {
        return (int) Math.floor(lat / SIZE);
    }

    static int col(double lon) {
        return (int) Math.floor(lon / SIZE);
    }

    /** The folder name of a tile; a minus sign is an n so the name is the same on every file system. */
    static String key(int row, int col) {
        return String.format(Locale.US, "r%s_c%s", num(row), num(col));
    }

    private static String num(int v) {
        return v < 0 ? "n" + (-v) : Integer.toString(v);
    }

    /** The row and column of a tile folder's name, or null for a name that is not one. */
    static int[] parseKey(String name) {
        if (name == null || !name.startsWith("r"))
            return null;
        final String[] p = name.substring(1).split("_c", -1);
        if (p.length != 2)
            return null;
        try {
            return new int[] { unnum(p[0]), unnum(p[1]) };
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int unnum(String s) {
        return s.startsWith("n") ? -Integer.parseInt(s.substring(1)) : Integer.parseInt(s);
    }

    /** South, west, north, east of a tile, degrees, without the pad. */
    static double[] box(int row, int col) {
        return new double[] { row * SIZE, col * SIZE, (row + 1) * SIZE, (col + 1) * SIZE };
    }

    /** The box a tile is asked for: its own, grown by {@link #PAD} on every side. */
    static double[] requestBox(int row, int col) {
        final double[] b = box(row, col);
        return new double[] { b[0] - PAD, b[1] - PAD, b[2] + PAD, b[3] + PAD };
    }

    /** Every tile that holds any part of the box, row by row from the south-west. */
    static List<int[]> covering(double s, double w, double n, double e) {
        final List<int[]> out = new ArrayList<>();
        for (int r = row(s); r <= row(n); r++)
            for (int c = col(w); c <= col(e); c++)
                out.add(new int[] { r, c });
        return out;
    }

    // ---- which tiles touch a state ----------------------------------------------------

    /**
     * The tiles that touch a state, given its rings as flat longitude, latitude pairs
     * (the shape of {@code state-outlines.json}). The outline is simplified by up to
     * {@code grow} degrees, so each tile is tested grown by the same amount: the answer
     * is the true set or a little more, never less. A tile too many costs a few MB; a
     * tile too few is a hole in the offline ground.
     */
    static List<int[]> touching(List<double[]> rings, double grow) {
        double minLat = Double.MAX_VALUE, maxLat = -Double.MAX_VALUE, minLon = Double.MAX_VALUE, maxLon = -Double.MAX_VALUE;
        for (double[] ring : rings) {
            for (int i = 0; i + 1 < ring.length; i += 2) {
                minLon = Math.min(minLon, ring[i]);
                maxLon = Math.max(maxLon, ring[i]);
                minLat = Math.min(minLat, ring[i + 1]);
                maxLat = Math.max(maxLat, ring[i + 1]);
            }
        }
        final List<int[]> out = new ArrayList<>();
        if (minLat > maxLat)
            return out;
        final int r0 = row(minLat - grow), r1 = row(maxLat + grow), c0 = col(minLon - grow), c1 = col(maxLon + grow);
        final int nr = r1 - r0 + 1, nc = c1 - c0 + 1;
        final boolean[] hit = new boolean[nr * nc];

        // A tile that an outline edge passes through (or ends in) touches the state.
        for (double[] ring : rings) {
            final int n = ring.length / 2;
            for (int i = 0; i < n; i++) {
                final int j = (i + 1) % n;
                final double x1 = ring[2 * i], y1 = ring[2 * i + 1], x2 = ring[2 * j], y2 = ring[2 * j + 1];
                final int ra = Math.max(r0, row(Math.min(y1, y2) - grow)), rb = Math.min(r1, row(Math.max(y1, y2) + grow));
                final int ca = Math.max(c0, col(Math.min(x1, x2) - grow)), cb = Math.min(c1, col(Math.max(x1, x2) + grow));
                for (int r = ra; r <= rb; r++)
                    for (int c = ca; c <= cb; c++) {
                        if (hit[(r - r0) * nc + (c - c0)])
                            continue;
                        if (segmentTouches(x1, y1, x2, y2, c * SIZE - grow, r * SIZE - grow, (c + 1) * SIZE + grow, (r + 1) * SIZE + grow))
                            hit[(r - r0) * nc + (c - c0)] = true;
                    }
            }
        }

        // A tile no edge reaches is wholly inside the state or wholly outside it: its
        // middle tells which. One sweep along each row's middle line finds the inside runs.
        for (int r = r0; r <= r1; r++) {
            final double y = (r + 0.5d) * SIZE;
            final double[] xs = crossings(rings, y);
            for (int c = c0; c <= c1; c++) {
                if (hit[(r - r0) * nc + (c - c0)])
                    continue;
                final double x = (c + 0.5d) * SIZE;
                int left = 0;
                for (double cx : xs)
                    if (cx < x)
                        left++;
                if ((left & 1) == 1)
                    hit[(r - r0) * nc + (c - c0)] = true;
            }
        }

        for (int r = r0; r <= r1; r++)
            for (int c = c0; c <= c1; c++)
                if (hit[(r - r0) * nc + (c - c0)])
                    out.add(new int[] { r, c });
        return out;
    }

    /** The longitudes where the rings cross a line of constant latitude, sorted. Even-odd, so holes work. */
    private static double[] crossings(List<double[]> rings, double y) {
        double[] xs = new double[64];
        int k = 0;
        for (double[] ring : rings) {
            final int n = ring.length / 2;
            for (int i = 0; i < n; i++) {
                final int j = (i + 1) % n;
                final double x1 = ring[2 * i], y1 = ring[2 * i + 1], x2 = ring[2 * j], y2 = ring[2 * j + 1];
                if ((y1 <= y) == (y2 <= y))
                    continue;
                if (k == xs.length)
                    xs = Arrays.copyOf(xs, k * 2);
                xs[k++] = x1 + (y - y1) * (x2 - x1) / (y2 - y1);
            }
        }
        xs = Arrays.copyOf(xs, k);
        Arrays.sort(xs);
        return xs;
    }

    /** True when the segment has any point inside the rectangle (Liang-Barsky). */
    static boolean segmentTouches(double x1, double y1, double x2, double y2,
            double minX, double minY, double maxX, double maxY) {
        double t0 = 0, t1 = 1;
        final double dx = x2 - x1, dy = y2 - y1;
        final double[] p = { -dx, dx, -dy, dy };
        final double[] q = { x1 - minX, maxX - x1, y1 - minY, maxY - y1 };
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) {
                if (q[i] < 0)
                    return false;
            } else {
                final double t = q[i] / p[i];
                if (p[i] < 0) {
                    if (t > t1)
                        return false;
                    if (t > t0)
                        t0 = t;
                } else {
                    if (t < t0)
                        return false;
                    if (t < t1)
                        t1 = t;
                }
            }
        }
        return true;
    }
}
