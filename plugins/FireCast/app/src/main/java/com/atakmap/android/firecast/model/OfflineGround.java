package com.atakmap.android.firecast.model;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/**
 * The offline ground: LANDFIRE downloaded by state so a model run needs no network.
 *
 * <p>It is opt-in. The operator picks a state; the tiles that touch it are fetched, one
 * tile at a time, eight grids each, into {@code tools/firecast/ground/tiles}. A state is
 * "wanted" while its marker file exists under {@code ground/states}. That marker is the
 * whole resume record: after a lost signal or an ATAK restart {@link #resume()} reads the
 * markers, sees which tiles of those states are not whole yet, and carries on from there.
 * A tile is whole only when its {@link Stitch#OK} marker is on disk, which is written last,
 * so a tile cut short is simply fetched again. Two states that share a border share
 * tiles, so Delete keeps a tile another wanted state needs.
 *
 * <p>No Android in here: the file root, the fetcher and the outlines are handed in, so
 * the unit tests drive the whole download with a fake service.
 */
public final class OfflineGround {

    /**
     * What one tile is counted at for the size shown before a download. Measured on a dev
     * ATAK 5.9 emulator on 2026-12-16 from the live service: a full inland tile is 20.8 MB
     * (slope and aspect about 3.39 MB each, the other six grids about 2.34 MB each), but
     * Delaware's 21 tiles averaged about 25 MB, so 20.8 MB showed 437 MB for a 526 MB state.
     * The shown size must never be low (ops lead, Thu Dec 17, 2026), so a tile counts 26 MB.
     */
    static final long TILE_BYTES = 26_000_000L;
    /**
     * States whose real size was measured, bytes. The shown size is the larger of this and
     * the tiles times {@link #TILE_BYTES}. Delaware: 21 tiles, 526 MB on the device.
     * Washington DC: 2 tiles, 18.3 + 20.4 MB.
     */
    static final java.util.Map<String, Long> MEASURED_BYTES;
    static {
        final java.util.Map<String, Long> m = new java.util.HashMap<>();
        m.put("DE", 526_000_000L);
        m.put("DC", 39_000_000L);
        MEASURED_BYTES = java.util.Collections.unmodifiableMap(m);
    }

    /** What a state of {@code tiles} tiles will weigh, bytes: never below what was measured. */
    static long sizeOf(String code, int tiles) {
        final Long known = MEASURED_BYTES.get(code);
        return Math.max(tiles * TILE_BYTES, known == null ? 0 : known);
    }
    /** Space to keep free beyond the download itself. */
    static final long SPARE_BYTES = 200L * 1024 * 1024;

    /** The service has no ground for this tile (open ocean, outside the coverage). */
    static final class NoGround extends IOException {
        NoGround(String m) {
            super(m);
        }
    }

    /** Gets one grid of a box into a file, or throws. {@link #abort()} makes a fetch in flight fail fast. */
    interface Fetcher {
        void fetch(String workspace, String coverage, double[] box, File into) throws IOException;

        void abort();
    }

    public interface Listener {
        /** Something changed; read {@link #snapshot()}. Any thread. */
        void onGroundChanged();
    }

    /** One state as the pane shows it. */
    public static final class Row {
        public final String code, name;
        public final int tilesTotal, tilesDone;
        /** On the device now, bytes: whole tiles only. */
        public final long bytes;
        /** What the whole state will weigh, bytes. */
        public final long estimate;
        public final boolean wanted;

        Row(String code, String name, int total, int done, long bytes, long estimate, boolean wanted) {
            this.code = code;
            this.name = name;
            this.tilesTotal = total;
            this.tilesDone = done;
            this.bytes = bytes;
            this.estimate = estimate;
            this.wanted = wanted;
        }

        public boolean complete() {
            return wanted && tilesDone >= tilesTotal;
        }
    }

    public static final class Snapshot {
        public final List<Row> rows;
        /** The last trouble, in words, or null. Cleared by the next tile that arrives. */
        public final String error;
        /** True while the download is waiting to retry after trouble (no signal, server down). */
        public final boolean waiting;
        /** True while a download is running or waiting. */
        public final boolean busy;

        Snapshot(List<Row> rows, String error, boolean waiting, boolean busy) {
            this.rows = rows;
            this.error = error;
            this.waiting = waiting;
            this.busy = busy;
        }

        public Row row(String code) {
            for (Row r : rows)
                if (r.code.equals(code))
                    return r;
            return null;
        }
    }

    private final File root, tiles, markers;
    private final Fetcher fetcher;
    private final StateOutlines outlines;
    private final long[] backoffMs;
    private final Object lock = new Object();

    private volatile Listener listener;
    private volatile Snapshot snapshot = new Snapshot(Collections.<Row>emptyList(), null, false, false);
    private Thread worker;
    private boolean stopping;
    private String error;
    private boolean waiting;

    OfflineGround(File root, Fetcher fetcher, StateOutlines outlines, long[] backoffMs) {
        this.root = root;
        this.tiles = new File(root, "tiles");
        this.markers = new File(root, "states");
        this.fetcher = fetcher;
        this.outlines = outlines;
        this.backoffMs = backoffMs;
    }

    /** The service, the way the plugin always reaches it. */
    static OfflineGround open(File root, StateOutlines outlines) {
        return new OfflineGround(root, new HttpFetcher(), outlines, new long[] { 5000, 15000, 30000, 60000 });
    }

    /** The plugin's way in: the outlines shipped in the APK, the files under {@code root}. */
    public static OfflineGround open(File root, java.io.InputStream outlinesJson) throws IOException {
        try {
            return open(root, StateOutlines.read(outlinesJson));
        } catch (org.json.JSONException ex) {
            throw new IOException("state outlines: " + ex.getMessage());
        }
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public Snapshot snapshot() {
        return snapshot;
    }

    File tilesDir() {
        return tiles;
    }

    // ---- the operator's actions -------------------------------------------------------

    /** What a state will weigh, bytes, from its tile count. Shown before the download starts. */
    public long estimate(String code) {
        final StateOutlines.State s = outlines.byCode(code);
        return s == null ? 0 : sizeOf(code, outlines.tilesOf(s).size());
    }

    /** The reason a download cannot start, in words, or null when it can. */
    public String whyNot(String code) {
        final StateOutlines.State s = outlines.byCode(code);
        if (s == null)
            return "Not a state in the lower 48";
        final Row cur = snapshot.row(code);
        long need = estimate(code);
        if (cur != null)
            need -= cur.bytes;
        root.mkdirs();
        final long free = root.getUsableSpace();
        if (free > 0 && free < need + SPARE_BYTES)
            return "Not enough space: " + size(need) + " needed, " + size(Math.max(0, free - SPARE_BYTES)) + " free";
        return null;
    }

    /** Wants the state and starts fetching. A state already wanted just goes on. */
    public synchronized String start(String code) {
        final String why = whyNot(code);
        if (why != null)
            return why;
        if (!markers.isDirectory() && !markers.mkdirs())
            return "Could not make the offline ground folder";
        try {
            final File m = new File(markers, code);
            if (!m.exists() && !m.createNewFile())
                return "Could not save the choice";
        } catch (IOException ex) {
            return "Could not save the choice: " + ex.getMessage();
        }
        error = null;
        ensureWorker();
        publish();
        return null;
    }

    /** After a restart: carries on with every wanted state that is not whole yet. */
    public synchronized void resume() {
        for (Row r : snapshotNow().rows)
            if (r.wanted && !r.complete()) {
                ensureWorker();
                break;
            }
        publish();
    }

    /** Stops any fetch, forgets the state and removes the tiles no other wanted state needs. */
    public void delete(final String code) {
        if (code == null || outlines.byCode(code) == null)
            return;
        final File m = new File(markers, code);
        synchronized (this) {
            m.delete();
            stopWorkerLocked();
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                joinWorker(15000);
                final Set<String> keep = wantedTileKeys();
                final StateOutlines.State s = outlines.byCode(code);
                if (s != null)
                    for (int[] t : outlines.tilesOf(s))
                        if (!keep.contains(Tiles.key(t[0], t[1])))
                            deleteTree(Stitch.tileDir(tiles, t[0], t[1]));
                synchronized (OfflineGround.this) {
                    error = null;
                    stopping = false;
                    resume();
                    publish();
                }
            }
        }, "FireCast-ground-delete").start();
    }

    /** Ends the worker for good (plugin stop). The markers stay, so the next start resumes. */
    public void stop() {
        synchronized (this) {
            stopWorkerLocked();
            listener = null;
        }
        joinWorker(2000);
    }

    // ---- the worker -------------------------------------------------------------------

    private void ensureWorker() {
        if (worker != null && worker.isAlive())
            return;
        stopping = false;
        final Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                work();
            }
        }, "FireCast-ground");
        t.setDaemon(true);
        worker = t;
        t.start();
    }

    private void stopWorkerLocked() {
        stopping = true;
        fetcher.abort();
        final Thread t = worker;
        if (t != null)
            t.interrupt();
    }

    private void joinWorker(long ms) {
        final Thread t;
        synchronized (this) {
            t = worker;
        }
        if (t == null || t == Thread.currentThread())
            return;
        try {
            t.join(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private boolean stopped() {
        synchronized (this) {
            return stopping || Thread.currentThread() != worker;
        }
    }

    /** The service sent a grid that does not read. Trying again may help once or twice, never forever. */
    static final class BadGrid extends IOException {
        BadGrid(String m) {
            super(m);
        }
    }

    /** Bad grids in a row after which the download stops and tells the operator, instead of retrying for ever. */
    static final int MAX_BAD_IN_A_ROW = 5;

    private void work() {
        cleanTemp(tiles);
        int fails = 0, bad = 0;
        boolean gaveUp = false;
        while (!gaveUp && !stopped()) {
            final int[] next = nextTile();
            if (next == null) {
                // Nothing left. A state may have been added since the look above, so look again
                // under the lock that start() takes; only then is it safe to let the worker go.
                synchronized (this) {
                    if (stopping || Thread.currentThread() != worker || nextTile() == null) {
                        waiting = false;
                        if (worker == Thread.currentThread())
                            worker = null;
                        break;
                    }
                }
                continue;
            }
            try {
                fetchTile(next[0], next[1]);
                fails = 0;
                bad = 0;
                synchronized (this) {
                    error = null;
                    waiting = false;
                }
                publish();
            } catch (IOException | RuntimeException ex) {
                if (stopped())
                    break;
                fails++;
                bad = ex instanceof BadGrid ? bad + 1 : 0;
                gaveUp = bad >= MAX_BAD_IN_A_ROW;
                synchronized (this) {
                    error = gaveUp ? "The service keeps sending a grid that does not read. Stopped. Tap Download to try again."
                            : message(ex);
                    waiting = !gaveUp;
                }
                publish();
                if (gaveUp)
                    break;
                try {
                    Thread.sleep(backoffMs[Math.min(fails - 1, backoffMs.length - 1)]);
                } catch (InterruptedException e) {
                    break;
                }
            } catch (OutOfMemoryError oom) {
                synchronized (this) {
                    error = "Out of memory while reading a grid. Stopped. Tap Download to try again.";
                    waiting = false;
                }
                gaveUp = true;
                publish();
            }
        }
        synchronized (this) {
            waiting = false;
            if (worker == Thread.currentThread())
                worker = null;
        }
        publish();
    }

    private static String message(Exception ex) {
        final String m = ex.getMessage();
        return m == null || m.isEmpty() ? ex.getClass().getSimpleName() : m;
    }

    /** The first tile, of any wanted state, that is not whole yet; null when all are. */
    private int[] nextTile() {
        for (String code : wantedCodes()) {
            final StateOutlines.State s = outlines.byCode(code);
            if (s == null)
                continue;
            for (int[] t : outlines.tilesOf(s))
                if (Stitch.state(tiles, t[0], t[1]) == Stitch.MISSING)
                    return t;
        }
        return null;
    }

    private void fetchTile(int row, int col) throws IOException {
        final File dir = Stitch.tileDir(tiles, row, col);
        if (!dir.isDirectory() && !dir.mkdirs())
            throw new IOException("Could not make " + dir.getName());
        if (tiles.getUsableSpace() < 64L * 1024 * 1024)
            throw new IOException("Not enough free space on the device");
        final double[] box = Tiles.requestBox(row, col);
        for (int i = 0; i < Stitch.GRIDS.length; i++) {
            if (stopped())
                throw new IOException("stopped");
            final File f = new File(dir, Stitch.GRIDS[i]);
            // A grid that arrived whole before a restart is kept: only what is missing is fetched.
            if (f.isFile() && f.length() >= 1000)
                continue;
            try {
                fetcher.fetch(Grids.workspace(Stitch.GRIDS[i]), Grids.coverage(Stitch.GRIDS[i]), box, f);
            } catch (NoGround none) {
                if (i != 0)
                    throw none;
                // The first grid is the fuel: no fuel here means no ground here, so the tile is done and empty.
                deleteTree(dir);
                dir.mkdirs();
                new File(dir, Stitch.EMPTY).createNewFile();
                return;
            }
            try {
                Landscape.parse(f);
            } catch (Exception bad) {
                f.delete();
                throw new BadGrid("The service sent a grid that does not read: " + message(bad));
            } catch (OutOfMemoryError oom) {
                f.delete();
                throw new BadGrid("The service sent a grid that is too big to read");
            }
        }
        if (!new File(dir, Stitch.OK).createNewFile())
            throw new IOException("Could not finish tile " + dir.getName());
    }

    // ---- what is on disk --------------------------------------------------------------

    private List<String> wantedCodes() {
        final TreeSet<String> out = new TreeSet<>();
        final String[] names = markers.list();
        if (names != null)
            for (String n : names)
                if (outlines.byCode(n) != null)
                    out.add(n);
        return new ArrayList<>(out);
    }

    private Set<String> wantedTileKeys() {
        final Set<String> keys = new HashSet<>();
        for (String code : wantedCodes()) {
            final StateOutlines.State s = outlines.byCode(code);
            if (s != null)
                for (int[] t : outlines.tilesOf(s))
                    keys.add(Tiles.key(t[0], t[1]));
        }
        return keys;
    }

    /** Every state with how much of it is on the device, read off the disk now. */
    Snapshot snapshotNow() {
        final Set<String> wanted = new HashSet<>(wantedCodes());
        final List<Row> rows = new ArrayList<>();
        for (StateOutlines.State s : outlines.states) {
            final List<int[]> ts = outlines.tilesOf(s);
            final boolean w = wanted.contains(s.code);
            int done = 0;
            long bytes = 0;
            if (w)
                for (int[] t : ts) {
                    if (Stitch.state(tiles, t[0], t[1]) == Stitch.MISSING)
                        continue;
                    done++;
                    final File[] fs = Stitch.tileDir(tiles, t[0], t[1]).listFiles();
                    if (fs != null)
                        for (File f : fs)
                            bytes += f.length();
                }
            rows.add(new Row(s.code, s.name, ts.size(), done, bytes, sizeOf(s.code, ts.size()), w));
        }
        final boolean busy;
        final String err;
        final boolean wait;
        synchronized (this) {
            busy = worker != null && worker.isAlive();
            err = error;
            wait = waiting;
        }
        return new Snapshot(rows, err, wait, busy);
    }

    private void publish() {
        snapshot = snapshotNow();
        final Listener l = listener;
        if (l != null)
            l.onGroundChanged();
    }

    /** Reads the outlines' tile sets and the disk once, off the main thread, so the first look at the pane is ready. */
    public void warm() {
        final Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                publish();
            }
        }, "FireCast-ground-scan");
        t.setDaemon(true);
        t.start();
    }

    // ---- helpers ----------------------------------------------------------------------

    public static String size(long bytes) {
        if (bytes >= 1_000_000_000L)
            return String.format(java.util.Locale.US, "%.1f GB", bytes / 1e9);
        return String.format(java.util.Locale.US, "%d MB", Math.round(bytes / 1e6));
    }

    private static void cleanTemp(File dir) {
        final File[] fs = dir.listFiles();
        if (fs == null)
            return;
        for (File f : fs) {
            if (f.isDirectory())
                cleanTemp(f);
            else if (f.getName().endsWith(".tmp"))
                f.delete();
        }
    }

    private static void deleteTree(File f) {
        // The markers go first: a tile half deleted must never still read as whole.
        new File(f, Stitch.OK).delete();
        new File(f, Stitch.EMPTY).delete();
        final File[] kids = f.listFiles();
        if (kids != null)
            for (File k : kids)
                deleteTree(k);
        f.delete();
    }

    /** The eight grids and where the service keeps each. */
    static final class Grids {
        static String coverage(String file) {
            switch (file) {
                case "fuel.tif":
                    return Landscape.FUEL;
                case "slope.tif":
                    return Landscape.SLOPE;
                case "aspect.tif":
                    return Landscape.ASPECT;
                case "evt.tif":
                    return Landscape.EVT;
                case "cc.tif":
                    return Landscape.CC;
                case "ch.tif":
                    return Landscape.CH;
                case "cbh.tif":
                    return Landscape.CBH;
                default:
                    return Landscape.CBD;
            }
        }

        static String workspace(String file) {
            return file.equals("slope.tif") || file.equals("aspect.tif") ? "conus_topo" : "conus_2024";
        }
    }

    /** The WCS GetCoverage that {@link Landscape} already uses, one tile, into a file by temp and rename. */
    static final class HttpFetcher implements Fetcher {
        private volatile HttpURLConnection current;

        /**
         * What an answer means. Only 400 and 404 say the service has no ground for the box (the
         * tile is then empty for good). Busy, blocked or rate-limited answers (403, 408, 429, 5xx)
         * are trouble that passes: the download waits and tries the tile again.
         */
        static void check(int code) throws IOException {
            if (code == 200)
                return;
            if (code == 400 || code == 404)
                throw new NoGround("LANDFIRE has no ground there (" + code + ")");
            throw new IOException("LANDFIRE answered " + code);
        }

        @Override
        public void fetch(String workspace, String coverage, double[] box, File into) throws IOException {
            final String url = Landscape.coverageUrl(workspace, coverage, box[0], box[1], box[2], box[3]);
            final HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            current = c;
            c.setConnectTimeout(20000);
            c.setReadTimeout(60000);
            c.setRequestProperty("User-Agent", "FireCast (ATAK plugin)");
            final File tmp = new File(into.getPath() + ".tmp");
            try {
                final int code = c.getResponseCode();
                if (!"https".equals(c.getURL().getProtocol()))
                    throw new IOException("not https");
                check(code);
                final InputStream in = c.getInputStream();
                final FileOutputStream out = new FileOutputStream(tmp);
                try {
                    final byte[] buf = new byte[65536];
                    long total = 0;
                    int r;
                    while ((r = in.read(buf)) > 0) {
                        total += r;
                        if (total > 8L * 1024 * 1024)
                            throw new IOException("LANDFIRE grid over 8 MB");
                        out.write(buf, 0, r);
                    }
                } finally {
                    out.close();
                    in.close();
                }
                if (!tmp.renameTo(into)) {
                    into.delete();
                    if (!tmp.renameTo(into))
                        throw new IOException("could not keep the grid");
                }
            } finally {
                tmp.delete();
                c.disconnect();
                current = null;
            }
        }

        @Override
        public void abort() {
            final HttpURLConnection c = current;
            if (c != null)
                c.disconnect();
        }
    }
}
