package com.atakmap.android.sitrep.section;

import com.atakmap.android.sitrep.Area;
import com.atakmap.android.sitrep.Units;
import com.atakmap.android.sitrep.net.Http;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Hurricanes, reported in words: what is going on (NHC's active storms and how far
 * they are), what has gone on (every storm in NHC's best-track record, HURDAT2,
 * whose track came within 60 mi, from the squares takwerx hosts). Operator,
 * 2026-11-28. Warnings are in Alerts.
 */
public final class Hurricanes extends Section {

    static final String ACTIVE = "https://www.nhc.noaa.gov/CurrentStorms.json";
    static final String SQUARES = "https://mapdepot.takwerx.org/sitrep/hurricanes/";
    /** A track counts when it came this close: about the reach of a hurricane's strong winds. */
    static final double REACH_M = 60 * 1609.344;
    /** Active storms are listed this far out. */
    static final double WATCH_M = 1000 * 1609.344;
    static final int RECORD = 5;

    public Hurricanes() {
        super("hurricanes", "Hurricanes", true,
                "NOAA National Hurricane Center: active storms, and the HURDAT2 best-track record (Atlantic since 1851, "
                        + "Eastern and Central Pacific since 1949).");
    }

    /** One storm's pass by the area. */
    static final class Pass {
        String id, name;
        int year, peak, kt;
        boolean landfall;
        double d;
    }

    @Override
    public Result fetch(Area area) throws Exception {
        // Now: active storms.
        final List<String> active = new ArrayList<>();
        String nearest = null;
        boolean activeFailed = false;
        try {
            final JSONArray a = new JSONObject(QuakeImpact.clean(Http.get(ACTIVE))).optJSONArray("activeStorms");
            double best = Double.MAX_VALUE;
            for (int i = 0; a != null && i < a.length() && i < 50; i++) {
                final JSONObject s = a.optJSONObject(i);
                if (s == null)
                    continue;
                final double lat = s.optDouble("latitudeNumeric", Double.NaN), lon = s.optDouble("longitudeNumeric", Double.NaN);
                if (!(Math.abs(lat) <= 90) || !(Math.abs(lon) <= 180))
                    continue;
                final double d = area.contains(lat, lon) ? 0 : area.distanceMeters(lat, lon);
                if (d > WATCH_M)
                    continue;
                final int kt = s.optInt("intensity", 0);
                final String name = text(s.optString("name", "Unnamed"), 30);
                final String line = cls(s.optString("classification", ""), kt) + " " + name + ": "
                        + mph(kt) + ", " + (d == 0 ? "over the area" : Units.distance(d) + " " + area.directionTo(lat, lon)
                        + " of the area") + move(s) + ".";
                active.add(line);
                if (d < best) {
                    best = d;
                    nearest = cls(s.optString("classification", ""), kt) + " " + name + " " + Units.distance(d) + " away";
                }
            }
        } catch (java.io.IOException | org.json.JSONException e) {
            activeFailed = true;
        }

        // History: the squares over the area.
        final JSONObject man = manifest();
        final List<Pass> passes = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        int squares = 0;
        for (int y = (int) Math.floor(area.south); y <= (int) Math.floor(area.north); y++)
            for (int x = (int) Math.floor(area.west); x <= (int) Math.floor(area.east); x++) {
                if (++squares > 64)
                    break;
                final String body;
                try {
                    body = Http.getGzip(SQUARES + "tiles/" + x + "_" + y + ".json.gz");
                } catch (Http.StatusException e) {
                    if (e.status == 404)
                        continue;   // no storm on record near that square
                    throw e;
                }
                for (Pass p : parse(body, area))
                    if (p.d <= REACH_M && seen.add(p.id))
                        passes.add(p);
            }
        final List<Pass> top = strongest(passes, RECORD);
        int hurricanes = 0;
        for (Pass p : passes)
            if (p.kt >= 64)
                hurricanes++;

        final String since = since(man, passes);
        final StringBuilder v = new StringBuilder();
        v.append(active.isEmpty() ? (activeFailed ? "Active storms not available" : "No active storms")
                : active.size() + (active.size() == 1 ? " active storm" : " active storms"));
        if (!top.isEmpty())
            v.append("; strongest on record ").append(category(top.get(0).kt)).append(" ").append(top.get(0).name)
                    .append(" (").append(top.get(0).year).append(")");
        final Result r = new Result(v.toString(), nearest);

        r.line(GROUP + "Active storms within " + Units.distance(WATCH_M) + ": " + (activeFailed ? "not available" : active.size()));
        if (activeFailed)
            r.line("  The National Hurricane Center did not answer.");
        else if (active.isEmpty())
            r.line("  No active tropical storm or hurricane within " + Units.distance(WATCH_M) + ".");
        for (String s : active)
            r.line("  " + s);
        r.line("  Hurricane and tropical storm warnings are under Alerts.");

        r.line(GROUP + "Strongest to pass within " + Units.distance(REACH_M) + " " + since + ": "
                + (top.isEmpty() ? "none on record" : category(top.get(0).kt) + " " + top.get(0).name + " (" + top.get(0).year + ")"));
        if (top.isEmpty())
            r.line("  No tropical storm or hurricane on record within " + Units.distance(REACH_M) + " of the area.");
        for (Pass p : top)
            r.line("  " + p.name + " " + p.year + ": " + category(p.kt) + " (" + mph(p.kt) + ") at its closest, "
                    + (p.d == 0 ? "over the area" : Units.distance(p.d) + " from the area")
                    + (p.peak > p.kt ? "; peak " + category(p.peak) + " (" + mph(p.peak) + ")" : "")
                    + (p.landfall ? "; made landfall nearby" : "") + ".");
        r.line("  " + passes.size() + (passes.size() == 1 ? " storm" : " storms") + " on record within "
                + Units.distance(REACH_M) + " " + since + ", " + hurricanes + " of them at hurricane strength.");
        return r;
    }

    /** The storms of one square: each storm's closest pass to the area and its strength there. */
    static List<Pass> parse(String body, Area area) throws java.io.IOException {
        final JSONArray s;
        try {
            s = new JSONObject(body).optJSONArray("s");
        } catch (org.json.JSONException e) {
            throw new java.io.IOException("a hurricane square is not valid JSON");
        }
        final List<Pass> out = new ArrayList<>();
        for (int i = 0; s != null && i < s.length() && i < 5000; i++) {
            final JSONArray a = s.optJSONArray(i);
            final JSONArray pts = a == null ? null : a.optJSONArray(4);
            if (pts == null || pts.length() == 0)
                continue;
            final Pass p = new Pass();
            p.id = a.optString(0, "").replaceAll("[^A-Z0-9]", "");
            p.name = text(a.optString(1, "Unnamed"), 30);
            p.year = a.optInt(2);
            p.peak = Math.max(0, Math.min(250, a.optInt(3)));
            p.d = Double.MAX_VALUE;
            if (p.id.isEmpty() || p.year < 1800)
                continue;
            for (int k = 0; k < pts.length() && k < 400; k++) {
                final JSONArray q0 = pts.optJSONArray(k), q1 = pts.optJSONArray(Math.min(k + 1, pts.length() - 1));
                if (q0 == null || q1 == null)
                    continue;
                final double la0 = q0.optDouble(0, Double.NaN), lo0 = q0.optDouble(1, Double.NaN),
                        la1 = q1.optDouble(0, Double.NaN), lo1 = q1.optDouble(1, Double.NaN);
                if (!(Math.abs(la0) <= 90) || !(Math.abs(lo0) <= 180) || !(Math.abs(la1) <= 90) || !(Math.abs(lo1) <= 180))
                    continue;
                final int kt0 = q0.optInt(2), kt1 = q1.optInt(2);
                final int steps = 12;
                for (int j = 0; j <= steps; j++) {
                    final double lat = la0 + (la1 - la0) * j / steps, lon = lo0 + (lo1 - lo0) * j / steps;
                    final double d = area.contains(lat, lon) ? 0 : area.distanceMeters(lat, lon);
                    if (d < p.d) {
                        p.d = d;
                        p.kt = (int) Math.round(kt0 + (kt1 - kt0) * (double) j / steps);
                    }
                }
                if (q0.optInt(4) == 1 && (area.contains(la0, lo0) || area.distanceMeters(la0, lo0) <= REACH_M))
                    p.landfall = true;
            }
            out.add(p);
        }
        return out;
    }

    /** Strongest at its closest first, then by peak. */
    static List<Pass> strongest(List<Pass> in, int max) {
        final List<Pass> s = new ArrayList<>(in);
        Collections.sort(s, new Comparator<Pass>() {
            @Override
            public int compare(Pass a, Pass b) {
                return a.kt != b.kt ? b.kt - a.kt : b.peak - a.peak;
            }
        });
        return new ArrayList<>(s.subList(0, Math.min(max, s.size())));
    }

    /** Saffir-Simpson from sustained wind in knots. */
    static String category(int kt) {
        if (kt >= 137)
            return "Category 5";
        if (kt >= 113)
            return "Category 4";
        if (kt >= 96)
            return "Category 3";
        if (kt >= 83)
            return "Category 2";
        if (kt >= 64)
            return "Category 1";
        if (kt >= 34)
            return "Tropical storm";
        return "Tropical depression";
    }

    static String mph(int kt) {
        return Math.round(kt * 1.15078 / 5.0) * 5 + " mph";
    }

    private static String cls(String c, int kt) {
        switch (c) {
            case "HU":
                return category(kt);
            case "TS":
                return "Tropical storm";
            case "TD":
                return "Tropical depression";
            case "STS":
                return "Subtropical storm";
            case "STD":
                return "Subtropical depression";
            case "PTC":
                return "Potential tropical cyclone";
            case "PC":
                return "Post-tropical cyclone";
            default:
                return category(kt);
        }
    }

    private static String move(JSONObject s) {
        final int dir = s.optInt("movementDir", -1), spd = s.optInt("movementSpeed", -1);
        if (dir < 0 || dir > 360 || spd < 0 || spd > 100)
            return "";
        final String[] c = { "N", "NE", "E", "SE", "S", "SW", "W", "NW" };
        return ", moving " + c[(int) Math.round(dir / 45.0) % 8] + " at " + Math.round(spd * 1.15078) + " mph";
    }

    private static JSONObject manifest() {
        try {
            return new JSONObject(Http.get(SQUARES + "hurricanes.json"));
        } catch (Exception e) {
            return new JSONObject();
        }
    }

    /** {@code since 1851} where an Atlantic storm passed, {@code since 1949} where only the Pacific record reaches. */
    private static String since(JSONObject man, List<Pass> passes) {
        final JSONArray atl = man.optJSONArray("atlantic"), pac = man.optJSONArray("pacific");
        boolean atlantic = passes.isEmpty();
        for (Pass p : passes)
            if (p.id.startsWith("AL"))
                atlantic = true;
        return "since " + (atlantic ? (atl == null ? 1851 : atl.optInt(0, 1851)) : (pac == null ? 1949 : pac.optInt(0, 1949)));
    }

    private static String text(String s, int max) {
        s = s.replaceAll("[\\p{Cntrl}]+", " ").trim();
        return s.length() <= max ? s : s.substring(0, max);
    }
}
