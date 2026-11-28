package com.atakmap.android.sitrep.section;

import com.atakmap.android.sitrep.Area;
import com.atakmap.android.sitrep.Units;
import com.atakmap.android.sitrep.net.Http;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * Earthquakes in the area and within Nearby, from the USGS catalog (the source
 * Atmosphere draws): the last 48 hours, the last 30 days at M2.5 and up, and the
 * largest on record since 1900 (operator, 2026-11-28: "largest ever to hit the
 * area, then last 48 hours, that sort of flavor"). The map is Atmosphere's.
 */
public final class Earthquakes extends Section {

    static final String HOST = "earthquake.usgs.gov";
    static final String QUERY = "https://earthquake.usgs.gov/fdsnws/event/1/query?format=geojson";
    /** Most quakes listed in one group. */
    static final int MAX_LISTED = 40;
    /** Most quakes on the record list. */
    static final int RECORD = 5;

    public Earthquakes() {
        super("quakes", "Earthquakes", true,
                "USGS Earthquake Hazards Program catalog (ComCat): every located earthquake, posted within minutes; "
                        + "the record goes back to 1900, and older years list fewer small quakes.");
        seeIn = "See them on the map in Atmosphere.";
        openName = "Atmosphere";
        openPackage = "com.atakmap.android.atmosphere.plugin";
        openAction = "com.atakmap.android.atmosphere.SHOW";
    }

    /** One quake as the report uses it. */
    static final class Quake {
        double mag, lat, lon, d;
        long time;
        String place, url;
        /** USGS significance: magnitude, felt reports and estimated impact in one number. */
        int sig;
        /** People who reported feeling it ("Did You Feel It?"); 0 when none. */
        int felt;
        /** PAGER estimated impact: green, yellow, orange or red; null when none. */
        String alert;
    }

    @Override
    public Result fetch(Area area) throws Exception {
        return fetch(area, 0);
    }

    @Override
    public Result fetch(Area area, int nearbyMiles) throws Exception {
        final long now = System.currentTimeMillis();
        final double reach = nearbyMiles * 1609.344;
        final String box = box(area, reach);

        final List<Quake> recent = near(area, reach,
                parse(Http.get(QUERY + box + "&orderby=time&limit=500&starttime=" + iso(now - 48L * 3600_000))));
        List<Quake> month = null, record = null;
        try {
            month = near(area, reach, parse(Http.get(QUERY + box
                    + "&orderby=magnitude&limit=200&minmagnitude=2.5&starttime=" + iso(now - 30L * 24 * 3600_000))));
        } catch (java.io.IOException e) {
            // said below in one line
        }
        try {
            record = distinct(near(area, reach, parse(Http.get(QUERY + box
                    + "&orderby=magnitude&limit=60&minmagnitude=4&starttime=1900-01-01"))), RECORD);
        } catch (java.io.IOException e) {
            // said below in one line
        }

        final String within = nearbyMiles > 0 ? " in or within " + nearbyMiles + " mi" : " in the area";
        final StringBuilder v = new StringBuilder();
        v.append(recent.isEmpty() ? "None in 48 h" : recent.size() + " in 48 h");
        final Quake top = largest(record);
        if (top != null)
            v.append("; largest on record ").append(mag(top)).append(" (").append(year(top.time)).append(")");
        final Result r = new Result(v.toString(),
                recent.isEmpty() ? null : recent.size() + (recent.size() == 1 ? " quake" : " quakes") + " in 48 h");

        r.line(GROUP + "Last 48 hours: " + recent.size());
        if (recent.isEmpty())
            r.line("  None" + within + ".");
        for (int i = 0; i < recent.size() && i < MAX_LISTED; i++)
            r.line(row(recent.get(i), area, false));
        if (recent.size() > MAX_LISTED)
            r.line("  ... and " + (recent.size() - MAX_LISTED) + " more.");

        if (month == null)
            r.line("Last 30 days: not available now.");
        else {
            r.line(GROUP + "Last 30 days, M2.5 and up: " + month.size());
            if (month.isEmpty())
                r.line("  None" + within + ".");
            for (int i = 0; i < month.size() && i < 10; i++)
                r.line(row(month.get(i), area, false));
            if (month.size() > 10)
                r.line("  ... and " + (month.size() - 10) + " smaller.");
        }

        if (record == null)
            r.line("Largest on record: not available now.");
        else {
            r.line(GROUP + "Biggest and most damaging since 1900: "
                    + (record.isEmpty() ? "none of M4 or more" : record.size() + ", largest " + mag(top)));
            if (record.isEmpty())
                r.line("  No quake of M4 or more on record" + within + ".");
            for (Quake q : record) {
                r.line(row(q, area, true));
                final String impact = impact(q);
                if (impact != null)
                    r.line("    " + impact);
            }
        }
        return r;
    }

    /** The area's box, widened by Nearby, as query terms. */
    static String box(Area area, double reachMeters) {
        final double dLat = reachMeters / 111_320d;
        final double cos = Math.max(0.05, Math.cos(Math.toRadians((area.south + area.north) / 2)));
        final double dLon = reachMeters / (111_320d * cos);
        return String.format(Locale.US, "&minlatitude=%.4f&maxlatitude=%.4f&minlongitude=%.4f&maxlongitude=%.4f",
                Math.max(-90, area.south - dLat), Math.min(90, area.north + dLat),
                Math.max(-180, area.west - dLon), Math.min(180, area.east + dLon));
    }

    /** The feed's quakes, every field checked. Fixed text on a parse failure (no feed text in logs). */
    static List<Quake> parse(String body) throws java.io.IOException {
        final JSONArray f;
        try {
            f = new JSONObject(body).optJSONArray("features");
        } catch (org.json.JSONException e) {
            throw new java.io.IOException("the earthquake feed is not valid JSON");
        }
        final List<Quake> out = new ArrayList<>();
        for (int i = 0; f != null && i < f.length(); i++) {
            final JSONObject e = f.optJSONObject(i);
            final JSONObject p = e == null ? null : e.optJSONObject("properties");
            final JSONObject g = e == null ? null : e.optJSONObject("geometry");
            final JSONArray c = g == null ? null : g.optJSONArray("coordinates");
            if (p == null || c == null || c.length() < 2 || p.isNull("mag"))
                continue;
            final Quake q = new Quake();
            q.lon = c.optDouble(0, Double.NaN);
            q.lat = c.optDouble(1, Double.NaN);
            q.mag = p.optDouble("mag", Double.NaN);
            q.time = p.optLong("time", 0);
            if (!(Math.abs(q.lat) <= 90) || !(Math.abs(q.lon) <= 180) || !(q.mag > -5 && q.mag < 11) || q.time <= 0)
                continue;
            final String place = p.isNull("place") ? "" : p.optString("place", "").replaceAll("\\s+", " ").trim();
            q.place = place.length() > 80 ? place.substring(0, 80) : place;
            final String url = p.isNull("url") ? "" : p.optString("url", "");
            q.url = url.startsWith("https://" + HOST + "/earthquakes/eventpage/") && url.length() < 200 ? url : null;
            q.sig = Math.max(0, Math.min(3000, p.optInt("sig", 0)));
            q.felt = Math.max(0, Math.min(10_000_000, p.optInt("felt", 0)));
            final String alert = p.isNull("alert") ? "" : p.optString("alert", "");
            q.alert = alert.matches("green|yellow|orange|red") ? alert : null;
            out.add(q);
        }
        return out;
    }

    /** The quakes inside the area or within reach of it, with their distance, in feed order. */
    private static List<Quake> near(Area area, double reach, List<Quake> in) {
        final List<Quake> out = new ArrayList<>();
        for (Quake q : in) {
            q.d = area.contains(q.lat, q.lon) ? 0 : area.distanceMeters(q.lat, q.lon);
            if (q.d <= reach)
                out.add(q);
        }
        return out;
    }

    /**
     * The biggest and most damaging quakes, one per event, by USGS significance
     * (magnitude, felt reports and estimated impact; magnitude breaks a tie): a quake
     * within 7 days and 50 km of one already listed is its aftershock or foreshock
     * (Northridge's M5.9 the same morning) and is skipped.
     */
    static List<Quake> distinct(List<Quake> in, int max) {
        final List<Quake> sorted = new ArrayList<>(in);
        Collections.sort(sorted, new Comparator<Quake>() {
            @Override
            public int compare(Quake a, Quake b) {
                if (a.sig != b.sig)
                    return b.sig - a.sig;
                return Double.compare(b.mag, a.mag);
            }
        });
        final List<Quake> out = new ArrayList<>();
        for (Quake q : sorted) {
            boolean same = false;
            for (Quake k : out)
                if (Math.abs(q.time - k.time) <= 7L * 24 * 3600_000 && km(q, k) <= 50) {
                    same = true;
                    break;
                }
            if (!same)
                out.add(q);
            if (out.size() >= max)
                break;
        }
        return out;
    }

    private static double km(Quake a, Quake b) {
        final double dLat = Math.toRadians(b.lat - a.lat), dLon = Math.toRadians(b.lon - a.lon);
        final double h = Math.sin(dLat / 2) * Math.sin(dLat / 2) + Math.cos(Math.toRadians(a.lat))
                * Math.cos(Math.toRadians(b.lat)) * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return 2 * 6371.0088 * Math.asin(Math.min(1, Math.sqrt(h)));
    }

    /** {@code   M3.4, 5 km NW of Pasadena, CA; Nov 27 14:05; 2.1 mi N of the area}, with its USGS page. */
    private static String row(Quake q, Area area, boolean withYear) {
        final String when = new SimpleDateFormat(withYear ? "MMM d, yyyy" : "MMM d HH:mm", Locale.US)
                .format(new Date(q.time));
        final String where = q.d == 0 ? "in the area"
                : Units.distance(q.d) + " " + area.directionTo(q.lat, q.lon) + " of the area";
        final String text = "  " + mag(q) + (q.place.isEmpty() ? "" : ", " + q.place) + "; " + when + "; " + where;
        return q.url == null ? text : link(text, q.url);
    }

    /** The highest magnitude in a list; null for none. */
    static Quake largest(List<Quake> l) {
        Quake top = null;
        for (int i = 0; l != null && i < l.size(); i++)
            if (top == null || l.get(i).mag > top.mag)
                top = l.get(i);
        return top;
    }

    /** What USGS knows of its impact: {@code Felt by 12,999 people. Estimated impact: red (USGS PAGER).}
     * USGS's tsunami flag is left out: it marks a large quake in an ocean region, not
     * a tsunami or an alert. */
    static String impact(Quake q) {
        final StringBuilder b = new StringBuilder();
        if (q.felt > 0)
            b.append(String.format(Locale.US, "Felt by %,d %s.", q.felt, q.felt == 1 ? "person" : "people"));
        if (q.alert != null)
            b.append(b.length() > 0 ? " " : "").append("Estimated impact: ").append(q.alert).append(" (USGS PAGER).");
        return b.length() == 0 ? null : b.toString();
    }

    static String mag(Quake q) {
        return String.format(Locale.US, "M%.1f", q.mag);
    }

    private static String year(long t) {
        return new SimpleDateFormat("yyyy", Locale.US).format(new Date(t));
    }

    private static String iso(long t) {
        final SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(t));
    }
}
