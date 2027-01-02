package com.atakmap.android.atmosphere.overlay;

import android.content.SharedPreferences;
import android.graphics.Bitmap;

import com.atakmap.android.atmosphere.compat.MapCompat;
import com.atakmap.android.atmosphere.net.EgressPolicy;
import com.atakmap.android.atmosphere.net.Http;
import com.atakmap.android.maps.MapView;
import com.atakmap.coremap.log.Log;
import com.atakmap.coremap.maps.coords.GeoBounds;
import com.atakmap.map.AtakMapView;

import java.util.Locale;

/**
 * One picture of the map's neighborhood from a map server, drawn on the map
 * surface: the view padded to twice its span, capped, asked for at up to 1024
 * pixels on the long side in plain lon/lat so it lands on a quad, and asked
 * again when the view leaves that box, zooms well in or out of it, or the
 * picture is half an hour old. The subclass names the request and the words.
 * Used for the snow analysis and the sea surface temperature; the radar, wind
 * and smoke layers are time-scrubbed and keep their own.
 */
public abstract class ImageOverlay {

    private static final long POLL_MS = 30 * 60 * 1000L;
    private static final long MOVE_SETTLE_MS = 700L;
    private static final int MAX_PX = 1024;
    private static final int MAX_RETRIES = 2;
    private static final long RETRY_MS = 3000L;
    /**
     * After the quick tries, slower ones. On 2027-01-01 NOAA's picture server failed
     * about three requests in four for hours, and a layer that stopped after three
     * tries stayed empty until the next poll.
     */
    private static final int MAX_SLOW_RETRIES = 8;
    private static final long SLOW_RETRY_MS = 30_000L;
    /** How long a server that failed is passed over where the layer has a second one. */
    private static final long SERVER_REST_MS = 10 * 60 * 1000L;

    public interface Listener {
        void onStatus(String status);
    }

    protected final MapView mapView;
    protected final EgressPolicy egress;
    private final RasterLayer layer;
    private final String tag, layerId, prefOn;
    private Listener listener;
    private boolean started, on;
    private int generation;
    private GeoBounds region;
    private long fetchedAt;
    private String pendingKey;
    /** Failed answers in a row for the picture being asked for; reset by a success. */
    private int failures;
    /** Until when the layer's second server is asked first. */
    private long serverDownUntil;

    private final Runnable moveSettled = new Runnable() {
        @Override
        public void run() {
            if (on)
                ensureRegion(false);
        }
    };

    private final AtakMapView.OnMapMovedListener moved = new AtakMapView.OnMapMovedListener() {
        @Override
        public void onMapMoved(AtakMapView v, boolean animate) {
            // GL thread: post and coalesce. The picture is on the map surface and
            // moves with the map by itself.
            mapView.removeCallbacks(moveSettled);
            mapView.postDelayed(moveSettled, MOVE_SETTLE_MS);
        }
    };

    private final Runnable autoPoll = new Runnable() {
        @Override
        public void run() {
            if (!on || !started)
                return;
            ensureRegion(true);
            mapView.postDelayed(this, pollMs());
        }
    };

    /**
     * One more try after a failed answer. The flood map server answers roughly one
     * request in six with HTTP 500 and the retry works (measured 2026-09-26, from
     * the Studio and from the phone), so a failure is not left on the status line
     * until the next map move or the half-hour poll.
     */
    private final Runnable retry = new Runnable() {
        @Override
        public void run() {
            if (on && started)
                ensureRegion(true);
        }
    };

    protected ImageOverlay(MapView mapView, EgressPolicy egress, String tag, String layerId,
            String name) {
        this.mapView = mapView;
        this.egress = egress;
        this.tag = tag;
        this.layerId = layerId;
        this.prefOn = "weather.layer." + layerId + ".on";
        this.layer = new RasterLayer(name);
    }

    /** The picture of this box at this many pixels. */
    protected abstract String url(double west, double south, double east, double north, int px, int py);

    /** "snow analysis", for the status line. */
    protected abstract String noun();

    /** What the status says once the picture is up. */
    protected abstract String shown();

    /**
     * How opaque the picture is drawn, 0-255. An analysis that covers every pixel
     * of water or snow would otherwise hide the base map under it; the sea surface
     * temperature drew as a solid yellow sheet with no coastline (2026-09-26).
     */
    protected int alpha() {
        return 255;
    }

    /** How often the picture is asked for again while on; half an hour unless the layer moves faster. */
    protected long pollMs() {
        return POLL_MS;
    }

    /**
     * The picture as it arrived, before it is drawn: a layer whose server's colors
     * say the wrong thing repaints them here (lightning). Runs on the main thread,
     * once per picture. Return the same bitmap or a new one; the old is not reused.
     */
    protected Bitmap repaint(Bitmap picture) {
        return picture;
    }

    /**
     * More pictures of the same box at the same size, asked for once the picture is
     * in, to fill what its server left out; null for none (the default). Main thread,
     * once per picture, after {@link #repaint}.
     */
    protected String[] fillUrls(Bitmap picture, double west, double south, double east, double north, int px,
            int py) {
        return null;
    }

    /**
     * The picture with the fill pictures worked in, all of them in hand and the same
     * size as it. Main thread. Return it, or a new bitmap.
     */
    protected Bitmap fill(Bitmap picture, Bitmap[] fills) {
        return picture;
    }

    /**
     * Asks for one picture, the main one or a fill, and answers on main. One GET by
     * default; Rain Totals builds its past radar from the relay's tiles here.
     */
    protected void getPicture(String url, Http.BitmapCallback callback) {
        Http.getBitmap(url, egress.userAgent(), callback);
    }

    /**
     * The same picture from a second server, for when the first does not answer: what
     * {@link #getPicture} is asked for next, or null when there is no second server
     * (the default). The answer is drawn as it comes, with no repaint and no fill.
     */
    protected String backupUrl(double west, double south, double east, double north, int px, int py) {
        return null;
    }

    /** What the status says once the second server's picture is up. */
    protected String backupShown() {
        return shown();
    }

    /** A fill picture could not be had; the server's picture stays as it came. */
    protected void fillFailed() {
    }

    /** What the status says while the fill pictures come. */
    protected String fillingWords() {
        return "Getting the " + noun() + "…";
    }

    /** The widest box asked for, degrees; a wider view is cropped around its center. */
    protected double maxSpanLon() {
        return 40;
    }

    protected double maxSpanLat() {
        return 30;
    }

    /**
     * Where the server has a picture at all, degrees. The request box is cut to it
     * and the picture placed over the cut box, so the two agree: cutting the box
     * inside the URL alone stretched a satellite frame rendered from 10.9 N over a
     * region that began at 4.6 N (XCover, 2026-09-27).
     */
    protected double coverWest() {
        return -180;
    }

    protected double coverEast() {
        return 180;
    }

    protected double coverSouth() {
        return -85;
    }

    protected double coverNorth() {
        return 85;
    }

    /**
     * A view wider than this, in degrees, is told to zoom in rather than shown a
     * picture of its middle. The default is the whole world. A layer whose server
     * draws nothing past a scale, the way the flood extent draws nothing coarser
     * than 1:400,000, sets this to its widest request, so the picture always
     * covers the view it is drawn under.
     */
    protected double zoomInSpanLon() {
        return 355;
    }

    /**
     * The subclass changed what it asks for -- another horizon, another product --
     * so the picture up is the wrong one: drop it and ask for the view again.
     */
    protected void reask() {
        if (!on)
            return;
        mapView.removeCallbacks(moveSettled);
        mapView.removeCallbacks(retry);
        generation++;
        pendingKey = null;
        failures = 0;
        region = null;
        layer.clear();
        ensureRegion(true);
    }

    /** The last line said, so a pane built after the layer spoke still hears it. */
    private String lastStatus = "";

    /**
     * The pane's ear. The overlays start with the plugin and the pane is built when
     * it is first shown, so the line a layer said at start -- "Zoom in to see the
     * flooded ground" -- was said to nobody and the block opened blank (XCover,
     * 2026-09-27). A new listener is told the last line at once.
     */
    public void setListener(Listener l) {
        listener = l;
        if (l != null && on && !lastStatus.isEmpty())
            l.onStatus(lastStatus);
    }

    public void start() {
        if (started)
            return;
        started = true;
        GLRasterLayer.register();
        mapView.addLayer(MapView.RenderStack.MAP_SURFACE_OVERLAYS, layer);
        layer.setVisible(false);
        final SharedPreferences p = MapCompat.prefs();
        if (p != null && p.getBoolean(prefOn, false) && egress.isLayerEnabled(layerId))
            setOn(true);
    }

    public void stop() {
        if (!started)
            return;
        started = false;
        on = false;
        mapView.removeOnMapMovedListener(moved);
        mapView.removeCallbacks(moveSettled);
        mapView.removeCallbacks(autoPoll);
        mapView.removeCallbacks(retry);
        generation++;
        layer.clear();
        mapView.removeLayer(MapView.RenderStack.MAP_SURFACE_OVERLAYS, layer);
        GLRasterLayer.unregister();
    }

    public boolean isOn() {
        return on;
    }

    public void setOn(boolean value) {
        if (!started || on == value)
            return;
        on = value;
        final SharedPreferences p = MapCompat.prefs();
        if (p != null)
            p.edit().putBoolean(prefOn, value).apply();
        mapView.removeCallbacks(autoPoll);
        mapView.removeCallbacks(moveSettled);
        mapView.removeCallbacks(retry);
        generation++;
        pendingKey = null;
        failures = 0;
        if (value) {
            layer.setVisible(true);
            mapView.addOnMapMovedListener(moved);
            ensureRegion(true);
            mapView.postDelayed(autoPoll, pollMs());
        } else {
            mapView.removeOnMapMovedListener(moved);
            layer.clear();
            layer.setVisible(false);
            region = null;
            status("");
        }
    }

    /** Called when the pane opens: a stale picture is asked for again. */
    public void refresh(boolean force) {
        if (on)
            ensureRegion(force);
    }

    private void ensureRegion(boolean force) {
        final GeoBounds bounds = mapView.getBounds();
        if (bounds == null)
            return;
        final boolean wholeWorld = Double.isNaN(bounds.getNorth()) || Double.isNaN(bounds.getSouth())
                || Double.isNaN(bounds.getEast()) || Double.isNaN(bounds.getWest())
                || bounds.getEast() <= bounds.getWest()
                || bounds.getEast() - bounds.getWest() >= zoomInSpanLon();
        if (wholeWorld) {
            region = null;
            layer.clear();
            status("Zoom in to see the " + noun());
            return;
        }
        double w = bounds.getWest(), e = bounds.getEast(), s = bounds.getSouth(), n = bounds.getNorth();
        final boolean stale = System.currentTimeMillis() - fetchedAt > pollMs();
        boolean refetch = force || stale || region == null || !contains(region, bounds);
        if (!refetch) {
            final double viewSpan = e - w, regionSpan = region.getEast() - region.getWest();
            refetch = viewSpan < regionSpan / 3.5 || viewSpan > regionSpan * 1.2;
        }
        if (!refetch)
            return;
        final double maxLon = maxSpanLon(), maxLat = maxSpanLat();
        if (e - w > maxLon) {
            final double c = (e + w) / 2;
            w = c - maxLon / 2;
            e = c + maxLon / 2;
        }
        if (n - s > maxLat) {
            final double c = (n + s) / 2;
            s = c - maxLat / 2;
            n = c + maxLat / 2;
        }
        final double padX = Math.min((e - w) * 0.5, Math.max(0, (maxLon - (e - w)) / 2));
        final double padY = Math.min((n - s) * 0.5, Math.max(0, (maxLat - (n - s)) / 2));
        final double rw = Math.max(coverWest(), w - padX), re = Math.min(coverEast(), e + padX);
        final double rs = Math.max(coverSouth(), s - padY), rn = Math.min(coverNorth(), n + padY);
        if (re <= rw || rn <= rs) {
            region = null;
            layer.clear();
            status("No " + noun() + " for this area");
            return;
        }
        final GeoBounds r = new GeoBounds(rn, rw, rs, re);
        // Pixels follow the degrees: the picture is a plain lon/lat quad.
        int px = MAX_PX, py = (int) Math.round(MAX_PX * (rn - rs) / (re - rw));
        if (py > MAX_PX) {
            px = (int) Math.round(MAX_PX * (re - rw) / (rn - rs));
            py = MAX_PX;
        }
        final String key = String.format(Locale.US, "%.3f,%.3f,%.3f,%.3f", rw, rs, re, rn);
        if (key.equals(pendingKey))
            return;
        pendingKey = key;
        final int mine = generation;
        final int wide = px, high = py;
        status("Getting the " + noun() + "…");
        final String backup = backupUrl(rw, rs, re, rn, px, py);
        if (backup != null && System.currentTimeMillis() < serverDownUntil) {
            getBackup(backup, null, key, mine, r);
            return;
        }
        getPicture(url(rw, rs, re, rn, px, py), new Http.BitmapCallback() {
            @Override
            public void onSuccess(Bitmap bitmap) {
                if (key.equals(pendingKey))
                    pendingKey = null;
                if (mine != generation || !on || bitmap == null)
                    return;
                region = r;
                fetchedAt = System.currentTimeMillis();
                failures = 0;
                final String size = bitmap.getWidth() + "x" + bitmap.getHeight();
                final Bitmap painted = repaint(bitmap);
                final String[] more = painted == null ? null : fillUrls(painted, rw, rs, re, rn, wide, high);
                Log.d(tag, "picture " + size + " for " + key);
                if (more == null || more.length == 0) {
                    layer.setImage(translucent(painted, alpha()), r);
                    status(shown());
                    return;
                }
                // The server's picture goes up at once, holes and all, and is
                // replaced once the fill pictures are in.
                layer.setImage(translucent(painted.copy(Bitmap.Config.ARGB_8888, false), alpha()), r);
                status(fillingWords());
                fetchFills(painted, more, new Bitmap[more.length], 0, mine, r);
            }

            @Override
            public void onFailure(String error) {
                if (mine != generation || !on || backup == null || !key.equals(pendingKey)) {
                    failed(error, key, mine);
                    return;
                }
                Log.w(tag, "picture failed (" + error + "), asking the second server");
                serverDownUntil = System.currentTimeMillis() + SERVER_REST_MS;
                getBackup(backup, error, key, mine, r);
            }
        });
    }

    /** The second server's picture; {@code error} is why the first was left, null when it was not asked. */
    private void getBackup(String url, final String error, final String key, final int mine, final GeoBounds r) {
        getPicture(url, new Http.BitmapCallback() {
            @Override
            public void onSuccess(Bitmap bitmap) {
                if (mine != generation || !on || bitmap == null || !key.equals(pendingKey)) {
                    // The map moved on, or the layer went off, while this one came.
                    if (bitmap != null)
                        bitmap.recycle();
                    return;
                }
                pendingKey = null;
                region = r;
                fetchedAt = System.currentTimeMillis();
                failures = 0;
                layer.setImage(translucent(bitmap, alpha()), r);
                Log.d(tag, "picture from the second server for " + key);
                status(backupShown());
            }

            @Override
            public void onFailure(String second) {
                Log.w(tag, "the second server failed too (" + second + ")");
                // Only for the picture still wanted: one the map moved past says nothing
                // about the server, and the first one is no better for it.
                if (mine == generation && key.equals(pendingKey))
                    serverDownUntil = 0;
                failed(error == null ? second : error, key, mine);
            }
        });
    }

    /** No picture: a few quick tries, then slow ones, then the next poll or map move. */
    private void failed(String error, String key, int mine) {
        final boolean current = key.equals(pendingKey);
        if (current)
            pendingKey = null;
        if (mine != generation || !on || !current)
            return;
        failures++;
        if (failures > MAX_RETRIES + MAX_SLOW_RETRIES) {
            status(capitalize(noun()) + ": " + error);
            return;
        }
        final boolean quick = failures <= MAX_RETRIES;
        final long wait = quick ? RETRY_MS * failures : SLOW_RETRY_MS;
        Log.w(tag, "picture failed (" + error + "), retry " + failures + " in " + wait + " ms");
        status(quick ? "Getting the " + noun() + "… (trying again)"
                : capitalize(noun()) + ": " + error + ". Trying again every 30 seconds.");
        mapView.removeCallbacks(retry);
        mapView.postDelayed(retry, wait);
    }

    /**
     * The fill pictures, one at a time and in order (a server that keeps an archive
     * turns away fast askers), then worked into the picture. A failure leaves the
     * server's picture up as it came.
     */
    private void fetchFills(final Bitmap picture, final String[] urls, final Bitmap[] got, final int i,
            final int mine, final GeoBounds r) {
        if (i == urls.length) {
            final Bitmap done = fill(picture, got);
            for (Bitmap b : got)
                if (b != null && b != done)
                    b.recycle();
            if (done != picture)
                picture.recycle();
            layer.setImage(translucent(done, alpha()), r);
            Log.d(tag, "filled from " + urls.length + " more pictures");
            status(shown());
            return;
        }
        getPicture(urls[i], new Http.BitmapCallback() {
            @Override
            public void onSuccess(Bitmap b) {
                if (mine != generation || !on || region != r) {
                    if (b != null)
                        b.recycle();
                    return;
                }
                got[i] = b;
                fetchFills(picture, urls, got, i + 1, mine, r);
            }

            @Override
            public void onFailure(String error) {
                if (mine != generation || !on || region != r)
                    return;
                Log.w(tag, "fill picture " + (i + 1) + " of " + urls.length + " failed (" + error + ")");
                fillFailed();
                status(shown());
            }
        });
    }

    /** The same picture at the given opacity, or the picture itself when opaque. */
    private static Bitmap translucent(Bitmap src, int alpha) {
        if (alpha >= 255 || src == null)
            return src;
        final Bitmap out = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        final android.graphics.Canvas c = new android.graphics.Canvas(out);
        final android.graphics.Paint p = new android.graphics.Paint();
        p.setAlpha(Math.max(0, alpha));
        c.drawBitmap(src, 0, 0, p);
        src.recycle();
        return out;
    }

    private static boolean contains(GeoBounds outer, GeoBounds inner) {
        return inner.getWest() >= outer.getWest() && inner.getEast() <= outer.getEast()
                && inner.getSouth() >= outer.getSouth() && inner.getNorth() <= outer.getNorth();
    }

    private static String capitalize(String s) {
        return s == null || s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private void status(String s) {
        lastStatus = s == null ? "" : s;
        if (listener != null)
            listener.onStatus(lastStatus);
    }
}
