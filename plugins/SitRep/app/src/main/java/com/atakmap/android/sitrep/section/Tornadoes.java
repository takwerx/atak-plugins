package com.atakmap.android.sitrep.section;

import com.atakmap.android.sitrep.Area;
import com.atakmap.android.sitrep.Units;
import com.atakmap.android.sitrep.net.Esri;
import com.atakmap.android.sitrep.net.Http;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;

/**
 * Tornadoes, reported in words: what is going on (SPC's severe risk and tornado
 * probability for today and tomorrow), what has gone on (every tornado SPC has on
 * record since 1950 that came within reach, from the squares takwerx hosts, and
 * the NWS-surveyed ones since then from the Damage Assessment Toolkit).
 * Operator, 2026-11-28. Active warnings are in Alerts.
 */
public final class Tornadoes extends Section {

    static final String OUTLOOK = "https://mapservices.weather.noaa.gov/vector/rest/services/outlooks/SPC_wx_outlks/MapServer/";
    static final String SQUARES = "https://mapdepot.takwerx.org/sitrep/tornadoes/";
    static final String DAT = "https://services.dat.noaa.gov/arcgis/rest/services/nws_damageassessmenttoolkit/DamageViewer/FeatureServer/1";
    /** A track counts when it came this close to the area, or Nearby if wider. */
    static final double REACH_M = 10 * 1609.344;
    static final int RECORD = 5;
    /** SPC's categorical risk by its dn value. */
    static final String[] RISK = { "", "", "General thunderstorms", "Marginal risk", "Slight risk", "Enhanced risk",
            "Moderate risk", "", "High risk" };

    public Tornadoes() {
        super("tornadoes", "Tornadoes", true,
                "NOAA Storm Prediction Center: convective outlooks, and the Severe Weather Database of every US tornado "
                        + "since 1950; NWS Damage Assessment Toolkit for tornadoes surveyed since.");
        seeIn = null;
    }

    /** One tornado track. */
    static final class Track {
        int yr, mo, dy, mag, fat, inj, wid;
        double len, slat, slon, elat, elon, d;
        String st;

        String key() {
            return yr + "-" + mo + "-" + dy + "-" + Math.round(slat * 100) + "-" + Math.round(slon * 100);
        }
    }

    @Override
    public Result fetch(Area area) throws Exception {
        return fetch(area, 0);
    }

    @Override
    public Result fetch(Area area, int nearbyMiles) throws Exception {
        final double reach = Math.max(REACH_M, nearbyMiles * 1609.344);

        // Now: SPC day 1 and day 2.
        String day1 = null, day2 = null;
        int tor1 = 0, tor2 = 0;
        boolean outlookFailed = false;
        try {
            day1 = risk(maxDn(OUTLOOK + "1", area));
            tor1 = maxDn(OUTLOOK + "3", area);
            day2 = risk(maxDn(OUTLOOK + "9", area));
            tor2 = maxDn(OUTLOOK + "11", area);
        } catch (java.io.IOException e) {
            outlookFailed = true;
        }

        // History: SPC's record from the squares.
        final Manifest m = manifest();
        final List<Track> record = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        final double dLat = reach / 111_320d;
        final double dLon = reach / (111_320d * Math.max(0.05, Math.cos(Math.toRadians((area.south + area.north) / 2))));
        int squares = 0;
        for (int y = (int) Math.floor(area.south - dLat); y <= (int) Math.floor(area.north + dLat); y++)
            for (int x = (int) Math.floor(area.west - dLon); x <= (int) Math.floor(area.east + dLon); x++) {
                if (++squares > 64)
                    break;
                final String body;
                try {
                    body = Http.getGzip(SQUARES + "tiles/" + x + "_" + y + ".json.gz");
                } catch (Http.StatusException e) {
                    if (e.status == 404)
                        continue;   // no tornado on record in that square
                    throw e;
                }
                for (Track t : parse(body))
                    if (seen.add(t.key()) && near(area, t, reach))
                        record.add(t);
            }

        // Since the record ends: NWS surveys.
        List<Track> recent = null;
        try {
            recent = surveyed(area, reach, m.last + 1);
        } catch (java.io.IOException e) {
            // said below in one line
        }

        final List<Track> top = strongest(record, RECORD);
        int strong = 0;
        for (Track t : record)
            if (t.mag >= 3)
                strong++;

        final StringBuilder v = new StringBuilder();
        if (day1 != null)
            v.append(day1.isEmpty() ? "No severe risk today" : day1 + " today");
        else
            v.append(record.size()).append(" on record");
        if (!top.isEmpty())
            v.append("; strongest on record ").append(rating(top.get(0))).append(" (").append(top.get(0).yr).append(")");
        final Result r = new Result(v.toString(), day1 != null && !day1.isEmpty() ? day1 + " today" : null);

        r.line(GROUP + "Today and tomorrow (SPC): " + (outlookFailed ? "not available" : (day1.isEmpty() ? "no severe risk" : day1)));
        if (outlookFailed)
            r.line("  The SPC outlook did not answer.");
        else {
            r.line("  Today: " + (day1.isEmpty() ? "no severe thunderstorm risk" : day1)
                    + (tor1 > 0 ? "; tornado probability " + tor1 + "% within 25 mi of a point." : "."));
            r.line("  Tomorrow: " + (day2.isEmpty() ? "no severe thunderstorm risk" : day2)
                    + (tor2 > 0 ? "; tornado probability " + tor2 + "% within 25 mi of a point." : "."));
            r.line("  Active tornado warnings are under Alerts.");
        }

        if (recent == null)
            r.line("Surveyed since " + (m.last + 1) + ": not available now.");
        else {
            r.line(GROUP + "Surveyed since " + (m.last + 1) + ": " + recent.size());
            if (recent.isEmpty())
                r.line("  No surveyed tornado within " + Units.distance(reach) + " of the area.");
            for (int i = 0; i < recent.size() && i < 10; i++)
                r.line(row(recent.get(i), area, true));
        }

        r.line(GROUP + "Strongest and deadliest since " + m.first + ": "
                + (top.isEmpty() ? "none on record" : rating(top.get(0)) + " (" + top.get(0).yr + ")"));
        if (top.isEmpty())
            r.line("  No tornado on record within " + Units.distance(reach) + " of the area since " + m.first + ".");
        for (Track t : top)
            r.line(row(t, area, false));
        r.line("  " + record.size() + (record.size() == 1 ? " tornado" : " tornadoes") + " on record within "
                + Units.distance(reach) + " since " + m.first + ", " + strong + " of them F3/EF3 or stronger.");
        return r;
    }

    /** The highest dn of an outlook layer touching the area; 0 when none does. */
    private static int maxDn(String layer, Area area) throws java.io.IOException {
        int max = 0;
        for (JSONObject a : Esri.attributes(layer, "1=1", area, "dn"))
            max = Math.max(max, a.optInt("dn", 0));
        return max;
    }

    static String risk(int dn) {
        return dn >= 0 && dn < RISK.length ? RISK[dn] : "";
    }

    /** The manifest's years; the build's own years when it does not answer. */
    static final class Manifest {
        int first = 1950, last = 2024;
    }

    private static Manifest manifest() {
        final Manifest m = new Manifest();
        try {
            final JSONObject o = new JSONObject(Http.get(SQUARES + "tornadoes.json"));
            final int f = o.optInt("first", 1950), l = o.optInt("last", 2024);
            if (f >= 1900 && l >= f && l < 2200) {
                m.first = f;
                m.last = l;
            }
        } catch (Exception e) {
            // keep the defaults
        }
        return m;
    }

    /** One square's tracks, every field checked. */
    static List<Track> parse(String body) throws java.io.IOException {
        final JSONArray t;
        try {
            t = new JSONObject(body).optJSONArray("t");
        } catch (org.json.JSONException e) {
            throw new java.io.IOException("a tornado square is not valid JSON");
        }
        final List<Track> out = new ArrayList<>();
        for (int i = 0; t != null && i < t.length() && i < 20_000; i++) {
            final JSONArray a = t.optJSONArray(i);
            if (a == null || a.length() < 13)
                continue;
            final Track k = new Track();
            k.yr = a.optInt(0);
            k.mo = a.optInt(1);
            k.dy = a.optInt(2);
            k.mag = a.optInt(3, -9);
            k.fat = Math.max(0, a.optInt(4));
            k.inj = Math.max(0, a.optInt(5));
            k.len = Math.max(0, a.optDouble(6, 0));
            k.wid = Math.max(0, a.optInt(7));
            k.slat = a.optDouble(8, Double.NaN);
            k.slon = a.optDouble(9, Double.NaN);
            k.elat = a.optDouble(10, Double.NaN);
            k.elon = a.optDouble(11, Double.NaN);
            k.st = a.optString(12, "").replaceAll("[^A-Z]", "");
            if (k.yr < 1900 || k.mo < 1 || k.mo > 12 || !(Math.abs(k.slat) <= 90) || !(Math.abs(k.slon) <= 180)
                    || !(Math.abs(k.elat) <= 90) || !(Math.abs(k.elon) <= 180) || k.mag > 5)
                continue;
            out.add(k);
        }
        return out;
    }

    /** Whether the straight track came within reach of the area; sets its distance. */
    private static boolean near(Area area, Track t, double reach) {
        final int steps = (int) Math.min(200, Math.max(1, t.len * 1.609 / 1.0));
        double best = Double.MAX_VALUE;
        for (int i = 0; i <= steps; i++) {
            final double lat = t.slat + (t.elat - t.slat) * i / steps, lon = t.slon + (t.elon - t.slon) * i / steps;
            final double d = area.contains(lat, lon) ? 0 : area.distanceMeters(lat, lon);
            if (d < best)
                best = d;
            if (best == 0)
                break;
        }
        t.d = best;
        return best <= reach;
    }

    /** NWS-surveyed tracks from a year on, within reach, newest first. */
    private static List<Track> surveyed(Area area, double reach, int fromYear) throws java.io.IOException {
        final double dLat = reach / 111_320d;
        final double dLon = reach / (111_320d * Math.max(0.05, Math.cos(Math.toRadians((area.south + area.north) / 2))));
        final String form = "where=" + Esri.enc("stormdate >= DATE '" + fromYear + "-01-01'")
                + "&f=json&returnGeometry=false&outFields="
                + Esri.enc("stormdate,efnum,fatalities,injuries,length,width,startlat,startlon,endlat,endlon")
                + "&geometryType=esriGeometryEnvelope&inSR=4326&spatialRel=esriSpatialRelIntersects&geometry="
                + Esri.enc(String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", area.west - dLon, area.south - dLat,
                        area.east + dLon, area.north + dLat))
                + "&resultRecordCount=500";
        final JSONObject body;
        try {
            body = new JSONObject(Http.post(DAT + "/query", form));
        } catch (org.json.JSONException e) {
            throw new java.io.IOException("the damage survey answer is not valid JSON");
        }
        final JSONArray f = body.optJSONArray("features");
        if (f == null)
            throw new java.io.IOException("no features in the damage survey answer");
        final List<Track> out = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        final SimpleDateFormat ymd = new SimpleDateFormat("yyyy M d", Locale.US);
        ymd.setTimeZone(TimeZone.getTimeZone("UTC"));
        for (int i = 0; i < f.length(); i++) {
            final JSONObject a = f.optJSONObject(i) == null ? null : f.optJSONObject(i).optJSONObject("attributes");
            if (a == null || a.optLong("stormdate", 0) <= 0)
                continue;
            final Track t = new Track();
            final String[] d = ymd.format(new Date(a.optLong("stormdate"))).split(" ");
            t.yr = Integer.parseInt(d[0]);
            t.mo = Integer.parseInt(d[1]);
            t.dy = Integer.parseInt(d[2]);
            t.mag = a.optInt("efnum", -9);
            if (t.mag > 5 || t.mag < 0)
                t.mag = -9;
            t.fat = Math.max(0, a.optInt("fatalities", 0));
            t.inj = Math.max(0, a.optInt("injuries", 0));
            t.len = Math.max(0, a.optDouble("length", 0));
            t.wid = Math.max(0, (int) a.optDouble("width", 0));
            t.slat = a.optDouble("startlat", Double.NaN);
            t.slon = a.optDouble("startlon", Double.NaN);
            t.elat = a.optDouble("endlat", t.slat);
            t.elon = a.optDouble("endlon", t.slon);
            if (!(Math.abs(t.slat) <= 90) || !(Math.abs(t.slon) <= 180))
                continue;
            if (!(Math.abs(t.elat) <= 90) || !(Math.abs(t.elon) <= 180) || (t.elat == 0 && t.elon == 0)) {
                t.elat = t.slat;
                t.elon = t.slon;
            }
            t.st = "";
            if (seen.add(t.key()) && near(area, t, reach))
                out.add(t);
        }
        Collections.sort(out, new Comparator<Track>() {
            @Override
            public int compare(Track a, Track b) {
                return a.yr != b.yr ? b.yr - a.yr : a.mo != b.mo ? b.mo - a.mo : b.dy - a.dy;
            }
        });
        return out;
    }

    /** Strongest first, then deadliest, then most injured. */
    static List<Track> strongest(List<Track> in, int max) {
        final List<Track> s = new ArrayList<>(in);
        Collections.sort(s, new Comparator<Track>() {
            @Override
            public int compare(Track a, Track b) {
                if (a.mag != b.mag)
                    return b.mag - a.mag;
                if (a.fat != b.fat)
                    return b.fat - a.fat;
                return b.inj - a.inj;
            }
        });
        return new ArrayList<>(s.subList(0, Math.min(max, s.size())));
    }

    /** F before February 2007, EF from then; unrated when SPC has no rating. */
    static String rating(Track t) {
        if (t.mag < 0)
            return "unrated";
        final boolean ef = t.yr > 2007 || (t.yr == 2007 && t.mo >= 2);
        return (ef ? "EF" : "F") + t.mag;
    }

    /** {@code   EF5, May 22, 2011: 158 deaths, 1,150 injured; 21.6 mi path, 1,600 yd wide; in the area} */
    private static String row(Track t, Area area, boolean surveyed) {
        final StringBuilder b = new StringBuilder("  ").append(rating(t)).append(", ")
                .append(new SimpleDateFormat("MMM d, yyyy", Locale.US).format(date(t))).append(": ");
        if (t.fat > 0 || t.inj > 0)
            b.append(t.fat).append(t.fat == 1 ? " death, " : " deaths, ").append(String.format(Locale.US, "%,d", t.inj))
                    .append(" injured; ");
        if (t.len > 0)
            b.append(String.format(Locale.US, "%.1f mi path", t.len));
        if (t.wid > 0)
            b.append(String.format(Locale.US, ", %,d yd wide", t.wid));
        b.append("; ").append(t.d == 0 ? "through the area"
                : Units.distance(t.d) + " " + area.directionTo(t.slat, t.slon) + " of the area");
        return b.append('.').toString();
    }

    private static Date date(Track t) {
        final java.util.Calendar c = java.util.Calendar.getInstance(Locale.US);
        c.clear();
        c.set(t.yr, t.mo - 1, Math.max(1, t.dy), 12, 0);
        return c.getTime();
    }
}
