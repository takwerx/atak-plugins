package com.atakmap.android.firecast.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;

/**
 * A grid file is data from outside. Whatever it says about its size and where its parts
 * sit, reading it must end in a clean error, never an out-of-memory or a crash.
 *
 * <p>The layout is {@link TestTiff}'s: the IFD at byte 8, nine 12-byte entries from byte 10
 * (width, height, bits, compression, strip offset, rows per strip, scale, tiepoint, nodata),
 * each entry's value or offset at +8, and the pixel scale at byte 122.
 */
public class ParseLimitsTest {

    private static final int ENTRY = 10, WIDTH = 0, HEIGHT = 1, STRIPS = 4, SCALE = 6, SCALE_AT = 122;

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private interface Patch {
        void apply(ByteBuffer b);
    }

    private File patched(Patch p) throws Exception {
        final File f = tmp.newFile();
        TestTiff.writeBox(f, new double[] { 0.1, 0.2, 0.2, 0.3 });
        final ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(f.toPath())).order(ByteOrder.LITTLE_ENDIAN);
        p.apply(b);
        final FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(b.array());
        } finally {
            out.close();
        }
        return f;
    }

    private static void refuses(File f, String why) throws Exception {
        try {
            Landscape.parse(f);
            fail("read a grid that should be refused: " + why);
        } catch (IllegalStateException expected) {
            // a clean error; the caller treats the grid as one that does not read
        }
    }

    @Test
    public void theUntouchedFileStillReads() throws Exception {
        final Landscape.Raster r = Landscape.parse(patched(new Patch() {
            @Override
            public void apply(ByteBuffer b) {
            }
        }));
        assertEquals(10, r.width);
    }

    @Test
    public void aHugeSizeIsRefusedBeforeAnythingIsAllocated() throws Exception {
        refuses(patched(new Patch() {
            @Override
            public void apply(ByteBuffer b) {
                b.putShort(ENTRY + 12 * WIDTH + 8, (short) 60000);
                b.putShort(ENTRY + 12 * HEIGHT + 8, (short) 60000);
            }
        }), "60000 x 60000");
    }

    @Test
    public void aStripThatPointsOutsideTheFileIsRefused() throws Exception {
        refuses(patched(new Patch() {
            @Override
            public void apply(ByteBuffer b) {
                b.putInt(ENTRY + 12 * STRIPS + 8, 0x7fffff00);
            }
        }), "strip offset");
    }

    @Test
    public void aStripThatRunsPastTheEndIsRefused() throws Exception {
        refuses(patched(new Patch() {
            @Override
            public void apply(ByteBuffer b) {
                // Claims 11 rows of pixels where the file holds 10.
                b.putShort(ENTRY + 12 * HEIGHT + 8, (short) 11);
                b.putShort(ENTRY + 12 * 5 + 8, (short) 11);
            }
        }), "one row too many");
    }

    @Test
    public void anIfdOutsideTheFileIsRefused() throws Exception {
        refuses(patched(new Patch() {
            @Override
            public void apply(ByteBuffer b) {
                b.putInt(4, 1_000_000);
            }
        }), "ifd offset");
    }

    @Test
    public void aTagCountOutOfRangeIsRefused() throws Exception {
        refuses(patched(new Patch() {
            @Override
            public void apply(ByteBuffer b) {
                b.putInt(ENTRY + 12 * SCALE + 4, 0x7fffffff);
            }
        }), "tag count");
    }

    @Test
    public void aCellSizeOfZeroIsRefused() throws Exception {
        refuses(patched(new Patch() {
            @Override
            public void apply(ByteBuffer b) {
                b.putDouble(SCALE_AT, 0d);
            }
        }), "cell size 0");
    }

    @Test
    public void aFileOverTheLimitIsRefusedWithoutBeingRead() throws Exception {
        final File f = tmp.newFile();
        final java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "rw");
        try {
            r.setLength(Landscape.MAX_TIFF_BYTES + 1);
        } finally {
            r.close();
        }
        assertTrue(f.length() > Landscape.MAX_TIFF_BYTES);
        refuses(f, "over the limit");
    }

    @Test
    public void aBoxOfTinyCellsIsTooBigToStitch() throws Exception {
        final File tiles = tmp.newFolder("tiles");
        final File d = Stitch.tileDir(tiles, 0, 0);
        assertTrue(d.mkdirs());
        for (String g : Stitch.GRIDS)
            TestTiff.write(new File(d, g), 2, 2, 0.0, 0.25, 1e-9, new short[4], "32767");
        assertTrue(new File(d, Stitch.OK).createNewFile());
        try {
            Stitch.grid(tiles, "fuel.tif", 0.1, 0.1, 0.2, 0.2);
            fail("stitched a box of 100 million cells a side");
        } catch (IllegalStateException expected) {
            // refused before the allocation
        }
        // Landscape.fromTiles catches this and logs it, so the run fetches as before. That path
        // calls android.util.Log, which a plain unit test does not have; the device test covers it.
    }
}
