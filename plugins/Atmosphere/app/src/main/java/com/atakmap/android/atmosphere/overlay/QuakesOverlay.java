package com.atakmap.android.atmosphere.overlay;

import android.content.Context;

import android.content.SharedPreferences;

import com.atakmap.android.atmosphere.compat.GeneratedFiles;
import com.atakmap.android.atmosphere.compat.MapCompat;
import com.atakmap.coremap.maps.coords.GeoPoint;
import com.atakmap.android.atmosphere.data.Plates;
import com.atakmap.android.atmosphere.data.Quakes;
import com.atakmap.android.atmosphere.net.EgressPolicy;
import com.atakmap.android.maps.MapView;
import com.atakmap.coremap.maps.assets.Icon;
import com.atakmap.map.layer.feature.AttributeSet;
import com.atakmap.map.layer.feature.geometry.Geometry;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Earthquakes on the map, the way USGS draws them: a circle sized by magnitude and
 * colored by age, the magnitude in the pill on every one, and for the largest, the
 * ShakeMap's intensity contours with their Roman numerals, on a switch of their own. The day row picks the
 * feed (past day, week or month); a second row picks the smallest magnitude shown.
 *
 * <p>One national feed every five minutes, then for up to five of the largest quakes
 * of M4.5 or more that have a ShakeMap, the event's detail and its contours. Nothing
 * about the phone leaves. In Atmosphere rather than a plugin of its own (operator,
 * 2026-10-11: "another plugin for earthquakes ... does not seem like enough").
 */
public final class QuakesOverlay extends OutlookOverlay {

    public static final String LAYER_ID = "quakes";
    public static final String HOST = Quakes.HOST;
    private static final String TAG = "AtmosphereQuakes";
    private static final String SHAKING = "Shaking (ShakeMap)";
    private static final int MAX_SHAKEMAPS = 5;
    private static final double SHAKEMAP_MIN_MAG = 4.5;
    private static final double LABEL_MIN_MAG = -10;
    /** Plate names draw out to a globe view: meters per pixel. */
    private static final double PLATE_LABEL_MAX_RES = 40_000;

    /** The plates sub-layer's own preference; the layer's data never leaves the APK. */
    private static final String PREF_PLATES = "weather.layer.quakes.plates.on";

    /** How the collision zones are drawn while the plates are on. */
    private static final String PREF_ZONES = "weather.layer.quakes.plates.zones";

    /** Collision zones as a translucent fill inside a solid edge. The old behavior. */
    public static final int ZONES_FILLED = 0;
    /** Collision zones as a dashed edge with nothing over the map inside it. */
    public static final int ZONES_DASHED = 1;
    /** Collision zones not drawn at all; the boundary lines stay. */
    public static final int ZONES_OFF = 2;

    /** Pixels per bit of the collision zone dash, and the stipple itself. */
    private static final int ZONE_DASH_FACTOR = 3;
    private static final short ZONE_DASH_PATTERN = (short) 0xF0F0;

    /** The key. */
    public static final String[][] LEGEND = {
            { "Past hour", String.valueOf(Quakes.AGE_COLORS[0]) },
            { "Past day", String.valueOf(Quakes.AGE_COLORS[1]) },
            { "Past week", String.valueOf(Quakes.AGE_COLORS[2]) },
            { "Older", String.valueOf(Quakes.AGE_COLORS[3]) },
            { "Circle size: magnitude", "0" } };

    private static final String PREF_SHAKING = "weather.layer." + LAYER_ID + ".shaking";

    /** The plates key, shown while the sub-layer is on. */
    public static final String[][] PLATES_LEGEND;
    static {
        PLATES_LEGEND = new String[Plates.CLASSES.length + 2][];
        for (int i = 0; i < Plates.CLASSES.length; i++)
            PLATES_LEGEND[i] = new String[] { Plates.label(Plates.CLASSES[i]),
                    String.valueOf(Plates.color(Plates.CLASSES[i])) };
        PLATES_LEGEND[Plates.CLASSES.length] =
                new String[] { "Plate outline", String.valueOf(Plates.OUTLINE_COLOR | 0xFF000000) };
        PLATES_LEGEND[Plates.CLASSES.length + 1] =
                new String[] { "Collision zone: plates crumpling into mountains",
                        String.valueOf(Plates.OROGEN_STROKE | 0xFF000000) };
    }

    /**
     * The plates key for a zone mode: the collision zone row is dropped when no
     * collision zone is on the map, so the key never explains a color that is not there.
     */
    public static String[][] platesLegend(int zones) {
        if (zones != ZONES_OFF)
            return PLATES_LEGEND;
        final String[][] out = new String[PLATES_LEGEND.length - 1][];
        System.arraycopy(PLATES_LEGEND, 0, out, 0, out.length);
        return out;
    }

    private final DotIcons icons;
    private final Context pluginContext;
    private final List<String> chain = new CopyOnWriteArrayList<>();
    private volatile int window = 2;

    /**
     * USGS PAGER per quake id, kept across polls: a quake's details page gains the
     * section once its pager.xml has come (operator, 2026-11-28, holding the PAGER
     * one-pager of the Manhattan Beach M5.1). Asked again only after PAGER_MS, so a
     * five-minute poll does not fetch five 28 KB files each time on FirstNet.
     */
    private final java.util.Map<String, Quakes.Pager> pagers = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, Long> pagerAsked = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, String> detailToId = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.Map<String, String[]> pagerToId = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long PAGER_MS = 30 * 60 * 1000L;
    /** Quake ids whose detail document should also bring the ShakeMap rings. */
    private final java.util.Set<String> contoursFor = java.util.Collections.newSetFromMap(
            new java.util.concurrent.ConcurrentHashMap<String, Boolean>());
    /** At most this many PAGER quakes beyond the ShakeMap five, largest first. */
    private static final int MAX_PAGERS = 10;
    /** The bundled model, read once on the worker the first time it is drawn. */
    private volatile List<Area> plateAreas;

    public QuakesOverlay(MapView mapView, Context pluginContext, EgressPolicy egress) {
        super(mapView, pluginContext, egress, TAG, LAYER_ID, "Earthquakes");
        this.pluginContext = pluginContext;
        icons = new DotIcons(GeneratedFiles.icons("dots"));
        window = day();
        chain.add(Quakes.url(window));
    }

    /** Whether the plate boundaries are drawn under the quakes. Off on a new install. */
    public boolean platesOn() {
        final SharedPreferences p = MapCompat.prefs();
        return p != null && p.getBoolean(PREF_PLATES, false);
    }

    /** Turns the plate boundaries on or off; redrawn from what is held, no request. */
    public void setPlatesOn(boolean value) {
        if (value == platesOn())
            return;
        final SharedPreferences p = MapCompat.prefs();
        if (p != null)
            p.edit().putBoolean(PREF_PLATES, value).apply();
        redraw();
    }

    /**
     * How the collision zones are drawn: {@link #ZONES_FILLED}, {@link #ZONES_DASHED}
     * or {@link #ZONES_OFF}. Dashed on a new install: the outline still says where the
     * zone is without the fill hiding the ground inside it.
     */
    public int zones() {
        final SharedPreferences p = MapCompat.prefs();
        if (p == null)
            return ZONES_DASHED;
        final int held = p.getInt(PREF_ZONES, ZONES_DASHED);
        return held < ZONES_FILLED || held > ZONES_OFF ? ZONES_DASHED : held;
    }

    /**
     * Sets how the collision zones are drawn. The built areas are dropped because
     * {@link #ZONES_OFF} leaves the zone features out of the list entirely, so the style
     * alone is not enough to get the map back in step.
     */
    public void setZones(int value) {
        final int want = value < ZONES_FILLED || value > ZONES_OFF ? ZONES_DASHED : value;
        if (want == zones())
            return;
        final SharedPreferences p = MapCompat.prefs();
        if (p != null)
            p.edit().putInt(PREF_ZONES, want).apply();
        plateAreas = null;
        redraw();
    }

    /** The next zone mode in the cycle the button walks: filled, dashed, off. */
    public int nextZones() {
        return (zones() + 1) % 3;
    }

    @Override
    protected List<Area> extraAreas() {
        if (!platesOn())
            return java.util.Collections.emptyList();
        final int zones = zones();
        List<Area> held = plateAreas;
        if (held == null) {
            held = new ArrayList<>();
            for (Plates.Feature f : Plates.load(pluginContext)) {
                // Off means off: the zone outline and the name inside it both go, or the
                // map keeps a label floating over nothing.
                if (zones == ZONES_OFF && (f.kind == Plates.OROGEN
                        || (f.kind == Plates.NAME && Plates.ZONE.equals(f.cls))))
                    continue;
                final String label;
                final int color;
                final StringBuilder d = new StringBuilder();
                if (f.kind == Plates.BOUNDARY) {
                    label = Plates.label(f.cls);
                    color = Plates.color(f.cls);
                    if (!f.pair.isEmpty())
                        d.append(f.pair).append('\n');
                    d.append(label);
                } else if (f.kind == Plates.NAME && Plates.ZONE.equals(f.cls)) {
                    label = "Collision zone";
                    color = Plates.OROGEN_STROKE;
                    d.append("A wide zone where plates collide and the crust buckles into")
                            .append(" mountains. Earthquakes can happen anywhere in it, not")
                            .append(" only on one line.");
                } else if (f.kind == Plates.NAME) {
                    label = f.name;
                    color = 0xFFFFFFFF;
                    d.append("The ").append(f.name);
                } else if (f.kind == Plates.OUTLINE) {
                    label = "Plate outline";
                    color = Plates.OUTLINE_COLOR;
                    d.append("Plate outline");
                } else {
                    label = "Collision zone";
                    color = Plates.OROGEN_STROKE;
                    d.append("A wide zone where plates collide and the crust buckles into")
                            .append(" mountains. Earthquakes can happen anywhere in it, not")
                            .append(" only on one line.");
                }
                d.append("\nBoundary positions are approximate, to tens of kilometers.")
                        .append("\nFrom: Peter Bird, PB2002 plate model (2003)");
                final String title = f.kind == Plates.OROGEN && !f.name.isEmpty()
                        ? f.name + " collision zone" : f.name;
                held.add(new Area(1, title, label, color, f.geometry, d.toString(), "", f));
            }
            plateAreas = held;
        }
        return held;
    }

    @Override
    protected void onRefreshStart() {
        window = day();
        chain.clear();
        detailToId.clear();
        pagerToId.clear();
        contoursFor.clear();
        chain.add(Quakes.url(window));
    }

    @Override
    protected String[] urls() {
        return chain.toArray(new String[0]);
    }

    @Override
    protected boolean optional(int index) {
        return index > 0;
    }

    @Override
    protected boolean large(int index) {
        return index == 0 && window >= 3;
    }

    @Override
    protected long pollMs() {
        return 5 * 60 * 1000L;
    }

    @Override
    protected int defaultDay() {
        return 3;
    }

    @Override
    public int days() {
        return 4;
    }

    @Override
    public boolean allDays() {
        return false;
    }

    @Override
    public String dayLabel(int day) {
        return Quakes.WINDOWS[Math.max(1, Math.min(4, day)) - 1];
    }

    @Override
    protected boolean refetchOnDay() {
        return true;
    }

    @Override
    public String[] choices() {
        return Quakes.FLOORS;
    }

    @Override
    public String choiceHeading() {
        return "Magnitude";
    }

    @Override
    protected int defaultChoice() {
        return 2;
    }

    /** Whether the ShakeMap rings draw: a switch of their own under Earthquakes, on by default. */
    public boolean isShakingOn() {
        final android.content.SharedPreferences p = MapCompat.prefs();
        return p == null || p.getBoolean(PREF_SHAKING, true);
    }

    public void setShaking(boolean on) {
        final android.content.SharedPreferences p = MapCompat.prefs();
        if (p != null)
            p.edit().putBoolean(PREF_SHAKING, on).apply();
        redraw();
    }

    @Override
    protected boolean shown(Area a, int showDay) {
        if (a.extra instanceof Quakes.Contour)
            return isShakingOn();
        if (a.extra instanceof Quakes.Quake)
            return ((Quakes.Quake) a.extra).mag >= Quakes.FLOOR_MAG[choice()];
        return true;
    }

    @Override
    protected String setName(Area a) {
        return a.label;
    }

    @Override
    protected List<Area> parse(int index, String url, String body) {
        final String[] pager = url == null ? null : pagerToId.remove(url);
        if (pager != null) {
            final Quakes.Pager p = Quakes.parsePager(body, pager[1]);
            if (p != null)
                pagers.put(pager[0], p);
            return new ArrayList<>();
        }
        final String id = url == null ? null : detailToId.remove(url);
        if (id != null) {
            // A quake's detail document: its PAGER file when due, and its ShakeMap
            // rings only for the five largest (contoursFor).
            if (body != null && body.contains("\"products\"")) {
                final Long asked = pagerAsked.get(id);
                final String[] urls = Quakes.pagerUrls(body);
                if (urls != null && (asked == null
                        || System.currentTimeMillis() - asked > PAGER_MS)) {
                    pagerAsked.put(id, System.currentTimeMillis());
                    pagerToId.put(urls[0], new String[] { id, urls[1] });
                    chain.add(urls[0]);
                }
                if (contoursFor.remove(id)) {
                    final String contours = Quakes.contoursUrl(body);
                    if (contours != null)
                        chain.add(contours);
                }
            }
            return new ArrayList<>();
        }
        return parse(index, body);
    }

    @Override
    protected String details(Area a) {
        if (a.extra instanceof Quakes.Quake) {
            final Quakes.Pager p = pagers.get(((Quakes.Quake) a.extra).id);
            if (p != null)
                return withPager(a.details, p.text());
        }
        return a.details;
    }

    /**
     * The PAGER section goes above the links and the source line, not after them
     * (operator, 2026-11-28): the damage lines are what a crew reads first.
     */
    public static String withPager(String details, String pager) {
        int at = details.indexOf("\nUSGS: ");
        if (at < 0)
            at = details.indexOf("\nTsunami warnings: ");
        if (at < 0)
            return details + pager;
        return details.substring(0, at) + pager + details.substring(at);
    }

    @Override
    protected List<Area> parse(int index, String body) {
        final List<Area> out = new ArrayList<>();
        final long now = System.currentTimeMillis();
        if (index == 0) {
            final List<Quakes.Quake> got = Quakes.parse(body);
            final List<Quakes.Quake> big = new ArrayList<>();
            for (Quakes.Quake q : got) {
                final int age = Quakes.age(q.time, now);
                final StringBuilder d = new StringBuilder();
                d.append(q.magnitude());
                if (!q.magType.isEmpty())
                    d.append(" (").append(q.magType).append(')');
                if (!q.place.isEmpty())
                    d.append("\nWhere: ").append(q.place);
                d.append("\nWhen: ").append(StormReportsOverlay.when(q.time)).append(" (")
                        .append(StormReportsOverlay.ago(q.time)).append(')');
                if (!Double.isNaN(q.depthKm))
                    d.append("\nDepth: ").append(String.format(Locale.US, "%.1f mi (%.1f km)",
                            q.depthKm * 0.621371, q.depthKm));
                if (q.felt > 0)
                    d.append("\nFelt: ").append(q.felt).append(q.felt == 1 ? " report" : " reports")
                            .append(Double.isNaN(q.cdi) ? ""
                                    : ", intensity " + Quakes.roman(q.cdi) + " ("
                                            + Quakes.shaking(q.cdi) + ")");
                if (!Double.isNaN(q.mmi))
                    d.append("\nShaking estimated: ").append(Quakes.roman(q.mmi)).append(" (")
                            .append(Quakes.shaking(q.mmi)).append(") at the strongest");
                if (!q.alert.isEmpty())
                    d.append("\nPAGER impact: ").append(q.alert);
                if (q.tsunami != 0)
                    d.append("\nTsunami: USGS marks this as a quake the tsunami warning centers review."
                            + " Check tsunami.gov for any message.");
                d.append("\nStatus: ").append("reviewed".equalsIgnoreCase(q.status)
                        ? "reviewed by a seismologist" : "automatic, not yet reviewed");
                if (!q.url.isEmpty())
                    d.append("\nUSGS: ").append(q.url);
                d.append("\nTsunami warnings: https://www.tsunami.gov");
                d.append("\nFrom: USGS Earthquake Hazards Program");
                final JSONObject g = new JSONObject();
                try {
                    g.put("type", "Point");
                    g.put("coordinates", new JSONArray().put(q.lon).put(q.lat));
                } catch (Exception e) {
                    continue;
                }
                out.add(new Area(1, q.magnitude() + (q.place.isEmpty() ? "" : " - " + q.place),
                        Quakes.AGES[age], Quakes.AGE_COLORS[age], g, d.toString(), "", q));
                if (q.shakeMap && q.mag >= SHAKEMAP_MIN_MAG && !q.detail.isEmpty()
                        && q.detail.startsWith("https://" + Quakes.HOST + "/"))
                    big.add(q);
            }
            Collections.sort(big, new Comparator<Quakes.Quake>() {
                @Override
                public int compare(Quakes.Quake a, Quakes.Quake b) {
                    return Double.compare(b.mag, a.mag);
                }
            });
            final java.util.Set<String> queued = new java.util.HashSet<>();
            for (int i = 0; i < Math.min(MAX_SHAKEMAPS, big.size()); i++) {
                detailToId.put(big.get(i).detail, big.get(i).id);
                contoursFor.add(big.get(i).id);
                queued.add(big.get(i).id);
                chain.add(big.get(i).detail);
            }
            // Every quake USGS ran PAGER for gets it, not only the ShakeMap five
            // (operator, 2026-11-28: the M3.97 off Manhattan Beach had one and showed
            // none). Its detail document is asked only when its PAGER is due.
            final List<Quakes.Quake> paged = new ArrayList<>();
            for (Quakes.Quake q : got)
                if (q.pager && !queued.contains(q.id) && !q.detail.isEmpty()
                        && q.detail.startsWith("https://" + Quakes.HOST + "/"))
                    paged.add(q);
            Collections.sort(paged, new Comparator<Quakes.Quake>() {
                @Override
                public int compare(Quakes.Quake a, Quakes.Quake b) {
                    return Double.compare(b.mag, a.mag);
                }
            });
            final long nowMs = System.currentTimeMillis();
            for (int i = 0; i < Math.min(MAX_PAGERS, paged.size()); i++) {
                final Quakes.Quake q = paged.get(i);
                final Long asked = pagerAsked.get(q.id);
                if (asked != null && nowMs - asked <= PAGER_MS)
                    continue;
                detailToId.put(q.detail, q.id);
                chain.add(q.detail);
            }
            return out;
        }
        if (body != null && body.contains("\"products\"")) {
            final String contours = Quakes.contoursUrl(body);
            if (contours != null)
                chain.add(contours);
            return out;
        }
        for (Quakes.Contour c : Quakes.parseContours(body)) {
            final String level = Quakes.roman(c.mmi);
            out.add(new Area(1, level, SHAKING, Quakes.mmiColor(c.mmi), c.geometry,
                    "Shaking intensity " + level + ": " + Quakes.shaking(c.mmi)
                            + "\nFrom the USGS ShakeMap, modeled from the instruments and the"
                            + " reports, not a survey",
                    "", c));
        }
        return out;
    }

    @Override
    protected AtmosphereFeatures.Drawn drawn(Area a, Geometry g, AttributeSet s) {
        if (a.extra instanceof Plates.Feature) {
            final Plates.Feature f = (Plates.Feature) a.extra;
            if (f.kind == Plates.OROGEN)
                return new AtmosphereFeatures.Drawn("Plate boundaries", a.title, g,
                        zones() == ZONES_DASHED
                                ? AtmosphereFeatures.dashed(Plates.OROGEN_STROKE, 2f,
                                        ZONE_DASH_FACTOR, ZONE_DASH_PATTERN)
                                : AtmosphereFeatures.area(Plates.OROGEN_STROKE, 1f,
                                        Plates.OROGEN_FILL),
                        s);
            // Plate names white; a collision zone's name amber, the same size, so the
            // zone never reads as a plate with no name (operator, 2026-11-28).
            if (f.kind == Plates.NAME)
                return new AtmosphereFeatures.Drawn("Plate boundaries", a.title, g,
                        AtmosphereFeatures.text(f.name, Plates.ZONE.equals(f.cls)
                                ? 0xFFFFC107 : 0xFFFFFFFF, PLATE_LABEL_MAX_RES), s);
            final float weight = f.kind == Plates.OUTLINE ? 1.2f : Plates.weight(f.cls);
            return new AtmosphereFeatures.Drawn("Plate boundaries", a.title, g,
                    AtmosphereFeatures.stroke(a.title, a.color, weight, false), s);
        }
        if (a.extra instanceof Quakes.Quake) {
            final Quakes.Quake q = (Quakes.Quake) a.extra;
            final int dp = (int) Math.max(8, Math.min(34, Math.round(6 + 3 * q.mag)));
            final Icon icon = icons.labelled(q.mag >= LABEL_MIN_MAG ? q.magnitude() : "", a.color,
                    0xFF202020, dp);
            if (icon == null)
                return null;
            return new AtmosphereFeatures.Drawn(setName(a), a.title, g,
                    AtmosphereFeatures.icon(icon.getImageUri(Icon.STATE_DEFAULT), icon.getWidth(),
                            icon.getHeight()), s);
        }
        if (a.extra instanceof Quakes.Contour)
            return new AtmosphereFeatures.Drawn(SHAKING, a.title, g,
                    AtmosphereFeatures.stroke(a.title, a.color, 2.5f, true), s);
        return null;
    }

    @Override
    protected String summary(List<Area> areas) {
        final double floor = Quakes.FLOOR_MAG[choice()];
        int n = 0, big = 0, maps = 0;
        Quakes.Quake largest = null, nearby = null;
        double nearbyMi = 0;
        // The worldwide largest alone hid an M5.0 off Manhattan Beach behind an M5.5
        // off New Zealand (S10 dev 3, 2026-11-28: "its on the map but not listed").
        // So the largest near the device is named too, from its own position, or the
        // map's center when it has no fix. Not "in view": this line is written once
        // per poll and would go stale on the first pan.
        GeoPoint from = MapCompat.selfPoint();
        if (from == null)
            from = MapCompat.mapCenter();
        for (Area a : areas) {
            if (a.extra instanceof Quakes.Contour) {
                maps++;
                continue;
            }
            if (!(a.extra instanceof Quakes.Quake))
                continue;
            final Quakes.Quake q = (Quakes.Quake) a.extra;
            if (q.mag < floor)
                continue;
            n++;
            if (q.mag >= 4.5)
                big++;
            if (largest == null || q.mag > largest.mag)
                largest = q;
            if (from != null) {
                final double mi = miles(from.getLatitude(), from.getLongitude(), q.lat, q.lon);
                if (mi <= NEARBY_MI && (nearby == null || q.mag > nearby.mag)) {
                    nearby = q;
                    nearbyMi = mi;
                }
            }
        }
        final StringBuilder b = new StringBuilder(dayLabel(window)).append(": ");
        if (n == 0)
            b.append("no quakes").append(floor > 0 ? " of " + Quakes.FLOORS[choice()] : "")
                    .append('.');
        else {
            b.append(n).append(n == 1 ? " quake" : " quakes");
            if (floor > 0)
                b.append(" of ").append(Quakes.FLOORS[choice()]);
            if (big > 0 && floor < 4.5)
                b.append(", ").append(big).append(" at M4.5+");
            b.append('.');
            if (nearby != null)
                b.append(" Within ").append((int) NEARBY_MI).append(" mi: ")
                        .append(nearby.magnitude())
                        .append(nearby.place.isEmpty() ? "" : ", " + nearby.place).append(", ")
                        .append(StormReportsOverlay.ago(nearby.time)).append(", ")
                        .append(Math.round(nearbyMi)).append(" mi away.");
            if (largest != null && largest != nearby)
                b.append(" Largest: ").append(largest.magnitude())
                        .append(largest.place.isEmpty() ? "" : ", " + largest.place).append(", ")
                        .append(StormReportsOverlay.ago(largest.time)).append('.');
            if (maps > 0 && isShakingOn())
                b.append(" Shaking rings drawn for the largest.");
        }
        if (window == 4)
            b.append("\nThe month feed carries M2.5 and up only.");
        b.append("\nFrom USGS, worldwide; times are this device's.");
        return b.toString();
    }

    /** How far from the device a quake is named on the status line. */
    private static final double NEARBY_MI = 250;

    /** Great-circle miles. */
    private static double miles(double lat1, double lon1, double lat2, double lon2) {
        final double r = 3958.8;
        final double dLat = Math.toRadians(lat2 - lat1), dLon = Math.toRadians(lon2 - lon1);
        final double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                        * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * r * Math.asin(Math.min(1, Math.sqrt(a)));
    }

    @Override
    protected String failedLine(String failure, List<Area> shown) {
        if (!platesOn())
            return failure;
        // The feed is gone, but the plates are on the map: say so, so the line never
        // reads as though the world went quiet.
        return failure + "\nPlate boundaries are still drawn.";
    }

    @Override
    protected String noun() {
        return "earthquakes";
    }
}
