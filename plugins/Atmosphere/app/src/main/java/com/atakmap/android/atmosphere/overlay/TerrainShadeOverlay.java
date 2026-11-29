package com.atakmap.android.atmosphere.overlay;

import android.content.SharedPreferences;
import android.graphics.Bitmap;

import com.atakmap.android.atmosphere.astro.Light;
import com.atakmap.android.atmosphere.astro.Shade;
import com.atakmap.android.atmosphere.compat.MapCompat;
import com.atakmap.android.atmosphere.units.Clock;
import com.atakmap.android.maps.MapView;
import com.atakmap.coremap.log.Log;
import com.atakmap.coremap.maps.coords.GeoBounds;
import com.atakmap.coremap.maps.coords.GeoPoint;
import com.atakmap.map.AtakMapView;
import com.atakmap.map.elevation.ElevationData;
import com.atakmap.map.elevation.ElevationManager;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

/**
 * Terrain Shade: the ground the terrain hides from the sun, now or at a time the
 * operator moves to on the slider (operator, 2026-11-28: "forecast shade on the
 * ground from the sun since we have terrain data ... time and a slider for time").
 * ATAK's own Illumination darkens the whole map by time of day and shades no terrain.
 *
 * <p>All on the device: the sun from {@link Light}, the heights from ATAK's elevation
 * data for the view padded on every side (a ridge just off screen still casts into
 * it), the shade from {@link Shade}, drawn as one translucent picture on the map
 * surface. Nothing is fetched and nothing about the device is sent. A device with no
 * elevation data for the view says so instead of drawing everything lit.
 *
 * <p>Recomputed when the map settles and when the slider moves; the switch is kept
 * across a restart, the time is not (it opens on now).
 */
public final class TerrainShadeOverlay {
    private static final String TAG = "AtmosphereShade";
    public static final String NAME = "Terrain Shade";
    private static final String PREF_ON = "weather.layer.shade.on";
    private static final long MOVE_SETTLE_MS = 700L;
    /** The widest view shaded, degrees of longitude: about 55 mi at 35 N. */
    private static final double MAX_SPAN = 1.0;
    /** Cells across the padded grid at most; the long side. */
    private static final int CELLS = 240;
    /**
     * No cell finer than this, meters: ATAK's elevation is about 30 m and whole
     * meters, and finer cells turned its terraces into stripes (2026-11-28).
     */
    private static final double MIN_CELL_M = 30;
    private static final double PAD = 0.3;
    /** The shade's darkest: near-black at 75%; the map still reads through. */
    private static final int SHADE_RGB = 0x000010;
    /** Darker than first built: at 55% it vanished on the green terrain map (2026-11-28). */
    private static final int SHADE_MAX_ALPHA = 190;
    /** Slider steps: 15 minutes over the next 24 hours. */
    public static final int STEP_MIN = 15;
    public static final int MAX_STEPS = 24 * 60 / STEP_MIN;

    public interface Listener {
        void onStatus(String status);
    }

    private final MapView mapView;
    private final RasterLayer layer = new RasterLayer(NAME);
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private Listener listener;
    private String lastStatus = "";
    private boolean started, on;
    private volatile int steps;
    private volatile int generation;

    private final Runnable moveSettled = new Runnable() {
        @Override
        public void run() {
            if (on)
                compute();
        }
    };

    private final AtakMapView.OnMapMovedListener moved = new AtakMapView.OnMapMovedListener() {
        @Override
        public void onMapMoved(AtakMapView v, boolean animate) {
            // GL thread: post and coalesce, touch nothing here.
            mapView.removeCallbacks(moveSettled);
            mapView.postDelayed(moveSettled, MOVE_SETTLE_MS);
        }
    };

    public TerrainShadeOverlay(MapView mapView) {
        this.mapView = mapView;
    }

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
        if (p != null && p.getBoolean(PREF_ON, false))
            setOn(true);
    }

    public void stop() {
        if (!started)
            return;
        started = false;
        on = false;
        generation++;
        mapView.removeOnMapMovedListener(moved);
        mapView.removeCallbacks(moveSettled);
        worker.shutdownNow();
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
            p.edit().putBoolean(PREF_ON, value).apply();
        generation++;
        mapView.removeCallbacks(moveSettled);
        if (value) {
            layer.setVisible(true);
            mapView.addOnMapMovedListener(moved);
            compute();
        } else {
            mapView.removeOnMapMovedListener(moved);
            layer.clear();
            layer.setVisible(false);
            status("");
        }
    }

    /** Called when the pane opens: the view may have moved while it was closed. */
    public void refresh() {
        if (on)
            compute();
    }

    /** Slider position: steps of {@link #STEP_MIN} minutes from now. */
    public int steps() {
        return steps;
    }

    public void setSteps(int value) {
        final int v = Math.max(0, Math.min(MAX_STEPS, value));
        if (v == steps)
            return;
        steps = v;
        if (on)
            compute();
    }

    /** The time the slider names, rounded down to the quarter hour past now. */
    public long time() {
        return System.currentTimeMillis() + steps * STEP_MIN * 60_000L;
    }

    /** "Now" or "3:45 PM, in 2 h 15 min" for the slider's label. */
    public String timeLabel() {
        if (steps == 0)
            return "Now";
        final int min = steps * STEP_MIN;
        final String when = Clock.format("EEE h:mm a").format(new Date(time()));
        final int hr = min / 60, mm = min % 60;
        return when + ", in " + (hr > 0 ? hr + " h" + (mm > 0 ? " " : "") : "")
                + (mm > 0 ? mm + " min" : "");
    }

    private void compute() {
        final GeoBounds b = mapView.getBounds();
        if (b == null)
            return;
        final double n = b.getNorth(), s = b.getSouth(), w = b.getWest(), e = b.getEast();
        if (Double.isNaN(n) || Double.isNaN(s) || Double.isNaN(w) || Double.isNaN(e) || e <= w
                || n <= s)
            return;
        if (e - w > MAX_SPAN || n - s > MAX_SPAN) {
            layer.clear();
            status("Zoom in to see terrain shade: it is worked out for a view about 50 mi"
                    + " across or closer.");
            return;
        }
        final double pw = (e - w) * PAD, ph = (n - s) * PAD;
        final double gw = w - pw, ge = e + pw, gs = Math.max(-85, s - ph), gn = Math.min(85, n + ph);
        final long when = time();
        final int mine = ++generation;
        status("Working out the shade…");
        try {
            worker.execute(new Runnable() {
                @Override
                public void run() {
                    work(gw, gs, ge, gn, when, mine);
                }
            });
        } catch (RejectedExecutionException stopped) {
            Log.d(TAG, "layer stopped, work dropped");
        }
    }

    private void work(double w, double s, double e, double n, long when, int mine) {
        final double midLat = (n + s) / 2, midLon = (w + e) / 2;
        final double mPerDegLat = 111_320d;
        final double mPerDegLon = 111_320d * Math.cos(Math.toRadians(midLat));
        final double widthM = (e - w) * mPerDegLon, heightM = (n - s) * mPerDegLat;
        final int longCells = (int) Math.max(16, Math.min(CELLS,
                Math.max(widthM, heightM) / MIN_CELL_M));
        final int cw, ch;
        if (widthM >= heightM) {
            cw = longCells;
            ch = Math.max(8, (int) Math.round(longCells * heightM / widthM));
        } else {
            ch = longCells;
            cw = Math.max(8, (int) Math.round(longCells * widthM / heightM));
        }
        final List<GeoPoint> pts = new ArrayList<>(cw * ch);
        for (int r = 0; r < ch; r++) {
            final double lat = n - (r + 0.5) * (n - s) / ch;
            for (int c = 0; c < cw; c++)
                pts.add(new GeoPoint(lat, w + (c + 0.5) * (e - w) / cw));
        }
        final double[] z = new double[pts.size()];
        java.util.Arrays.fill(z, Double.NaN);
        final long t0 = System.currentTimeMillis();
        try {
            final ElevationManager.QueryParameters q = new ElevationManager.QueryParameters();
            q.interpolate = true;
            final ElevationData.Hints hints = new ElevationData.Hints();
            hints.interpolate = true;
            hints.preferSpeed = true;
            hints.bounds = new GeoBounds(n, w, s, e);
            hints.resolution = Math.max(widthM / cw, heightM / ch);
            ElevationManager.getElevation(pts.iterator(), z, q, hints);
        } catch (RuntimeException ex) {
            Log.w(TAG, "elevation query failed", ex);
        }
        if (mine != generation)
            return;
        int have = 0;
        for (double v : z)
            if (!Double.isNaN(v))
                have++;
        // Smoothed before slopes are taken: the data's whole-meter steps otherwise
        // draw as stripes across every slope.
        Shade.smooth(z, cw, ch, 2);
        final double sunAlt = Light.sunAltitude(when, midLat, midLon);
        final double sunAz = Light.sunAzimuth(when, midLat, midLon);
        final byte[] shade = Shade.compute(z, cw, ch, widthM / cw, heightM / ch, sunAz, sunAlt);
        Log.d(TAG, "grid " + cw + "x" + ch + ", heights for " + have + " of " + z.length
                + ", sun " + Math.round(sunAz) + "/" + Math.round(sunAlt) + ", "
                + (System.currentTimeMillis() - t0) + " ms");
        final String line;
        final Bitmap bmp;
        if (sunAlt <= 0) {
            bmp = null;
            line = sunDownLine(when, midLat, midLon);
        } else if (have < z.length / 10) {
            bmp = null;
            line = "This device has no elevation data for this area, so no shade can be"
                    + " worked out here.";
        } else {
            bmp = picture(Shade.light(z, cw, ch, widthM / cw, heightM / ch, sunAz, sunAlt,
                    shade), cw, ch);
            line = statusLine(when, sunAz, sunAlt, Shade.shadedShare(shade), have < z.length);
        }
        final GeoBounds where = new GeoBounds(n, w, s, e);
        mapView.post(new Runnable() {
            @Override
            public void run() {
                if (!on || mine != generation)
                    return;
                if (bmp == null)
                    layer.clear();
                else
                    layer.setImage(bmp, where);
                status(line);
            }
        });
    }

    /**
     * Graded: full sun is clear, a slope turned partly away is lightly shaded, ground
     * behind a ridge or facing away gets the darkest. Square-root eased, so gentle
     * slopes stay clear and the shade reads as terrain, not as a block.
     */
    private static Bitmap picture(float[] light, int w, int h) {
        final int[] px = new int[w * h];
        for (int i = 0; i < px.length; i++) {
            final float l = light[i];
            if (Float.isNaN(l)) {
                px[i] = 0;
                continue;
            }
            final double dark = Math.sqrt(1 - l);
            final int a = (int) Math.round(SHADE_MAX_ALPHA * dark);
            px[i] = a <= 8 ? 0 : (a << 24) | SHADE_RGB;
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888);
    }

    /** "The sun is down until 6:32 AM": the next minute it clears the horizon. */
    private String sunDownLine(long when, double lat, double lon) {
        long t = when;
        for (int i = 0; i < 24 * 12; i++) {
            t += 5 * 60_000L;
            if (Light.sunAltitude(t, lat, lon) > 0)
                return (Math.abs(when - System.currentTimeMillis()) < STEP_MIN * 60_000L ? "Now"
                        : Clock.format("EEE h:mm a").format(new Date(when)))
                        + ": the sun is down until "
                        + Clock.format("h:mm a").format(new Date(t))
                        + ". Move the slider to daytime to see the shade.";
        }
        return "The sun is down. Move the slider to daytime to see the shade.";
    }

    /** The status line for one picture, named by that picture's own time. */
    private String statusLine(long when, double az, double alt, double share, boolean gaps) {
        final StringBuilder b = new StringBuilder();
        b.append(Math.abs(when - System.currentTimeMillis()) < STEP_MIN * 60_000L ? "Now"
                : Clock.format("EEE h:mm a").format(new Date(when))).append(": ");
        if (alt <= 0) {
            b.append("the sun is down; everything is in shade.");
        } else {
            b.append(String.format(Locale.US, "sun %s, %d° up; about %d%% of this"
                    + " view is in the terrain's shade.", Shade.compass(az),
                    Math.round(alt), Math.round(share * 100)));
        }
        if (gaps)
            b.append(" Some of the view has no elevation data and is drawn lit.");
        return b.toString();
    }

    private void status(String s) {
        lastStatus = s == null ? "" : s;
        if (listener != null)
            listener.onStatus(lastStatus);
    }
}
