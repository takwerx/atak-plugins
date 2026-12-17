package com.atakmap.android.firecast.model;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Writes the GeoTIFF the LANDFIRE service sends, as far as {@code Landscape.parse} reads
 * it: classic little-endian, 16-bit, uncompressed, one strip, the affine in the
 * pixel-scale and tiepoint tags, nodata as text. And a fake ground to fill it with.
 */
final class TestTiff {

    /** The fake ground has cells this big (degrees), on a lattice from 0,0 like the real one. */
    static final double CELL = 0.01d;

    private TestTiff() {
    }

    /** The value of the fake ground under a point: unique per cell, so a mis-read cell shows. */
    static short truth(double lat, double lon) {
        final long r = (long) Math.floor(lat / CELL), c = (long) Math.floor(lon / CELL);
        return (short) (((r * 131 + c * 7) % 20000 + 20000) % 20000 + 1);
    }

    /**
     * A tile of the fake ground the way the service cuts one: the box snapped outward to
     * the cell lattice. Returns nothing; the file is the result.
     */
    static void writeBox(File into, double[] box) throws IOException {
        final long r0 = (long) Math.floor(box[0] / CELL + 1e-9), r1 = (long) Math.ceil(box[2] / CELL - 1e-9);
        final long c0 = (long) Math.floor(box[1] / CELL + 1e-9), c1 = (long) Math.ceil(box[3] / CELL - 1e-9);
        final int h = (int) (r1 - r0), w = (int) (c1 - c0);
        final short[] d = new short[w * h];
        for (int r = 0; r < h; r++)
            for (int c = 0; c < w; c++)
                d[r * w + c] = truth((r1 - r - 0.5d) * CELL, (c0 + c + 0.5d) * CELL);
        write(into, w, h, c0 * CELL, r1 * CELL, CELL, d, "32767");
    }

    static void write(File into, int w, int h, double lon0, double lat0, double cell, short[] data, String nodata)
            throws IOException {
        final String nd = nodata + "\0";
        final int entries = 9;
        final int ifd = 8;
        final int afterIfd = ifd + 2 + entries * 12 + 4;
        final int scaleAt = afterIfd;
        final int tieAt = scaleAt + 24;
        final int ndAt = tieAt + 48;
        final int dataAt = (ndAt + nd.length() + 1) & ~1;
        final ByteBuffer b = ByteBuffer.allocate(dataAt + data.length * 2).order(ByteOrder.LITTLE_ENDIAN);
        b.put((byte) 'I').put((byte) 'I').putShort((short) 42).putInt(ifd);
        b.putShort((short) entries);
        entry(b, 256, 3, 1, w);
        entry(b, 257, 3, 1, h);
        entry(b, 258, 3, 1, 16);
        entry(b, 259, 3, 1, 1);
        entry(b, 273, 4, 1, dataAt);
        entry(b, 278, 3, 1, h);
        entry(b, 33550, 12, 3, scaleAt);
        entry(b, 33922, 12, 6, tieAt);
        entry(b, 42113, 2, nd.length(), ndAt);
        b.putInt(0);
        b.putDouble(cell).putDouble(cell).putDouble(0);
        b.putDouble(0).putDouble(0).putDouble(0).putDouble(lon0).putDouble(lat0).putDouble(0);
        b.put(nd.getBytes("US-ASCII"));
        b.position(dataAt);
        for (short v : data)
            b.putShort(v);
        final FileOutputStream out = new FileOutputStream(into);
        try {
            out.write(b.array());
        } finally {
            out.close();
        }
    }

    private static void entry(ByteBuffer b, int tag, int type, int count, int value) {
        b.putShort((short) tag).putShort((short) type).putInt(count);
        if (type == 3 && count == 1)
            b.putShort((short) value).putShort((short) 0);
        else
            b.putInt(value);
    }
}
