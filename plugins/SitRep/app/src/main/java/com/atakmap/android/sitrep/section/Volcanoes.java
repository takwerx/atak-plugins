package com.atakmap.android.sitrep.section;

import com.atakmap.android.sitrep.Area;
import com.atakmap.android.sitrep.Units;
import com.atakmap.android.sitrep.net.Http;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Volcanoes, reported in words: what is going on (each US volcano within 100 mi,
 * its USGS alert level and color and USGS's notice when raised, and USGS's threat
 * rating), what has gone on (its last confirmed eruption and its largest, from the
 * Smithsonian Global Volcanism Program, whose volcano numbers USGS uses).
 * Operator, 2026-11-28.
 */
public final class Volcanoes extends Section {

    static final String USGS = "https://volcanoes.usgs.gov/vsc/api/volcanoApi/geojson";
    static final String GVP = "https://webservices.volcano.si.edu/geoserver/GVP-VOTW/ows?service=WFS&version=2.0.0"
            + "&request=GetFeature&typeName=GVP-VOTW:Smithsonian_VOTW_Holocene_Eruptions&outputFormat=application/json"
            + "&propertyName=Volcano_Number,ExplosivityIndexMax,StartDateYear,EndDateYear,Activity_Type&count=3000&CQL_FILTER=";
    /** Ash, lahars and evacuation reach well past the mountain. */
    static final double REACH_M = 100 * 1609.344;
    static final int LISTED = 5;

    public Volcanoes() {
        super("volcanoes", "Volcanoes", true,
                "USGS Volcano Hazards Program: alert levels, aviation color codes and threat ratings (NVEWS); Smithsonian "
                        + "Global Volcanism Program, Volcanoes of the World: eruption history.");
        seeIn = null;
    }

    /** One volcano near the area. */
    static final class Volcano {
        String name, number, alert, color, threat, synopsis;
        double lat, lon, d;
        int lastYear = Integer.MIN_VALUE, lastEnd = Integer.MIN_VALUE, maxVei = -1, maxVeiYear;
        boolean ongoing;
    }

    @Override
    public Result fetch(Area area) throws Exception {
        final List<Volcano> near = near(area, parse(Http.get(USGS)));
        if (near.isEmpty()) {
            final Result none = new Result("None within " + Units.distance(REACH_M), null);
            return none.line("No US volcano within " + Units.distance(REACH_M) + " of the area.");
        }
        boolean historyFailed = false;
        try {
            history(near);
        } catch (java.io.IOException | org.json.JSONException e) {
            historyFailed = true;
        }

        final Volcano first = near.get(0);
        int raised = 0;
        for (Volcano v : near)
            if (raised(v))
                raised++;
        final String value = (raised > 0 ? raised + " at a raised alert level; " : "") + first.name + " "
                + Units.distance(first.d) + ": " + level(first);
        final Result r = new Result(value, raised > 0 ? raised + " volcano alert" + (raised == 1 ? "" : "s") : null);

        for (int i = 0; i < near.size() && i < LISTED; i++) {
            final Volcano v = near.get(i);
            r.line(GROUP + v.name + ": " + level(v) + ", " + (v.d == 0 ? "in the area" : Units.distance(v.d) + " from the area"));
            r.line("  USGS alert level " + v.alert + ", aviation color " + v.color + "."
                    + (v.threat != null ? " USGS threat rating: " + v.threat + "." : ""));
            if (v.synopsis != null && raised(v))
                r.line("  " + v.synopsis);
            if (historyFailed)
                r.line("  Eruption history not available now.");
            else if (v.lastYear == Integer.MIN_VALUE)
                r.line("  No confirmed eruption in the last 12,000 years on record.");
            else {
                r.line("  Last eruption: " + (v.ongoing ? "ongoing since " + year(v.lastYear)
                        : year(v.lastYear) + (v.lastEnd > v.lastYear ? " to " + year(v.lastEnd) : "")) + ".");
                if (v.maxVei >= 0)
                    r.line("  Largest on record: VEI " + v.maxVei + " (" + year(v.maxVeiYear) + "), " + vei(v.maxVei) + ".");
            }
        }
        if (near.size() > LISTED)
            r.line("... and " + (near.size() - LISTED) + " more within " + Units.distance(REACH_M) + ".");
        return r;
    }

    /** USGS's volcano list, every field checked. */
    static List<Volcano> parse(String body) throws java.io.IOException {
        final JSONArray f;
        try {
            f = new JSONObject(QuakeImpact.clean(body)).optJSONArray("features");
        } catch (org.json.JSONException e) {
            throw new java.io.IOException("the USGS volcano list is not valid JSON");
        }
        final List<Volcano> out = new ArrayList<>();
        for (int i = 0; f != null && i < f.length() && i < 2000; i++) {
            final JSONObject e = f.optJSONObject(i);
            final JSONObject p = e == null ? null : e.optJSONObject("properties");
            final JSONArray c = e == null || e.optJSONObject("geometry") == null ? null
                    : e.optJSONObject("geometry").optJSONArray("coordinates");
            if (p == null || c == null || c.length() < 2)
                continue;
            final Volcano v = new Volcano();
            v.lon = c.optDouble(0, Double.NaN);
            v.lat = c.optDouble(1, Double.NaN);
            v.name = text(p.optString("volcanoName", ""), 50);
            v.number = p.optString("vnum", "");
            v.alert = word(p.optString("alertLevel", ""));
            v.color = word(p.optString("colorCode", ""));
            final String t = p.isNull("nvewsThreat") ? "" : text(p.optString("nvewsThreat", ""), 40);
            v.threat = t.isEmpty() || t.equalsIgnoreCase("unassigned") ? null : t.replace(" Threat", "").toLowerCase(Locale.US);
            final String syn = p.isNull("noticeSynopsis") ? "" : text(p.optString("noticeSynopsis", ""), 300);
            v.synopsis = syn.isEmpty() ? null : syn;
            if (!(Math.abs(v.lat) <= 90) || !(Math.abs(v.lon) <= 180) || v.name.isEmpty() || !v.number.matches("\\d{6}"))
                continue;
            out.add(v);
        }
        return out;
    }

    /** The volcanoes within reach, raised ones first, then nearest. */
    private static List<Volcano> near(Area area, List<Volcano> all) {
        final List<Volcano> out = new ArrayList<>();
        for (Volcano v : all) {
            v.d = area.contains(v.lat, v.lon) ? 0 : area.distanceMeters(v.lat, v.lon);
            if (v.d <= REACH_M)
                out.add(v);
        }
        Collections.sort(out, new Comparator<Volcano>() {
            @Override
            public int compare(Volcano a, Volcano b) {
                if (raised(a) != raised(b))
                    return raised(a) ? -1 : 1;
                return Double.compare(a.d, b.d);
            }
        });
        return out;
    }

    /** Last confirmed eruption and largest, from the Smithsonian record. */
    private static void history(List<Volcano> near) throws java.io.IOException, org.json.JSONException {
        final Map<String, Volcano> byNumber = new HashMap<>();
        final StringBuilder in = new StringBuilder();
        for (int i = 0; i < near.size() && i < LISTED; i++) {
            byNumber.put(near.get(i).number, near.get(i));
            in.append(in.length() == 0 ? "" : ",").append(near.get(i).number);
        }
        final String filter = "Volcano_Number IN (" + in + ") AND Activity_Type='Confirmed Eruption'";
        final JSONArray f = new JSONObject(QuakeImpact.clean(Http.get(GVP + URLEncoder.encode(filter, "UTF-8"))))
                .optJSONArray("features");
        for (int i = 0; f != null && i < f.length(); i++) {
            final JSONObject p = f.optJSONObject(i) == null ? null : f.optJSONObject(i).optJSONObject("properties");
            if (p == null)
                continue;
            final Volcano v = byNumber.get(String.valueOf(p.optInt("Volcano_Number", -1)));
            if (v == null || p.isNull("StartDateYear"))
                continue;
            final int start = p.optInt("StartDateYear"), vei = p.isNull("ExplosivityIndexMax") ? -1 : p.optInt("ExplosivityIndexMax", -1);
            if (start > v.lastYear) {
                v.lastYear = start;
                // No end year means ongoing only for a recent start; on an old
                // eruption it means the end is not known (Mount Adams, 950).
                v.ongoing = p.isNull("EndDateYear")
                        && start >= java.util.Calendar.getInstance().get(java.util.Calendar.YEAR) - 10;
                v.lastEnd = v.ongoing ? Integer.MIN_VALUE : p.optInt("EndDateYear", start);
            }
            if (vei > v.maxVei || (vei == v.maxVei && start > v.maxVeiYear)) {
                v.maxVei = vei;
                v.maxVeiYear = start;
            }
        }
    }

    static boolean raised(Volcano v) {
        return v.color.equals("yellow") || v.color.equals("orange") || v.color.equals("red")
                || v.alert.equals("advisory") || v.alert.equals("watch") || v.alert.equals("warning");
    }

    private static String level(Volcano v) {
        if (raised(v))
            return v.alert.toUpperCase(Locale.US) + " (" + v.color + ")";
        return v.threat != null ? "normal, " + v.threat + " threat" : "normal";
    }

    /** {@code 1980}, {@code 2340 BCE}. */
    static String year(int y) {
        return y < 0 ? (-y) + " BCE" : String.valueOf(y);
    }

    /** What a VEI means, in words. */
    static String vei(int v) {
        switch (v) {
            case 0:
                return "a gentle lava flow";
            case 1:
            case 2:
                return "a small explosive eruption";
            case 3:
                return "a moderate explosive eruption";
            case 4:
                return "a large explosive eruption";
            case 5:
                return "a very large explosive eruption (like Mount St. Helens in 1980)";
            default:
                return "a colossal eruption";
        }
    }

    private static String word(String s) {
        s = s.trim().toLowerCase(Locale.US);
        return s.isEmpty() || s.equals("unassigned") ? "not assigned" : s.replaceAll("[^a-z ]", "");
    }

    private static String text(String s, int max) {
        s = s.replaceAll("[\\p{Cntrl}\\s]+", " ").trim();
        return s.length() <= max ? s : s.substring(0, max).trim() + "...";
    }
}
