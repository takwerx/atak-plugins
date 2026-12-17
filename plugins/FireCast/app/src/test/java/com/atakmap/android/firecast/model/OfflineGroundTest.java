package com.atakmap.android.firecast.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.After;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class OfflineGroundTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final List<OfflineGround> opened = new ArrayList<>();

    @After
    public void stopAll() {
        for (OfflineGround g : opened)
            g.stop();
    }

    /**
     * Two small states: AA is 0.1..0.4 each way (tiles rows 0-1, columns 0-1, four tiles),
     * BB is 0.4..0.7 east-west and 0.1..0.4 north-south (columns 1-2, so column 1 is shared).
     */
    private static StateOutlines outlines() throws Exception {
        return StateOutlines.parse("{\"v\":1,\"tol\":0.004,\"states\":["
                + "{\"c\":\"AA\",\"n\":\"Alpha\",\"r\":[[0.1,0.1,0.4,0.1,0.4,0.4,0.1,0.4]]},"
                + "{\"c\":\"BB\",\"n\":\"Bravo\",\"r\":[[0.4,0.1,0.7,0.1,0.7,0.4,0.4,0.4]]}]}");
    }

    /** A fake service: writes the fake ground, counts the asks, and can be made to fail or to have no ground. */
    private static final class Fake implements OfflineGround.Fetcher {
        final AtomicInteger calls = new AtomicInteger();
        volatile int failAfter = Integer.MAX_VALUE;
        volatile boolean noGround;
        volatile boolean block;
        volatile boolean garbage;

        @Override
        public void fetch(String workspace, String coverage, double[] box, File into) throws IOException {
            final int n = calls.incrementAndGet();
            if (n > failAfter)
                throw new IOException("LANDFIRE answered 503");
            if (noGround)
                throw new OfflineGround.NoGround("LANDFIRE has no ground there (400)");
            // As the real fetch: a temp file, then the rename.
            final File t = new File(into.getPath() + ".tmp");
            if (garbage)
                java.nio.file.Files.write(t.toPath(), new byte[2000]);
            else
                TestTiff.writeBox(t, box);
            if (!t.renameTo(into))
                throw new IOException("rename");
        }

        @Override
        public void abort() {
        }
    }

    private OfflineGround ground(File root, Fake f) throws Exception {
        final OfflineGround g = new OfflineGround(root, f, outlines(), new long[] { 10 });
        opened.add(g);
        return g;
    }

    private static void waitFor(OfflineGround g, String code, boolean complete) throws Exception {
        final long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end) {
            final OfflineGround.Row r = g.snapshotNow().row(code);
            if (r != null && r.complete() == complete && (!complete || !g.snapshotNow().busy))
                return;
            Thread.sleep(20);
        }
        throw new AssertionError("timed out waiting for " + code + " complete=" + complete + " " + g.snapshotNow().error);
    }

    @Test
    public void theTilesOfAStateAreTheOnesThatTouchIt() throws Exception {
        final OfflineGround g = ground(tmp.newFolder("g"), new Fake());
        final OfflineGround.Snapshot s = g.snapshotNow();
        assertEquals(2, s.rows.size());
        assertEquals(4, s.row("AA").tilesTotal);
        assertEquals(4, s.row("BB").tilesTotal);
        assertFalse(s.row("AA").wanted);
    }

    @Test
    public void theSizeIsKnownBeforeTheDownloadStarts() throws Exception {
        final Fake f = new Fake();
        final OfflineGround g = ground(tmp.newFolder("g"), f);
        assertEquals(4 * OfflineGround.TILE_BYTES, g.estimate("AA"));
        assertEquals("104 MB", OfflineGround.size(g.estimate("AA")));
        assertEquals(0, g.estimate("ZZ"));
        assertEquals(0, f.calls.get());
        assertEquals("83 MB", OfflineGround.size(4 * 20_800_000L));
        assertEquals("27.4 GB", OfflineGround.size(27_400_000_000L));
    }

    @Test
    public void aDownloadFetchesEightGridsPerTileAndEndsWhole() throws Exception {
        final Fake f = new Fake();
        final File root = tmp.newFolder("g");
        final OfflineGround g = ground(root, f);
        assertNull(g.start("AA"));
        waitFor(g, "AA", true);
        assertEquals(4 * 8, f.calls.get());
        final OfflineGround.Row r = g.snapshotNow().row("AA");
        assertEquals(4, r.tilesDone);
        assertTrue(r.bytes > 4 * 8 * 1000);
        // No temp file is left behind.
        assertEquals(0, countTmp(root));
        // And a run box inside the state now reads with no network at all: the fake fetcher is not asked.
        final int before = f.calls.get();
        final Landscape l = Landscape.fromTiles(g.tilesDir(), 0.2, 0.2, 0.3, 0.3);
        assertNotNull(l);
        assertTrue(l.offline);
        assertEquals(before, f.calls.get());
        // A box that leaves the state does not: the tile beyond it was never downloaded.
        assertNull(Landscape.fromTiles(g.tilesDir(), 0.6, 0.2, 0.8, 0.3));
    }

    @Test
    public void aLostSignalPausesAndTheDownloadGoesOnFromWhereItStopped() throws Exception {
        final Fake f = new Fake();
        f.failAfter = 10;
        final File root = tmp.newFolder("g");
        final OfflineGround g = ground(root, f);
        assertNull(g.start("AA"));
        // It gets one whole tile (8 grids) and two grids of the second, then the signal is gone.
        final long end = System.currentTimeMillis() + 15000;
        while (!g.snapshotNow().waiting && System.currentTimeMillis() < end)
            Thread.sleep(20);
        OfflineGround.Snapshot s = g.snapshotNow();
        assertTrue(s.waiting);
        assertNotNull(s.error);
        assertEquals(1, s.row("AA").tilesDone);
        assertFalse(s.row("AA").complete());
        // The signal comes back: the same worker retries and finishes with no new tap.
        f.failAfter = Integer.MAX_VALUE;
        waitFor(g, "AA", true);
        s = g.snapshotNow();
        assertNull(s.error);
        // 32 grids in all, plus the asks that failed (the retry loop asked again at least once).
        assertTrue(f.calls.get() >= 33);
    }

    @Test
    public void anAtakRestartResumesWithoutFetchingWhatIsAlreadyHere() throws Exception {
        final File root = tmp.newFolder("g");
        final Fake first = new Fake();
        first.failAfter = 17;
        final OfflineGround g1 = ground(root, first);
        assertNull(g1.start("AA"));
        final long end = System.currentTimeMillis() + 15000;
        while (!g1.snapshotNow().waiting && System.currentTimeMillis() < end)
            Thread.sleep(20);
        // ATAK goes away mid-download.
        g1.stop();
        // A cut-short temp file is what a kill mid-write leaves.
        final File dir = Stitch.tileDir(g1.tilesDir(), 1, 0);
        dir.mkdirs();
        TestTiff.writeBox(new File(dir, "slope.tif.tmp"), Tiles.requestBox(1, 0));

        // ATAK starts again: a new instance over the same folder.
        final Fake second = new Fake();
        final OfflineGround g2 = ground(root, second);
        assertTrue(g2.snapshotNow().row("AA").wanted);
        assertFalse(g2.snapshotNow().row("AA").complete());
        g2.resume();
        waitFor(g2, "AA", true);
        // 17 of the 32 grids were on disk (two whole tiles and a grid), so only 15 are asked for again.
        assertTrue("asked " + second.calls.get(), second.calls.get() <= 32 - 16);
        assertEquals(0, countTmp(root));
        assertEquals(4, g2.snapshotNow().row("AA").tilesDone);
    }

    @Test
    public void aTileTheServiceHasNoGroundForIsDoneAndEmpty() throws Exception {
        final Fake f = new Fake();
        f.noGround = true;
        final OfflineGround g = ground(tmp.newFolder("g"), f);
        assertNull(g.start("AA"));
        waitFor(g, "AA", true);
        // One ask per tile: the fuel said no, so the other seven grids were never asked for.
        assertEquals(4, f.calls.get());
        assertEquals(Stitch.NONE, Stitch.state(g.tilesDir(), 0, 0));
    }

    @Test
    public void deleteKeepsTheTilesAnotherStateStillNeeds() throws Exception {
        final Fake f = new Fake();
        final File root = tmp.newFolder("g");
        final OfflineGround g = ground(root, f);
        assertNull(g.start("AA"));
        assertNull(g.start("BB"));
        waitFor(g, "AA", true);
        waitFor(g, "BB", true);
        // 6 tiles in all: AA's two columns and BB's, one column shared.
        assertEquals(6 * 8, f.calls.get());
        g.delete("AA");
        final long end = System.currentTimeMillis() + 15000;
        while (Stitch.state(g.tilesDir(), 0, 0) != Stitch.MISSING && System.currentTimeMillis() < end)
            Thread.sleep(20);
        assertEquals(Stitch.MISSING, Stitch.state(g.tilesDir(), 0, 0));
        assertEquals(Stitch.MISSING, Stitch.state(g.tilesDir(), 1, 0));
        // The shared column and BB's own stay.
        assertEquals(Stitch.HAVE, Stitch.state(g.tilesDir(), 0, 1));
        assertEquals(Stitch.HAVE, Stitch.state(g.tilesDir(), 1, 1));
        assertEquals(Stitch.HAVE, Stitch.state(g.tilesDir(), 0, 2));
        waitFor(g, "BB", true);
        assertTrue(g.snapshotNow().row("BB").complete());
        assertFalse(g.snapshotNow().row("AA").wanted);
        // Deleted for good: a restart does not bring AA back.
        assertFalse(new File(root, "states/AA").exists());
    }

    @Test
    public void deleteWhileDownloadingStopsItAndLeavesNothing() throws Exception {
        final Fake f = new Fake();
        final File root = tmp.newFolder("g");
        final OfflineGround g = ground(root, f);
        assertNull(g.start("AA"));
        g.delete("AA");
        final long end = System.currentTimeMillis() + 15000;
        File[] left;
        do {
            Thread.sleep(50);
            left = g.tilesDir().listFiles();
        } while (left != null && left.length > 0 && System.currentTimeMillis() < end);
        assertFalse(g.snapshotNow().row("AA").wanted);
        assertFalse(g.snapshotNow().busy);
        assertTrue(left == null || left.length == 0);
    }

    @Test
    public void onlyAnAnswerOfNoGroundMakesATileEmpty() throws Exception {
        OfflineGround.HttpFetcher.check(200);
        for (int code : new int[] { 400, 404 }) {
            try {
                OfflineGround.HttpFetcher.check(code);
                fail("answer " + code + " was accepted");
            } catch (OfflineGround.NoGround expected) {
                // the service has no ground there
            }
        }
        // Blocked, busy or rate-limited is trouble that passes: the tile must be tried again, never left empty.
        for (int code : new int[] { 401, 403, 408, 429, 500, 502, 503 }) {
            try {
                OfflineGround.HttpFetcher.check(code);
                fail("answer " + code + " was accepted");
            } catch (OfflineGround.NoGround wrong) {
                fail("answer " + code + " would leave a hole in the state for good");
            } catch (IOException expected) {
                // retried with the wait
            }
        }
    }

    @Test
    public void aServiceThatKeepsSendingAGridThatDoesNotReadStopsTheDownload() throws Exception {
        final Fake f = new Fake();
        f.garbage = true;
        final OfflineGround g = ground(tmp.newFolder("g"), f);
        assertNull(g.start("AA"));
        final long end = System.currentTimeMillis() + 15000;
        while ((g.snapshotNow().busy || g.snapshotNow().error == null) && System.currentTimeMillis() < end)
            Thread.sleep(20);
        final OfflineGround.Snapshot s = g.snapshotNow();
        assertFalse(s.busy);
        assertFalse(s.waiting);
        assertNotNull(s.error);
        assertTrue(s.error, s.error.contains("does not read"));
        assertEquals(OfflineGround.MAX_BAD_IN_A_ROW, f.calls.get());
        assertEquals(0, s.row("AA").tilesDone);
        // Nothing bad is kept, and tapping Download again tries again.
        f.garbage = false;
        assertNull(g.start("AA"));
        waitFor(g, "AA", true);
    }

    @Test
    public void aCodeThatIsNotAStateDeletesNothing() throws Exception {
        final File root = tmp.newFolder("g");
        final File outside = new File(root, "keep");
        assertTrue(outside.createNewFile());
        final OfflineGround g = ground(root, new Fake());
        g.delete("../keep");
        g.delete(null);
        g.delete("ZZ");
        Thread.sleep(200);
        assertTrue(outside.exists());
    }

    @Test
    public void aStateAddedWhileTheWorkerIsFinishingIsStillFetched() throws Exception {
        final Fake f = new Fake();
        final OfflineGround g = ground(tmp.newFolder("g"), f);
        // Many rounds: the second start lands as the worker runs out of tiles.
        for (int i = 0; i < 20; i++) {
            final File root = tmp.newFolder("r" + i);
            final OfflineGround h = new OfflineGround(root, f, outlines(), new long[] { 10 });
            opened.add(h);
            assertNull(h.start("AA"));
            waitFor(h, "AA", true);
            assertNull(h.start("BB"));
            waitFor(h, "BB", true);
            assertEquals(4, h.snapshotNow().row("BB").tilesDone);
        }
        assertNotNull(g);
    }

    @Test
    public void aStateThatDoesNotFitIsRefusedBeforeAnyFetch() throws Exception {
        final Fake f = new Fake();
        // A folder whose free space is nothing.
        final File root = new File(tmp.newFolder("g"), "x") {
            @Override
            public long getUsableSpace() {
                return 1000;
            }
        };
        final OfflineGround g = new OfflineGround(root, f, outlines(), new long[] { 10 });
        opened.add(g);
        final String why = g.start("AA");
        assertNotNull(why);
        assertTrue(why, why.startsWith("Not enough space"));
        assertEquals(0, f.calls.get());
        assertFalse(g.snapshotNow().row("AA").wanted);
        assertEquals("Not a state in the lower 48", g.start("ZZ"));
    }

    @Test
    public void theShippedOutlinesHold48StatesAndDcAndEachHasTiles() throws Exception {
        final File asset = new File("src/main/assets/state-outlines.json");
        assertTrue(asset.getAbsolutePath(), asset.isFile());
        final StateOutlines o = StateOutlines.read(new java.io.FileInputStream(asset));
        assertEquals(49, o.states.size());
        assertEquals(0.004, o.tolerance, 1e-9);
        int all = 0;
        for (StateOutlines.State s : o.states) {
            final int n = o.tilesOf(s).size();
            assertTrue(s.code + " has no tiles", n > 0);
            all += n;
        }
        // Rhode Island is the smallest, Texas the largest.
        final int ri = o.tilesOf(o.byCode("RI")).size(), tx = o.tilesOf(o.byCode("TX")).size();
        assertTrue("RI " + ri, ri >= 6 && ri <= 40);
        assertTrue("TX " + tx, tx > 500 && tx < 2500);
        assertTrue(all > 2000);
        // A point inside the state is in one of its tiles: Flagstaff is in Arizona.
        final StateOutlines.State az = o.byCode("AZ");
        boolean found = false;
        for (int[] t : o.tilesOf(az))
            if (t[0] == Tiles.row(35.1983) && t[1] == Tiles.col(-111.6513))
                found = true;
        assertTrue(found);
    }

    /**
     * The size shown before a download must never be low (ops lead, Thu Dec 17, 2026). On the
     * emulator on 2026-12-16 Delaware (21 tiles) weighed 526 MB and the screen said 437 MB.
     * Real outlines, so a change to the tile count or the per-tile figure shows up here.
     */
    @Test
    public void theShownSizeOfDelawareIsNotUnderItsRealSize() throws Exception {
        final File asset = new File("src/main/assets/state-outlines.json");
        final StateOutlines o = StateOutlines.read(new java.io.FileInputStream(asset));
        assertEquals(21, o.tilesOf(o.byCode("DE")).size());
        final OfflineGround g = new OfflineGround(tmp.newFolder("g"), new Fake(), o, new long[] { 10 });
        opened.add(g);
        final long shown = g.estimate("DE");
        assertTrue("DE shown " + shown + " is under the real 526 MB", shown >= 526_000_000L);
        assertEquals(shown, g.snapshotNow().row("DE").estimate);
        // The same for Washington DC, 2 tiles, 39 MB real.
        assertTrue(g.estimate("DC") >= 39_000_000L);
        // A state with no measurement counts its tiles at the per-tile figure.
        assertEquals(o.tilesOf(o.byCode("RI")).size() * OfflineGround.TILE_BYTES, g.estimate("RI"));
        // A measured size larger than the tiles times the figure wins.
        assertTrue(OfflineGround.sizeOf("DE", 1) >= 526_000_000L);
    }

    private static int countTmp(File dir) {
        int n = 0;
        final File[] fs = dir.listFiles();
        if (fs == null)
            return 0;
        for (File f : fs)
            n += f.isDirectory() ? countTmp(f) : f.getName().endsWith(".tmp") ? 1 : 0;
        return n;
    }
}
