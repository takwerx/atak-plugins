package com.atakmap.android.atmosphere.data;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The states' tsunami evacuation and hazard zones: reference maps of what floods if
 * a tsunami comes. Never a warning; warnings are IPAWS Alerts' (operator, 2026-11-28).
 *
 * <p>Read from the pack we publish (notes: {@code tools/build_tsunami_pack.py}): the
 * California Geological Survey's hazard area, Oregon DOGAMI's local and distant
 * evacuation zones and Hawaii's evacuation and extreme zones, simplified and cut into
 * half-degree tiles under {@code mapdepot.takwerx.org}. Washington and Alaska are not
 * in it yet, and the manifest says so.
 */
public final class TsunamiZones {
    public static final String HOST = "mapdepot.takwerx.org";
    private static final String BASE = "https://" + HOST + "/atmosphere/tsunami/";
    public static final double TILE = 0.5;
    /** A tile key from the manifest: two integers, nothing else ever reaches a path. */
    private static final Pattern KEY = Pattern.compile("-?\\d{1,4}_-?\\d{1,4}");
    private static final Pattern STATE = Pattern.compile("[A-Z]{2}");

    /** Rough boxes of the coasts the pack can cover, w s e n. */
    private static final String[] STATES = { "CA", "OR", "WA", "AK", "HI" };
    private static final double[][] BOXES = {
            { -124.6, 32.4, -114.0, 42.0 }, { -124.8, 41.9, -116.4, 46.3 },
            { -125.0, 45.5, -116.9, 49.1 }, { -180.0, 51.0, -129.9, 71.5 },
            { -160.6, 18.8, -154.7, 22.4 } };

    private TsunamiZones() {
    }

    public static int tileX(double lon) {
        return (int) Math.floor(lon / TILE);
    }

    public static int tileY(double lat) {
        return (int) Math.floor(lat / TILE);
    }

    public static String key(int x, int y) {
        return x + "_" + y;
    }

    public static String manifestUrl() {
        return BASE + "tsunami.json";
    }

    /** The URL of a tile; the key is checked to be two integers first. */
    public static String tileUrl(String key) {
        if (!KEY.matcher(key).matches())
            throw new IllegalArgumentException("not a tile key");
        return BASE + "tiles/" + key + ".json.gz";
    }

    /** The states whose coast boxes a view touches, in a fixed order. */
    public static List<String> statesIn(double w, double s, double e, double n) {
        final List<String> out = new ArrayList<>();
        for (int i = 0; i < STATES.length; i++) {
            final double[] b = BOXES[i];
            if (e >= b[0] && w <= b[2] && n >= b[1] && s <= b[3])
                out.add(STATES[i]);
        }
        return out;
    }

    public static String stateName(String code) {
        switch (code) {
            case "CA":
                return "California";
            case "OR":
                return "Oregon";
            case "WA":
                return "Washington";
            case "AK":
                return "Alaska";
            case "HI":
                return "Hawaii";
            default:
                return code;
        }
    }

    /** The manifest: which tiles exist, which build, which states it covers. */
    public static final class Manifest {
        public final String built;
        public final Set<String> tiles;
        public final Set<String> states;

        Manifest(String built, Set<String> tiles, Set<String> states) {
            this.built = built;
            this.tiles = tiles;
            this.states = states;
        }
    }

    public static Manifest manifest(String body) throws JSONException {
        final JSONObject o = new JSONObject(body);
        if (o.optInt("v", 0) != 1)
            throw new JSONException("unknown tsunami pack version");
        final JSONArray t = o.optJSONArray("tiles");
        final Set<String> tiles = new HashSet<>();
        for (int i = 0; t != null && i < t.length(); i++) {
            final String k = t.optString(i, "");
            if (KEY.matcher(k).matches())
                tiles.add(k);
        }
        final JSONArray st = o.optJSONArray("states");
        final Set<String> states = new HashSet<>();
        for (int i = 0; st != null && i < st.length(); i++) {
            final String s = st.optString(i, "");
            if (STATE.matcher(s).matches())
                states.add(s);
        }
        final String built = o.optString("built", "");
        return new Manifest(built.length() > 20 ? built.substring(0, 20) : built,
                Collections.unmodifiableSet(tiles), Collections.unmodifiableSet(states));
    }

    /** One zone. */
    public static final class Zone {
        public final String id, state, kind, name, what, agency;
        /** Polygons; each is rings (outer first, then holes) of lon,lat pairs, flat. */
        public final List<List<double[]>> polygons;

        Zone(String id, String state, String kind, String name, String what, String agency,
                List<List<double[]>> polygons) {
            this.id = id;
            this.state = state;
            this.kind = kind;
            this.name = name;
            this.what = what;
            this.agency = agency;
            this.polygons = polygons;
        }

        /** Local zones (leave after strong shaking) against distant or extreme ones. */
        public boolean local() {
            return "local".equals(kind);
        }

        /** Whether a point is inside: in an outer ring and in none of its holes. */
        public boolean contains(double lat, double lon) {
            for (List<double[]> poly : polygons) {
                if (!FloodZones.inRing(poly.get(0), lon, lat))
                    continue;
                boolean inHole = false;
                for (int i = 1; i < poly.size() && !inHole; i++)
                    inHole = FloodZones.inRing(poly.get(i), lon, lat);
                if (!inHole)
                    return true;
            }
            return false;
        }

        public String details() {
            final StringBuilder b = new StringBuilder();
            b.append(what.isEmpty() ? "A tsunami evacuation zone." : what);
            b.append("\nA planning map, not a warning: tsunami warnings come from the")
                    .append(" Weather Service (IPAWS Alerts), and officials may call a")
                    .append(" larger evacuation.");
            b.append("\nFrom: ").append(agency.isEmpty() ? stateName(state) : agency);
            return b.toString();
        }
    }

    /**
     * A tile's zones. Every ring is repaired before it is kept, as the flood zones'
     * are ({@link FloodZones#repair}): a ring that touches itself makes earcut loop
     * forever and the zones queued behind it never draw.
     */
    public static List<Zone> parseTile(String body) throws JSONException {
        final JSONObject o = new JSONObject(body);
        if (o.optInt("v", 0) != 1)
            throw new JSONException("unknown tsunami tile version");
        final JSONArray f = o.optJSONArray("f");
        final List<Zone> out = new ArrayList<>();
        for (int i = 0; f != null && i < f.length(); i++) {
            final JSONObject a = f.optJSONObject(i);
            if (a == null)
                continue;
            final List<List<double[]>> polys = new ArrayList<>();
            final JSONArray g = a.optJSONArray("g");
            for (int p = 0; g != null && p < g.length(); p++) {
                final JSONArray rings = g.optJSONArray(p);
                final List<double[]> poly = new ArrayList<>();
                for (int r = 0; rings != null && r < rings.length(); r++) {
                    final double[] ring = ring(rings.optJSONArray(r));
                    final double[] fixed = ring == null ? null : FloodZones.repair(ring);
                    if (fixed == null && r == 0)
                        break;
                    if (fixed != null && (poly.isEmpty()
                            || (FloodZones.holds(poly.get(0), fixed)
                                    && !FloodZones.touches(poly.get(0), fixed))))
                        poly.add(fixed);
                }
                if (!poly.isEmpty())
                    polys.add(poly);
            }
            if (polys.isEmpty())
                continue;
            final String state = text(a, "s");
            final String kind = text(a, "k");
            out.add(new Zone(text(a, "i"), STATE.matcher(state).matches() ? state : "",
                    "distant".equals(kind) || "extreme".equals(kind) ? kind : "local",
                    text(a, "n"), longText(a, "w"), text(a, "a"), polys));
        }
        return out;
    }

    private static double[] ring(JSONArray r) {
        if (r == null || r.length() < 8 || r.length() % 2 != 0)
            return null;
        final double[] pts = new double[r.length()];
        for (int k = 0; k < pts.length; k += 2) {
            pts[k] = r.optDouble(k, Double.NaN);
            pts[k + 1] = r.optDouble(k + 1, Double.NaN);
            if (!FloodZones.sane(pts[k], pts[k + 1]))
                return null;
        }
        return pts;
    }

    /** Server text, trimmed and cut short; it is only ever shown as plain text. */
    private static String text(JSONObject o, String k) {
        String s = o.optString(k, "");
        if ("null".equals(s))
            return "";
        s = s.trim();
        return s.length() > 80 ? s.substring(0, 80) : s;
    }

    private static String longText(JSONObject o, String k) {
        String s = o.optString(k, "");
        if ("null".equals(s))
            return "";
        s = s.trim();
        return s.length() > 300 ? s.substring(0, 300) : s;
    }
}
