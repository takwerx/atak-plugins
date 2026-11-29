package com.atakmap.android.sitrep.section;

import com.atakmap.android.sitrep.Area;
import com.atakmap.android.sitrep.Units;
import com.atakmap.android.sitrep.net.Esri;
import com.atakmap.android.sitrep.net.Http;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Tsunami, reported in words (operator, 2026-11-28: "we aren't mapping, we are
 * reporting"): any NWS tsunami warning, advisory or watch on the area's zones;
 * whether the area is in its state's tsunami hazard zone (California CGS, Oregon
 * DOGAMI, Hawaii; Washington and Alaska publish no usable layer yet, the Atmosphere
 * survey of 2026-11-28); and the largest run-ups NOAA has on record near it.
 */
public final class Tsunami extends Section {

    static final String NWS = "https://api.weather.gov/alerts/active?event=Tsunami%20Warning,Tsunami%20Advisory,Tsunami%20Watch";
    static final String RUNUPS = "https://www.ngdc.noaa.gov/hazel/hazard-service/api/v1/tsunamis/runups";
    static final String EVENTS = "https://www.ngdc.noaa.gov/hazel/hazard-service/api/v1/tsunamis/events/";
    /**
     * The states' tsunami hazard zones as Atmosphere hosts them (one host, already
     * probed on FirstNet): California CGS, Oregon DOGAMI, Hawaii Statewide GIS. Built
     * by notes tools/build_tsunami_pack.py; 0.5-degree files listed in the manifest.
     */
    static final String ZONES = "https://mapdepot.takwerx.org/atmosphere/tsunami/";
    /** Run-ups count this far from the area: the coast beside a drawn inland edge. */
    static final double RUNUP_REACH_M = 20 * 1609.344;
    static final int RECORD = 5;

    public Tsunami() {
        super("tsunami", "Tsunami", true,
                "NWS tsunami messages (National Tsunami Warning Center); state tsunami evacuation zones (California Geological "
                        + "Survey, Oregon DOGAMI, Hawaii Statewide GIS, as Atmosphere hosts them); NOAA NCEI Global Historical "
                        + "Tsunami Database run-ups.");
    }

    @Override
    public Result fetch(Area area) throws Exception {
        // The area's states and NWS zones, as Alerts finds them.
        final Set<String> ugc = new HashSet<>();
        final Set<String> states = new LinkedHashSet<>();
        for (JSONObject c : Esri.attributes(Alerts.ZONES + "2", "1=1", area, "state,fips")) {
            final String st = c.optString("state", ""), fips = c.optString("fips", "");
            if (st.length() == 2 && fips.length() == 5) {
                states.add(st);
                ugc.add(st + "C" + fips.substring(2));
            }
        }
        for (JSONObject z : Esri.attributes(Alerts.ZONES + "8", "1=1", area, "state,zone")) {
            final String st = z.optString("state", ""), zone = z.optString("zone", "");
            if (st.length() == 2 && zone.length() == 3) {
                states.add(st);
                ugc.add(st + "Z" + zone);
            }
        }

        // 1. Messages in force.
        final List<String> messages = new ArrayList<>();
        final JSONArray feats = new JSONObject(Http.get(NWS)).optJSONArray("features");
        if (feats == null)
            throw new java.io.IOException("no features in the NWS answer");
        for (int i = 0; i < feats.length(); i++) {
            final JSONObject f = feats.optJSONObject(i);
            final JSONObject p = f == null ? null : f.optJSONObject("properties");
            if (p == null || "Test".equals(p.optString("status")) || !Alerts.inArea(f, p, area, ugc))
                continue;
            final String event = p.optString("event", "").replaceAll("[\\p{Cntrl}]+", " ").trim();
            final String head = p.isNull("headline") ? "" : p.optString("headline", "").trim();
            messages.add(event + (head.isEmpty() ? "" : ": " + cut(head, 200)));
        }

        // 2. The state hazard zone.
        Boolean inZone = null;
        final Set<String> zoneBy = new LinkedHashSet<>(), kinds = new LinkedHashSet<>();
        final List<String> zoneNotes = new ArrayList<>();
        try {
            final JSONObject man = new JSONObject(Http.get(ZONES + "tsunami.json"));
            final Set<String> covered = strings(man.optJSONArray("states")), notCovered = strings(man.optJSONArray("notCovered"));
            final Set<String> tiles = strings(man.optJSONArray("tiles"));
            final double size = man.optDouble("tile", 0.5);
            boolean mapped = false;
            for (String st : states) {
                if (covered.contains(st))
                    mapped = true;
                else if (notCovered.contains(st))
                    zoneNotes.add(name(st) + " publishes no tsunami hazard zone layer Sit Rep can read yet.");
            }
            if (mapped && size > 0) {
                inZone = false;
                for (int y = (int) Math.floor(area.south / size); y <= (int) Math.floor(area.north / size); y++)
                    for (int x = (int) Math.floor(area.west / size); x <= (int) Math.floor(area.east / size); x++) {
                        final String key = x + "_" + y;
                        if (!tiles.contains(key))
                            continue;
                        final JSONArray f = new JSONObject(Http.getGzip(ZONES + "tiles/" + key + ".json.gz")).optJSONArray("f");
                        for (int i = 0; f != null && i < f.length(); i++) {
                            final JSONObject z = f.optJSONObject(i);
                            if (z == null || !touches(area, z.optJSONArray("g")))
                                continue;
                            inZone = true;
                            final String a = z.optString("a", "").replaceAll("[\\p{Cntrl}]+", " ").trim();
                            if (a.length() > 0 && a.length() < 60)
                                zoneBy.add(a);
                            final String k = z.optString("k", "");
                            if (k.matches("local|distant|extreme"))
                                kinds.add(k);
                        }
                    }
                if (zoneBy.isEmpty())
                    zoneBy.add("the state");
            }
        } catch (java.io.IOException | org.json.JSONException e) {
            zoneNotes.add("State tsunami hazard zones: not available now.");
        }

        // 3. Run-ups on record near the area: the highest per tsunami.
        List<Runup> record = null;
        int recorded = 0;
        try {
            final List<Runup> all = runups(area);
            recorded = all.size();
            record = highestPerEvent(all, RECORD);
            for (Runup r : record)
                describe(r);
        } catch (java.io.IOException e) {
            // said below in one line
        }

        final boolean coastal = Boolean.TRUE.equals(inZone) || recorded > 0 || !messages.isEmpty();
        final StringBuilder v = new StringBuilder();
        if (!messages.isEmpty())
            v.append(messages.get(0).split(":")[0]).append(messages.size() > 1 ? " +" + (messages.size() - 1) : "");
        else
            v.append("No messages");
        if (Boolean.TRUE.equals(inZone))
            v.append("; in a hazard zone");
        if (record != null && !record.isEmpty())
            v.append("; highest run-up ").append(Units.distance(record.get(0).height)).append(" (")
                    .append(record.get(0).year).append(")");
        if (!coastal && record != null && zoneNotes.isEmpty()) {
            final Result inland = new Result("No tsunami hazard here", null);
            return inland.line("No tsunami hazard zone and no tsunami run-up on record in or near the area.");
        }
        final Result r = new Result(v.toString(), messages.isEmpty() ? null : messages.get(0).split(":")[0]);

        r.line(GROUP + "Messages in force: " + messages.size());
        if (messages.isEmpty())
            r.line("  No tsunami warning, advisory or watch for the area's zones.");
        for (String m : messages)
            r.line("  " + m);

        if (inZone != null) {
            r.line(GROUP + "Hazard zone: " + (inZone ? "part of the area is in it" : "the area is outside it"));
            if (inZone) {
                r.line("  Part of the area is in the state's tsunami evacuation zone: know the way to high ground.");
                if (kinds.contains("local"))
                    r.line("  Local zone: a tsunami from a nearby quake can arrive in minutes; leave when the ground shakes.");
                if (kinds.contains("distant"))
                    r.line("  Distant zone: a tsunami from far away gives hours; follow official messages.");
                if (kinds.contains("extreme"))
                    r.line("  Extreme zone: flooded only in the largest tsunamis.");
                r.line("  Mapped by: " + join(zoneBy) + ".");
            } else
                r.line("  No part of the area is in the state's tsunami evacuation zone.");
        }
        for (String n : zoneNotes)
            r.line(n);

        if (record == null)
            r.line("Run-ups on record: not available now.");
        else if (!record.isEmpty()) {
            r.line(GROUP + "Highest run-ups on record: " + Units.distance(record.get(0).height) + " ("
                    + record.get(0).year + ")");
            for (Runup u : record) {
                r.line("  " + Units.distance(u.height) + " at " + u.place + ", " + u.year
                        + (u.source != null ? "; from " + u.source : "")
                        + (u.mag > 0 ? String.format(Locale.US, " (M%.1f)", u.mag) : "") + ".");
                if (u.deaths > 0)
                    r.line("    " + String.format(Locale.US, "%,d", u.deaths) + (u.deaths == 1 ? " death" : " deaths")
                            + " from this tsunami.");
            }
            r.line("  " + recorded + (recorded == 1 ? " run-up" : " run-ups") + " on record in or near the area.");
        } else if (coastal)
            r.line("No tsunami run-up on record in or near the area.");
        return r;
    }

    /** Whether any ring of a hosted zone ({@code [[ring, hole...], ...]}, rings flat lon, lat) touches the area. */
    static boolean touches(Area area, JSONArray polys) {
        for (int i = 0; polys != null && i < polys.length(); i++) {
            final JSONArray poly = polys.optJSONArray(i);
            final JSONArray flat = poly == null ? null : poly.optJSONArray(0);
            if (flat == null || flat.length() < 6 || flat.length() > 400_000)
                continue;
            final JSONArray ring = new JSONArray();
            try {
                for (int k = 0; k + 1 < flat.length(); k += 2)
                    ring.put(new JSONArray().put(flat.optDouble(k)).put(flat.optDouble(k + 1)));
            } catch (org.json.JSONException e) {
                continue;   // a ring with a bad number
            }
            if (area.touches(ring))
                return true;
        }
        return false;
    }

    private static Set<String> strings(JSONArray a) {
        final Set<String> out = new LinkedHashSet<>();
        for (int i = 0; a != null && i < a.length() && i < 10_000; i++)
            out.add(a.optString(i, ""));
        return out;
    }

    private static String join(Set<String> s) {
        final StringBuilder b = new StringBuilder();
        for (String x : s)
            b.append(b.length() == 0 ? "" : ", ").append(x);
        return b.toString();
    }

    /** One measured run-up: the water's height above sea level where it reached land. */
    static final class Runup {
        double height, lat, lon, mag;
        int year, event, deaths;
        String place, source;
    }

    private static List<Runup> runups(Area area) throws java.io.IOException {
        final double dLat = RUNUP_REACH_M / 111_320d;
        final double dLon = RUNUP_REACH_M / (111_320d * Math.max(0.05, Math.cos(Math.toRadians((area.south + area.north) / 2))));
        final String url = String.format(Locale.US, "%s?minLatitude=%.4f&maxLatitude=%.4f&minLongitude=%.4f&maxLongitude=%.4f",
                RUNUPS, area.south - dLat, area.north + dLat, area.west - dLon, area.east + dLon);
        final List<Runup> out = new ArrayList<>();
        for (Runup u : parse(Http.get(url)))
            if (area.contains(u.lat, u.lon) || area.distanceMeters(u.lat, u.lon) <= RUNUP_REACH_M)
                out.add(u);
        return out;
    }

    /** NOAA's run-ups with a measured height, every field checked. */
    static List<Runup> parse(String body) throws java.io.IOException {
        final JSONArray items;
        try {
            items = new JSONObject(QuakeImpact.clean(body)).optJSONArray("items");
        } catch (org.json.JSONException e) {
            throw new java.io.IOException("the tsunami run-up answer is not valid JSON");
        }
        final List<Runup> out = new ArrayList<>();
        for (int i = 0; items != null && i < items.length() && i < 5000; i++) {
            final JSONObject o = items.optJSONObject(i);
            // NOAA's event validity: 4 definite, 3 probable, 2 questionable, 1 very
            // doubtful, 0 erroneous (Newport Beach 1934, 12 m, was a 0). Only 3 and 4.
            if (o == null || o.isNull("runupHt") || "y".equalsIgnoreCase(o.optString("doubtful"))
                    || o.optInt("sourceEventValidity", 0) < 3)
                continue;
            final Runup u = new Runup();
            u.height = o.optDouble("runupHt", Double.NaN);
            u.lat = o.optDouble("latitude", Double.NaN);
            u.lon = o.optDouble("longitude", Double.NaN);
            u.year = o.optInt("year", 0);
            u.event = o.optInt("tsunamiEventId", 0);
            u.mag = o.optDouble("sourceEqMagnitude", 0);
            if (!(u.height > 0 && u.height < 600) || !(Math.abs(u.lat) <= 90) || !(Math.abs(u.lon) <= 180) || u.year == 0)
                continue;
            u.place = title(o.optString("locationName", "").replaceAll("[\\p{Cntrl}\\s]+", " ").trim());
            if (u.place.length() > 60)
                u.place = u.place.substring(0, 60);
            out.add(u);
        }
        return out;
    }

    /** The highest run-up of each tsunami, highest first. */
    static List<Runup> highestPerEvent(List<Runup> in, int max) {
        final Map<Integer, Runup> best = new LinkedHashMap<>();
        for (Runup u : in) {
            final Integer k = u.event != 0 ? u.event : -u.year;
            final Runup b = best.get(k);
            if (b == null || u.height > b.height)
                best.put(k, u);
        }
        final List<Runup> out = new ArrayList<>(best.values());
        Collections.sort(out, new Comparator<Runup>() {
            @Override
            public int compare(Runup a, Runup b) {
                return Double.compare(b.height, a.height);
            }
        });
        return new ArrayList<>(out.subList(0, Math.min(max, out.size())));
    }

    /** The tsunami's source region and deaths, from its NOAA event record; left blank on any failure. */
    private static void describe(Runup u) {
        if (u.event <= 0)
            return;
        try {
            final JSONObject e = new JSONObject(QuakeImpact.clean(Http.get(EVENTS + u.event)));
            final String where = e.optString("locationName", "").replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
            if (!where.isEmpty() && where.length() < 60)
                u.source = title(where);
            u.deaths = Math.max(0, Math.min(1_000_000, e.optInt("deathsTotal", e.optInt("deaths", 0))));
            if (u.mag <= 0)
                u.mag = e.optDouble("eqMagnitude", 0);
        } catch (Exception ex) {
            // the run-up stands without them
        }
    }

    /** {@code SANTA MONICA, CA} as {@code Santa Monica, CA}. */
    static String title(String s) {
        final StringBuilder b = new StringBuilder();
        boolean afterComma = false;
        for (String w : s.toLowerCase(Locale.US).split(" ")) {
            if (w.isEmpty())
                continue;
            if (b.length() > 0)
                b.append(' ');
            // A state code follows a comma: SANTA MONICA, CA.
            b.append(afterComma && w.matches("[a-z]{2}") ? w.toUpperCase(Locale.US)
                    : Character.toUpperCase(w.charAt(0)) + w.substring(1));
            afterComma = w.endsWith(",");
        }
        return b.toString();
    }

    private static String name(String st) {
        return "WA".equals(st) ? "Washington" : "AK".equals(st) ? "Alaska" : st;
    }

    private static String cut(String s, int max) {
        s = s.replaceAll("[\\p{Cntrl}\\s]+", " ");
        return s.length() <= max ? s : s.substring(0, max).trim() + "...";
    }
}
