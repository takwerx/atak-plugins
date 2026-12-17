package com.atakmap.android.sitrep.section;

import com.atakmap.android.sitrep.Area;
import com.atakmap.android.sitrep.net.Esri;
import com.atakmap.android.sitrep.net.Http;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Drought, reported in words, per county of the area: this week's US Drought
 * Monitor levels, the worst drought the county has had since the Monitor began in
 * 2000, and how many weeks it has spent in drought. Operator, 2026-11-28.
 */
public final class Drought extends Section {

    static final String USDM = "https://usdmdataservices.unl.edu/api/CountyStatistics/GetDroughtSeverityStatisticsByAreaPercent"
            + "?statisticsType=1&startdate=1/1/2000&enddate=";
    static final String[] LEVEL = { "abnormally dry (D0)", "moderate drought (D1)", "severe drought (D2)",
            "extreme drought (D3)", "exceptional drought (D4)" };
    /** The worst level counts once it covers this share of the county. */
    static final double WORST_SHARE = 10;
    static final int COUNTIES = 3;

    public Drought() {
        super("drought", "Drought", true,
                "US Drought Monitor (National Drought Mitigation Center, NOAA, USDA), county statistics, weekly since 2000.");
    }

    /** One county's record. */
    static final class County {
        String name, fips;
        /** This week's percent in D0..D4 (each level alone). */
        double[] now;
        String nowDate;
        int worst = -1, droughtWeeks, weeks;
        double worstShare;
        String worstDate;
    }

    @Override
    public Result fetch(Area area) throws Exception {
        final Map<String, String> fips = new LinkedHashMap<>();
        for (JSONObject c : Esri.attributes(Alerts.ZONES + "2", "1=1", area, "state,fips,countyname"))
            if (c.optString("fips", "").matches("\\d{5}") && fips.size() < COUNTIES)
                fips.put(c.optString("fips"), c.optString("countyname", c.optString("fips")).trim());
        if (fips.isEmpty()) {
            final Result r = new Result("Not published here", null);
            r.notPublishedHere = true;
            return r.line("The US Drought Monitor covers the United States.");
        }
        final String end = new SimpleDateFormat("M/d/yyyy", Locale.US).format(new Date());
        final List<County> counties = new ArrayList<>();
        for (Map.Entry<String, String> e : fips.entrySet()) {
            final County c = parse(Http.get(USDM + end + "&aoi=" + e.getKey()));
            if (c == null)
                continue;
            c.fips = e.getKey();
            if (c.name == null || c.name.isEmpty())
                c.name = e.getValue();
            counties.add(c);
        }
        if (counties.isEmpty())
            throw new java.io.IOException("no Drought Monitor statistics for the area's counties");

        int nowWorst = -1, everWorst = -1;
        String everDate = null;
        for (County c : counties) {
            nowWorst = Math.max(nowWorst, worstNow(c));
            if (c.worst > everWorst) {
                everWorst = c.worst;
                everDate = c.worstDate;
            }
        }
        final String value = (nowWorst >= 1 ? capital(LEVEL[nowWorst]) + " this week" : "No drought this week")
                + (everWorst >= 1 ? "; worst since 2000 " + LEVEL[everWorst].replaceAll(".*\\((D\\d)\\)", "$1")
                        + " (" + everDate.substring(everDate.length() - 4) + ")" : "");
        final Result r = new Result(value, nowWorst >= 1 ? LEVEL[nowWorst] : null);
        for (County c : counties) {
            r.line(GROUP + c.name + ": " + (worstNow(c) >= 1 ? LEVEL[worstNow(c)] : worstNow(c) == 0 ? "abnormally dry" : "no drought"));
            r.line("  This week (" + c.nowDate + "): " + shares(c.now) + ".");
            if (c.worst >= 1)
                r.line("  Worst since 2000: " + LEVEL[c.worst] + " over " + Math.round(c.worstShare) + "% of the county, "
                        + c.worstDate + ".");
            else
                r.line("  No drought has covered " + Math.round(WORST_SHARE) + "% of the county since 2000.");
            r.line("  In drought (D1 or worse over part of the county) " + c.droughtWeeks + " of " + c.weeks
                    + " weeks since 2000.");
        }
        return r;
    }

    /** The Monitor's CSV for one county, newest week first; null when it has no rows. */
    static County parse(String csv) throws java.io.IOException {
        if (csv == null || csv.trim().startsWith("<") || csv.trim().startsWith("{"))
            throw new java.io.IOException("the Drought Monitor answer is not CSV");
        final String[] lines = csv.split("\r?\n");
        final County c = new County();
        final SimpleDateFormat in = new SimpleDateFormat("yyyyMMdd", Locale.US), out = new SimpleDateFormat("MMM d, yyyy", Locale.US);
        for (int i = 1; i < lines.length && i < 3000; i++) {
            final String[] f = lines[i].split(",");
            if (f.length < 10 || !f[0].matches("\\d{8}"))
                continue;
            final double[] p = new double[5];
            try {
                for (int k = 0; k < 5; k++)
                    p[k] = Math.max(0, Math.min(100, Double.parseDouble(f[5 + k])));
            } catch (NumberFormatException e) {
                continue;
            }
            String date;
            try {
                date = out.format(in.parse(f[0]));
            } catch (java.text.ParseException e) {
                continue;
            }
            c.weeks++;
            if (c.now == null) {
                c.now = p;
                c.nowDate = date;
                c.name = f[2].replaceAll("[^A-Za-z .'-]", "").trim();
            }
            if (p[1] + p[2] + p[3] + p[4] > 0)
                c.droughtWeeks++;
            // The highest level covering WORST_SHARE of the county (that level or worse).
            double atOrWorse = 0;
            for (int k = 4; k >= 1; k--) {
                atOrWorse += p[k];
                if (atOrWorse >= WORST_SHARE) {
                    if (k > c.worst || (k == c.worst && atOrWorse > c.worstShare)) {
                        c.worst = k;
                        c.worstShare = atOrWorse;
                        c.worstDate = date;
                    }
                    break;
                }
            }
        }
        return c.now == null ? null : c;
    }

    /** The highest level present this week; 0 abnormally dry, -1 none. */
    static int worstNow(County c) {
        for (int k = 4; k >= 0; k--)
            if (c.now[k] > 0)
                return k;
        return -1;
    }

    /** {@code 12% severe drought (D2), 40% moderate drought (D1)}, or no drought. */
    static String shares(double[] p) {
        final StringBuilder b = new StringBuilder();
        for (int k = 4; k >= 0; k--) {
            if (p[k] < 0.5)
                continue;
            b.append(b.length() == 0 ? "" : ", ").append(Math.round(p[k])).append("% ").append(LEVEL[k]);
        }
        return b.length() == 0 ? "no drought or dryness" : b.toString();
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
