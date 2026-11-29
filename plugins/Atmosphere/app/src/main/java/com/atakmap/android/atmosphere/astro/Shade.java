package com.atakmap.android.atmosphere.astro;

/**
 * Which ground is in the terrain's shade: for each cell of a height grid, whether
 * the sun is hidden from it, by a ridge between it and the sun (a cast shadow) or
 * because its own slope faces away (self-shade). Operator, 2026-11-28: "forecast
 * shade on the ground from the sun since we have terrain data ... what areas
 * currently are shaded", with a time slider.
 *
 * <p>The grid is rows north to south, columns west to east, heights in meters, NaN
 * where there is no data (never shaded, never shading). A cell is marched toward the
 * sun one cell at a time; it is in shade when the terrain at a step rises above the
 * sun's line from the cell. The march stops at the grid edge, so a ridge outside the
 * grid casts nothing: the caller pads the grid beyond the view.
 *
 * <p>No Android types.
 */
public final class Shade {

    /** Cell states. */
    public static final byte LIT = 0, CAST = 1, SELF = 2, NO_DATA = 3;

    private Shade() {
    }

    /**
     * @param z heights, w x h, row-major north to south
     * @param cellEast width of a cell, meters
     * @param cellNorth height of a cell, meters
     * @param sunAz sun azimuth, degrees true
     * @param sunAlt sun altitude, degrees; at or below 0 everything is in shade
     */
    public static byte[] compute(double[] z, int w, int h, double cellEast, double cellNorth,
            double sunAz, double sunAlt) {
        final byte[] out = new byte[w * h];
        if (sunAlt <= 0) {
            for (int i = 0; i < out.length; i++)
                out[i] = Double.isNaN(z[i]) ? NO_DATA : CAST;
            return out;
        }
        double top = Double.NEGATIVE_INFINITY;
        for (double v : z)
            if (!Double.isNaN(v) && v > top)
                top = v;
        final double az = Math.toRadians(sunAz);
        final double tanAlt = Math.tan(Math.toRadians(sunAlt));
        // Toward the sun, in cells per step: east is +x, north is -y (rows run south).
        final double ex = Math.sin(az), ny = Math.cos(az);
        final double stepM = Math.min(cellEast, cellNorth);
        final double dx = ex * stepM / cellEast, dy = -ny * stepM / cellNorth;
        final double rise = stepM * tanAlt;
        // Sun vector for self-shade, east/north/up.
        final double cosAlt = Math.cos(Math.toRadians(sunAlt));
        final double sx = ex * cosAlt, sn = ny * cosAlt, su = Math.sin(Math.toRadians(sunAlt));
        for (int r = 0; r < h; r++) {
            for (int c = 0; c < w; c++) {
                final int i = r * w + c;
                final double z0 = z[i];
                if (Double.isNaN(z0)) {
                    out[i] = NO_DATA;
                    continue;
                }
                // Self-shade: the slope's normal against the sun.
                final double ze = at(z, w, h, r, c + 1, z0), zw = at(z, w, h, r, c - 1, z0);
                final double zn = at(z, w, h, r - 1, c, z0), zs = at(z, w, h, r + 1, c, z0);
                final double gx = (ze - zw) / (2 * cellEast), gy = (zn - zs) / (2 * cellNorth);
                // Normal (-gx, -gy, 1), not normalized: only the sign matters.
                if (-gx * sx - gy * sn + su <= 0) {
                    out[i] = SELF;
                    continue;
                }
                double x = c, y = r, line = z0;
                byte state = LIT;
                while (true) {
                    x += dx;
                    y += dy;
                    line += rise;
                    if (line > top || x < 0 || y < 0 || x > w - 1 || y > h - 1)
                        break;
                    final double t = bilinear(z, w, h, x, y);
                    if (!Double.isNaN(t) && t > line) {
                        state = CAST;
                        break;
                    }
                }
                out[i] = state;
            }
        }
        return out;
    }

    private static double at(double[] z, int w, int h, int r, int c, double fallback) {
        if (r < 0 || c < 0 || r >= h || c >= w)
            return fallback;
        final double v = z[r * w + c];
        return Double.isNaN(v) ? fallback : v;
    }

    private static double bilinear(double[] z, int w, int h, double x, double y) {
        final int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y);
        final int x1 = Math.min(x0 + 1, w - 1), y1 = Math.min(y0 + 1, h - 1);
        final double fx = x - x0, fy = y - y0;
        final double a = z[y0 * w + x0], b = z[y0 * w + x1], c = z[y1 * w + x0],
                d = z[y1 * w + x1];
        if (Double.isNaN(a) || Double.isNaN(b) || Double.isNaN(c) || Double.isNaN(d))
            return Double.NaN;
        return (a * (1 - fx) + b * fx) * (1 - fy) + (c * (1 - fx) + d * fx) * fy;
    }

    /**
     * How much sun each cell gets against flat ground at the same moment, 0 (none)
     * to 1 (as much as flat ground or more), for a graded picture: a cell behind a
     * ridge or facing away gets 0, flat ground and slopes facing the sun get 1, and
     * slopes turned partly away fall between. Measured against flat ground, not a sun
     * overhead: against overhead, a low sun darkened every flat valley (2026-11-28).
     * NaN where there is no data.
     */
    public static float[] light(double[] z, int w, int h, double cellEast, double cellNorth,
            double sunAz, double sunAlt, byte[] states) {
        final float[] out = new float[w * h];
        final double az = Math.toRadians(sunAz), alt = Math.toRadians(Math.max(sunAlt, 0.5));
        final double sx = Math.sin(az) * Math.cos(alt), sn = Math.cos(az) * Math.cos(alt),
                su = Math.sin(alt);
        for (int r = 0; r < h; r++) {
            for (int c = 0; c < w; c++) {
                final int i = r * w + c;
                if (states[i] == NO_DATA) {
                    out[i] = Float.NaN;
                    continue;
                }
                if (states[i] != LIT) {
                    out[i] = 0f;
                    continue;
                }
                final double z0 = z[i];
                final double ze = at(z, w, h, r, c + 1, z0), zw = at(z, w, h, r, c - 1, z0);
                final double zn = at(z, w, h, r - 1, c, z0), zs = at(z, w, h, r + 1, c, z0);
                final double gx = (ze - zw) / (2 * cellEast), gy = (zn - zs) / (2 * cellNorth);
                final double len = Math.sqrt(gx * gx + gy * gy + 1);
                final double cos = (-gx * sx - gy * sn + su) / len;
                out[i] = (float) Math.max(0, Math.min(1, cos / su));
            }
        }
        return out;
    }

    /**
     * Smooths a height grid in place with {@code passes} 3x3 box passes, skipping
     * cells with no data: removes the terraces of whole-meter elevation data.
     */
    public static void smooth(double[] z, int w, int h, int passes) {
        final double[] tmp = new double[z.length];
        for (int p = 0; p < passes; p++) {
            for (int r = 0; r < h; r++) {
                for (int c = 0; c < w; c++) {
                    final int i = r * w + c;
                    if (Double.isNaN(z[i])) {
                        tmp[i] = Double.NaN;
                        continue;
                    }
                    double sum = 0;
                    int n = 0;
                    for (int dr = -1; dr <= 1; dr++)
                        for (int dc = -1; dc <= 1; dc++) {
                            final int rr = r + dr, cc = c + dc;
                            if (rr < 0 || cc < 0 || rr >= h || cc >= w)
                                continue;
                            final double v = z[rr * w + cc];
                            if (!Double.isNaN(v)) {
                                sum += v;
                                n++;
                            }
                        }
                    tmp[i] = sum / n;
                }
            }
            System.arraycopy(tmp, 0, z, 0, z.length);
        }
    }

    /** The share of cells with data that are in shade, 0 to 1. */
    public static double shadedShare(byte[] s) {
        int n = 0, d = 0;
        for (byte b : s) {
            if (b == NO_DATA)
                continue;
            d++;
            if (b != LIT)
                n++;
        }
        return d == 0 ? 0 : (double) n / d;
    }

    /** "WSW": the sixteen-point compass for a bearing. */
    public static String compass(double deg) {
        final String[] p = { "N", "NNE", "NE", "ENE", "E", "ESE", "SE", "SSE", "S", "SSW",
                "SW", "WSW", "W", "WNW", "NW", "NNW" };
        return p[(int) Math.round((((deg % 360) + 360) % 360) / 22.5) % 16];
    }
}
