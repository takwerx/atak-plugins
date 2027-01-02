package com.atakmap.android.atmosphere.overlay;

import android.content.Context;
import android.content.SharedPreferences;

import com.atakmap.android.atmosphere.compat.MapCompat;
import com.atakmap.android.atmosphere.compat.ScaleBar;
import com.atakmap.android.atmosphere.data.GaugeFavorites;
import com.atakmap.android.atmosphere.data.Nwps;
import com.atakmap.android.atmosphere.net.EgressPolicy;
import com.atakmap.android.atmosphere.net.Http;
import com.atakmap.android.atmosphere.units.UnitSystem;
import com.atakmap.android.maps.MapView;
import com.atakmap.coremap.log.Log;
import com.atakmap.coremap.maps.coords.GeoCalculations;
import com.atakmap.coremap.maps.coords.GeoPoint;
import com.atakmap.map.layer.feature.AttributeSet;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * River gauges around the operator, colored by flood category the way
 * water.noaa.gov colors them.
 *
 * <p>The gauges come from the National Water Prediction Service ({@link Nwps}), which
 * answers a box with every gauge in it and each one's latest observation and
 * forecast, so the whole layer is one request. Scoped by distance around the
 * operator or the middle of the map, the way the station layer is, with the same
 * two controls.
 *
 * <p>Most of what a gauge says is about the gauge, not the water: in California
 * half have no flood stages defined and a tenth are not current. The symbol says
 * which, in the service's own colors, and the record says it in words -- a gauge
 * that is not current is never drawn as "no flooding".
 */
public final class GaugeOverlay {

    private static final String TAG = "AtmosphereGauges";

    public static final String LAYER_ID = "gauges";
    public static final String HOST = Nwps.HOST;
    private static final String NAME = "River Gauges";

    private static final String PREF_ON = "weather.layer.gauges.on";
    private static final String PREF_MILES = "weather.layer.gauges.miles";
    private static final String PREF_UNITS = "weather.units";

    /** Most gauges report every fifteen minutes; asking more often gains nothing. */
    private static final long POLL_MS = 15 * 60 * 1000L;
    private static final long REFRESH_MS = 60 * 1000L;
    /** How long the map must sit still before a move is acted on. */
    private static final long SETTLE_MS = 600L;

    /** What the distance buttons offer, in miles. */
    public static final int[] RADII = { 25, 50, 100, 250 };
    private static final int DEFAULT_MILES = 100;

    /** The legend, in the order water.noaa.gov lists it. */
    public static final String[] LEGEND = { Nwps.MAJOR, Nwps.MODERATE, Nwps.MINOR,
            Nwps.ACTION, Nwps.NO_FLOODING, Nwps.NOT_DEFINED, Nwps.LOW_THRESHOLD,
            Nwps.OBS_NOT_CURRENT, Nwps.OUT_OF_SERVICE };

    /** Every gauge the box returned. */
    public static final int SHOW_ALL = 0;
    /** At action stage or worse. */
    public static final int SHOW_HIGH = 1;
    /** Only the starred ones. */
    public static final int SHOW_FAVORITES = 2;
    private static final String PREF_SHOW = "weather.layer.gauges.show";
    private static final String PREF_GATE = "weather.layer.gauges.gate";
    private static final String PREF_LABEL_GATE = "weather.layer.gauges.labelgate";
    private static final String PREF_LABELS = "weather.layer.gauges.labels";
    /** No gate: drawn at every zoom. */
    public static final double ALWAYS_GATE = Double.MAX_VALUE;
    /** The labels start at a scale bar of about thirty miles. */
    private static final double DEFAULT_LABEL_BIG = 30d;
    private static final double FINEST = 0d;

    public interface Listener {
        void onGaugesStatus(String message);

        void onGaugesDrawn(int drawn, int total, int flooding);

        /** The map moved: anything ordered by distance needs reordering. */
        void onOriginMoved();
    }

    private final MapView mapView;
    private final EgressPolicy egress;
    private final AtmosphereFeatures features;
    private final GaugeIcons icons;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private Listener listener;
    private boolean started, on, inFlight;
    private int generation;
    private long lastPoll;
    private int miles;
    private volatile Origin source = Origin.MAP_CENTER;
    private int show;
    private boolean labels;
    /** Coarsest meters per pixel at which each still draws. */
    private double gate, labelGate;
    /** Whether the pills are on the icons as drawn right now. */
    private boolean labelsWanted;
    private final GaugeFavorites favorites;
    private List<Nwps.Gauge> gauges = new ArrayList<>();
    /** Where the gauges currently on the map were asked for. */
    private GeoPoint fetchedFrom;

    private final Runnable autoPoll = new Runnable() {
        @Override
        public void run() {
            refresh(true);
            mapView.postDelayed(this, POLL_MS);
        }
    };

    public GaugeOverlay(MapView mapView, Context pluginContext, EgressPolicy egress) {
        this.mapView = mapView;
        this.egress = egress;
        this.features = new AtmosphereFeatures(mapView, pluginContext, TAG, NAME,
                "gauges.sqlite", "gauges", false);
        this.icons = new GaugeIcons(
                pluginContext.getResources().getDisplayMetrics().density);
        final SharedPreferences p = MapCompat.prefs();
        miles = p == null ? DEFAULT_MILES : p.getInt(PREF_MILES, DEFAULT_MILES);
        show = p == null ? SHOW_ALL : p.getInt(PREF_SHOW, SHOW_ALL);
        labels = p == null || p.getBoolean(PREF_LABELS, true);
        gate = storedGate(p, PREF_GATE, ALWAYS_GATE);
        labelGate = storedGate(p, PREF_LABEL_GATE, gsdForBig(DEFAULT_LABEL_BIG));
        favorites = new GaugeFavorites(mapView.getContext());
    }

    public static boolean isAlways(double gate) {
        return !(gate < 1e12);
    }

    public double gate() {
        return gate;
    }

    public double labelGate() {
        return labelGate;
    }

    public void setGate(double metersPerPixel) {
        if (gate == metersPerPixel)
            return;
        gate = metersPerPixel;
        remember(PREF_GATE, metersPerPixel);
        redraw();
    }

    public void setLabelGate(double metersPerPixel) {
        if (labelGate == metersPerPixel)
            return;
        labelGate = metersPerPixel;
        remember(PREF_LABEL_GATE, metersPerPixel);
        applyLabelBand();
    }

    public boolean hasLabels() {
        return labels;
    }

    public void setLabels(boolean value) {
        if (labels == value)
            return;
        labels = value;
        final SharedPreferences p = MapCompat.prefs();
        if (p != null)
            p.edit().putBoolean(PREF_LABELS, value).apply();
        applyLabelBand();
    }

    private static void remember(String key, double metersPerPixel) {
        final SharedPreferences p = MapCompat.prefs();
        if (p != null)
            p.edit().putFloat(key, (float) Math.min(metersPerPixel, Float.MAX_VALUE)).apply();
    }

    private static double storedGate(SharedPreferences p, String key, double fallback) {
        if (p == null)
            return fallback;
        try {
            return p.getFloat(key, (float) Math.min(fallback, Float.MAX_VALUE));
        } catch (ClassCastException oldFormat) {
            p.edit().remove(key).apply();
            return fallback;
        }
    }

    /** A scale-bar distance as a map resolution, against this device's own bar. */
    public double gsdForBig(double big) {
        return ScaleBar.bigToMeters(big) / barPixels();
    }

    public double barPixels() {
        return ScaleBar.barPixels(mapView);
    }

    public boolean drawingNow(double gate) {
        return ScaleBar.within(resolution(), gate);
    }

    public double resolution() {
        return ScaleBar.resolution(mapView);
    }

    /** Put the pills on or take them off, if the zoom has crossed the line. */
    private boolean applyLabelBand() {
        final boolean wanted = labels && drawingNow(labelGate);
        if (wanted == labelsWanted)
            return false;
        labelsWanted = wanted;
        redraw();
        return true;
    }

    public int show() {
        return show;
    }

    public void setShow(int value) {
        if (show == value)
            return;
        show = value;
        final SharedPreferences p = MapCompat.prefs();
        if (p != null)
            p.edit().putInt(PREF_SHOW, value).apply();
        redraw();
    }

    /**
     * Whether a gauge passes the map's filter. Public so the list asks the same
     * question; a filter on one surface is a filter the other disagrees with.
     */
    public boolean passes(int show, Nwps.Gauge g) {
        if (show == SHOW_FAVORITES)
            return favorites.contains(g.lid);
        if (show == SHOW_HIGH)
            return Nwps.severity(g.category()) >= Nwps.severity(Nwps.ACTION);
        return true;
    }

    public boolean isFavorite(Nwps.Gauge g) {
        return g != null && favorites.contains(g.lid);
    }

    /** @return true if the gauge is starred afterwards */
    public boolean toggleFavorite(Nwps.Gauge g) {
        final boolean now = favorites.toggle(g.lid);
        if (show == SHOW_FAVORITES)
            redraw();
        return now;
    }

    private void redraw() {
        if (!on)
            return;
        final int mine = generation;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                rebuild(mine);
            }
        });
    }

    /** The legend's color for a category, for the pane's swatches. */
    public static int legendColor(String category) {
        return GaugeIcons.color(category);
    }

    public void setListener(Listener l) {
        listener = l;
    }

    public void start() {
        started = true;
        features.attach();
        labelsWanted = labels && drawingNow(labelGate);
        mapView.addOnMapMovedListener(moved);
        final SharedPreferences p = MapCompat.prefs();
        if (p != null && p.getBoolean(PREF_ON, false) && egress.isLayerEnabled(LAYER_ID))
            setOn(true);
    }

    public void stop() {
        started = false;
        on = false;
        generation++;
        mapView.removeCallbacks(autoPoll);
        mapView.removeCallbacks(settled);
        mapView.removeOnMapMovedListener(moved);
        worker.shutdownNow();
        features.detach();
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
        mapView.removeCallbacks(autoPoll);
        generation++;
        inFlight = false;
        if (value) {
            // Everything, every time the layer comes on: a filter left on from
            // last time is a map with holes in it and no sign why (operator,
            // 2026-09-26, "when you turn it on it should default to All").
            if (show != SHOW_ALL) {
                show = SHOW_ALL;
                if (p != null)
                    p.edit().putInt(PREF_SHOW, SHOW_ALL).apply();
            }
            refresh(true);
            mapView.postDelayed(autoPoll, POLL_MS);
        } else {
            gauges = new ArrayList<>();
            fetchedFrom = null;
            clearOffMain();
            status("");
            drawn(0, 0, 0);
        }
    }

    /** How far out gauges are asked for, in miles. */
    public int miles() {
        return miles;
    }

    public void setMiles(int value) {
        if (miles == value)
            return;
        miles = value;
        fetchedFrom = null;
        final SharedPreferences p = MapCompat.prefs();
        if (p != null)
            p.edit().putInt(PREF_MILES, value).apply();
        refresh(true);
    }

    /** Measure from the pane's point; see {@link Origin}. */
    public void setOrigin(Origin origin) {
        source = origin == null ? Origin.MAP_CENTER : origin;
        fetchedFrom = null;
    }

    /** The pane's point moved to another place or kind: ask around the new one. */
    public void originChanged() {
        fetchedFrom = null;
        refresh(true);
    }

    /** Where the radius is measured from. */
    public Origin originSource() {
        return source;
    }

    /** The gauges currently held, for a list that must agree with the map. */
    public List<Nwps.Gauge> gauges() {
        return new ArrayList<>(gauges);
    }

    /** Where distances are measured from right now: the operator, or the map. */
    public GeoPoint originPoint() {
        return origin();
    }

    private GeoPoint origin() {
        final GeoPoint p = source.point();
        return p != null && p.isValid() ? p : null;
    }

    /** Ask NWPS for the gauges in the box around the origin. */
    public void refresh(boolean force) {
        if (!on || !started || inFlight)
            return;
        final long now = System.currentTimeMillis();
        if (!force && now - lastPoll < REFRESH_MS)
            return;
        final GeoPoint from = origin();
        if (from == null) {
            status(source.self() ? "No position yet \u2014 pick Map center at the top, or wait for a fix"
                    : "No point to measure from yet \u2014 pick one at the top");
            return;
        }
        lastPoll = now;
        inFlight = true;
        fetchedFrom = from;
        final int mine = generation;
        if (gauges.isEmpty())
            status("Getting gauges…");
        final Map<String, String> headers = new HashMap<>();
        headers.put("Accept", "application/json");
        // Rounded the way every other outbound coordinate is rounded; the box is
        // miles across, so a coarser center loses nothing.
        final String url = Nwps.boxUrl(Double.parseDouble(egress.latitude(from)),
                Double.parseDouble(egress.longitude(from)), miles);
        Http.get(url, egress.userAgent(), headers, new Http.Callback() {
            @Override
            public void onSuccess(final String body) {
                if (mine != generation || !on) {
                    inFlight = false;
                    return;
                }
                worker.execute(new Runnable() {
                    @Override
                    public void run() {
                        gauges = Nwps.parse(body);
                        inFlight = false;
                        rebuild(mine);
                    }
                });
            }

            @Override
            public void onFailure(final String error) {
                inFlight = false;
                if (mine != generation || !on)
                    return;
                Log.w(TAG, "gauge fetch failed: " + error);
                status("Could not reach the gauge service");
            }
        });
    }

    /** Draw what is held. Worker thread only: it composes icons and writes the store. */
    private void rebuild(int mine) {
        if (mine != generation || !on)
            return;
        final long began = android.os.SystemClock.elapsedRealtime();
        final List<Nwps.Gauge> held = gauges;
        final long now = System.currentTimeMillis();
        final UnitSystem system = units();
        final boolean withLabels = labelsWanted;
        final double[] view = viewBounds();
        {
            final java.util.Set<String> labeled = new java.util.HashSet<>();
            if (withLabels)
                for (Nwps.Gauge b : held)
                    if (onScreen(b, view))
                        labeled.add(b.lid);
            lastLabeled = labeled;
        }
        // ATAK rounds a set's limit to a whole zoom level and goes by the map zoom, not
        // the bar. So it always draws, and past the limit nothing is written (ops #3176).
        final double maxGsd = 100_000d;
        final List<AtmosphereFeatures.Drawn> drawn = new ArrayList<>();
        int flooding = 0;
        for (Nwps.Gauge g : held) {
            if (!passes(show, g))
                continue;
            final String category = g.category();
            final int color = GaugeIcons.color(category);
            if (Nwps.severity(category) >= Nwps.severity(Nwps.ACTION))
                flooding++;
            // A label is composed only for a gauge on screen: each is a PNG encode
            // and a file write, and the box holds hundreds.
            final AtmosphereFeatures.Drawn d;
            if (withLabels && onScreen(g, view)) {
                final GaugeIcons.Composed c = icons.labeled(color,
                        pillReading(g, system), g.name);
                if (c == null)
                    continue;
                d = new AtmosphereFeatures.Drawn(Nwps.label(category), g.name,
                        AtmosphereFeatures.point(g.latitude, g.longitude),
                        AtmosphereFeatures.icon(c.uri, c.width, c.height, c.offsetX,
                                c.offsetY),
                        attrs(g, now, system), maxGsd, FINEST);
            } else {
                final String uri = icons.uri(color);
                if (uri == null)
                    continue;
                d = new AtmosphereFeatures.Drawn(Nwps.label(category), g.name,
                        AtmosphereFeatures.point(g.latitude, g.longitude),
                        AtmosphereFeatures.icon(uri, GaugeIcons.SIZE_DP, GaugeIcons.SIZE_DP),
                        attrs(g, now, system), maxGsd, FINEST);
            }
            // The set is the category, so Overlay Manager lists "Minor flooding" on
            // its own and ATAK's own switches work on one at a time.
            drawn.add(d);
        }
        if (mine != generation || !on)
            return;
        final boolean shown = drawingNow(gate);
        wasShown = shown;
        features.rewrite(shown ? drawn : new ArrayList<AtmosphereFeatures.Drawn>());
        final int n = drawn.size();
        final int total = held.size();
        final int high = flooding;
        mapView.post(new Runnable() {
            @Override
            public void run() {
                if (mine != generation || !on)
                    return;
                status("");
                drawn(n, total, high);
            }
        });
        Log.d(TAG, String.format(Locale.US,
                "drew %d of %d gauges within %d mi of %s, %d at or above action stage, took %d ms",
                n, total, miles, source.logWords(), high,
                android.os.SystemClock.elapsedRealtime() - began));
    }

    /**
     * The record a tap shows, in the order it is worth reading: what the water is
     * doing, then the numbers, then whose gauge it is.
     */
    public static List<String[]> describe(Nwps.Gauge g, UnitSystem system, long now) {
        final List<String[]> out = new ArrayList<>();
        final Nwps.Reading o = g.observed;
        row(out, "Status", o.category.isEmpty() && !o.any() ? "No observation"
                : Nwps.label(o.category));
        row(out, "Stage", stage(o.stage, system));
        row(out, "Flow", flow(o.flow, system));
        row(out, "Observed", when(o.at, now));
        final Nwps.Reading f = g.forecast;
        if (f.any()) {
            final StringBuilder b = new StringBuilder();
            append(b, stage(f.stage, system));
            append(b, flow(f.flow, system));
            if (!f.category.isEmpty())
                append(b, Nwps.label(f.category));
            if (f.at > 0)
                append(b, "at " + clock(f.at));
            row(out, "Forecast", b.toString());
        } else if (Nwps.FCST_NOT_CURRENT.equals(f.category)) {
            row(out, "Forecast", "Not current");
        }
        row(out, "Forecast office", g.wfo);
        row(out, "River forecast center", g.rfc);
        row(out, "State", g.state);
        row(out, "Gauge id", g.lid);
        row(out, "Hydrograph", "https://water.noaa.gov/gauges/" + g.lid);
        row(out, "Position", String.format(Locale.US, "%.5f, %.5f", g.latitude, g.longitude));
        return out;
    }

    private static void row(List<String[]> out, String label, String value) {
        if (value != null && !value.isEmpty())
            out.add(new String[] { label, value });
    }

    private static void append(StringBuilder b, String s) {
        if (s == null || s.isEmpty())
            return;
        if (b.length() > 0)
            b.append("  ·  ");
        b.append(s);
    }

    /** A stage to the hundredth, in feet or meters: the gauge reads to that. */
    public static String stage(double feet, UnitSystem system) {
        if (Double.isNaN(feet))
            return "";
        if (system == UnitSystem.METRIC)
            return String.format(Locale.US, "%.2f m", feet * 0.3048);
        return String.format(Locale.US, "%.2f ft", feet);
    }

    /** A flow in whole cubic feet per second, or cubic meters. */
    public static String flow(double kcfs, UnitSystem system) {
        if (Double.isNaN(kcfs))
            return "";
        if (system == UnitSystem.METRIC)
            return String.format(Locale.US, "%,.0f m³/s", kcfs * 28.316847);
        return String.format(Locale.US, "%,.0f cfs", kcfs * 1000.0);
    }

    private static String when(long at, long now) {
        if (at <= 0)
            return "";
        final double hours = (now - at) / 3_600_000.0;
        final String ago;
        if (hours < 1.5)
            ago = Math.max(1, Math.round(hours * 60)) + " minutes ago";
        else if (hours < 48)
            ago = Math.round(hours) + " hours ago";
        else
            ago = Math.round(hours / 24) + " days ago";
        return ago + ", " + clock(at);
    }

    private static String clock(long at) {
        return com.atakmap.android.atmosphere.units.Clock.format("EEE MMM d, h:mm a")
                .format(new java.util.Date(at));
    }

    private AttributeSet attrs(Nwps.Gauge g, long now, UnitSystem system) {
        final AttributeSet a = new AttributeSet();
        put(a, "Gauge", g.name);
        // Plumbing: the details button routes a gauge to its page (hydrograph).
        put(a, "_gaugeId", g.lid);
        final StringBuilder text = new StringBuilder();
        for (String[] r : describe(g, system, now)) {
            put(a, r[0], r[1]);
            if (text.length() > 0)
                text.append('\n');
            text.append(r[0]).append(": ").append(r[1]);
        }
        // The details pane sorts what it is given; this keeps the order above.
        put(a, "_details", text.toString());
        return a;
    }

    private static void put(AttributeSet a, String key, String value) {
        if (value != null && !value.trim().isEmpty())
            a.setAttribute(key, value.trim());
    }

    private static UnitSystem units() {
        final SharedPreferences p = MapCompat.prefs();
        return UnitSystem.fromName(p == null ? null : p.getString(PREF_UNITS, null),
                UnitSystem.IMPERIAL);
    }

    /**
     * Ask again when the map has been moved somewhere else: only when the box is
     * around the map, and only past a third of the radius.
     */
    private void followMapCenter() {
        if (!source.followsMap() || inFlight)
            return;
        final GeoPoint now = origin();
        if (now == null)
            return;
        if (fetchedFrom != null
                && GeoCalculations.distanceTo(fetchedFrom, now) / 1609.344 < miles / 3.0)
            return;
        refresh(true);
    }

    /** "2.84 ft · 16 cfs", or what the gauge says about itself when it has no number. */
    private static String pillReading(Nwps.Gauge g, UnitSystem system) {
        final StringBuilder b = new StringBuilder();
        append(b, stage(g.observed.stage, system));
        append(b, flow(g.observed.flow, system));
        if (b.length() == 0)
            return Nwps.label(g.category());
        if (Nwps.severity(g.category()) >= Nwps.severity(Nwps.ACTION))
            append(b, Nwps.label(g.category()));
        return b.toString();
    }


    /** The ids that carried a label at the last rebuild, so a pan that changes none of them is not a rewrite. */
    private java.util.Set<String> lastLabeled = new java.util.HashSet<>();

    /**
     * Whether the set of items that would carry a label differs from the last
     * rebuild. A tap makes ATAK nudge the map, the settle fires, and a redraw
     * rewrote the store under the radial before it opened -- the operator's
     * "I click and nothing happens" (2026-09-26). A pan that leaves the same
     * items on screen is not a reason to rewrite.
     */
    private boolean labeledSetChanged() {
        final double[] view = viewBounds();
        final java.util.Set<String> now = new java.util.HashSet<>();
        for (Nwps.Gauge b : gauges)
            if (onScreen(b, view))
                now.add(b.lid);
        return !now.equals(lastLabeled);
    }

    private double[] viewBounds() {
        try {
            final com.atakmap.coremap.maps.coords.GeoBounds b = mapView.getBounds();
            if (b == null)
                return null;
            final double s = b.getSouth(), w = b.getWest(), n = b.getNorth(), e = b.getEast();
            if (Double.isNaN(s) || Double.isNaN(w) || Double.isNaN(n) || Double.isNaN(e))
                return null;
            final double padLat = Math.abs(n - s) / 2.0, padLon = Math.abs(e - w) / 2.0;
            return new double[] { s - padLat, w - padLon, n + padLat, e + padLon };
        } catch (Exception noBounds) {
            return null;
        }
    }

    private static boolean onScreen(Nwps.Gauge g, double[] view) {
        if (view == null)
            return true;
        return g.latitude >= view[0] && g.latitude <= view[2]
                && g.longitude >= view[1] && g.longitude <= view[3];
    }

    private volatile boolean wasShown;

    private final Runnable settled = new Runnable() {
        @Override
        public void run() {
            if (!on)
                return;
            final boolean crossed = applyLabelBand();
            followMapCenter();
            // Which gauges are on screen decides which carry a label; once.
            if (!crossed && (drawingNow(gate) != wasShown
                    || (labelsWanted && labeledSetChanged())))
                redraw();
            final Listener l = listener;
            if (l != null)
                l.onOriginMoved();
        }
    };

    private final com.atakmap.map.AtakMapView.OnMapMovedListener moved =
            new com.atakmap.map.AtakMapView.OnMapMovedListener() {
                @Override
                public void onMapMoved(com.atakmap.map.AtakMapView v, boolean animate) {
                    // GL thread. Nothing is touched here but the callback queue.
                    mapView.removeCallbacks(settled);
                    mapView.postDelayed(settled, SETTLE_MS);
                    mapView.postDelayed(settled, ScaleBar.TERRAIN_SETTLE_MS);
                }
            };

    private void clearOffMain() {
        worker.execute(new Runnable() {
            @Override
            public void run() {
                features.clear();
            }
        });
    }

    private void status(String message) {
        final Listener l = listener;
        if (l != null)
            l.onGaugesStatus(message);
    }

    private void drawn(int n, int total, int flooding) {
        final Listener l = listener;
        if (l != null)
            l.onGaugesDrawn(n, total, flooding);
    }
}
