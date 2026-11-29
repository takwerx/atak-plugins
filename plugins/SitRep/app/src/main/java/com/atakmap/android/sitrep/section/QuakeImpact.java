package com.atakmap.android.sitrep.section;

import com.atakmap.android.sitrep.Area;
import com.atakmap.android.sitrep.net.Http;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What a recent quake did HERE, from USGS PAGER and ShakeMap (operator, 2026-11-28,
 * with the PAGER one-pager of the M5.0 off Manhattan Beach): the shaking in the
 * area and at its center, the damage that shaking does, PAGER's alert, the people
 * exposed and the ground-failure alerts. (USGS's tsunami flag is set for inland
 * California quakes too, so it is not used; the Tsunami section carries real messages.)
 * Only for quakes USGS made a PAGER or ShakeMap for (about M4.5 and up, or widely
 * felt).
 */
final class QuakeImpact {

    private QuakeImpact() {
    }

    private static final String PRODUCT = "https://earthquake.usgs.gov/product/";

    /** USGS's words for each intensity, I to X+, as the PAGER page prints them. */
    static final String[] SHAKING = { "not felt", "weak", "weak", "light", "moderate", "strong", "very strong",
            "severe", "violent", "extreme" };
    /** Damage to resistant and to vulnerable buildings at each intensity (PAGER's table). */
    static final String[][] DAMAGE = { { "none", "none" }, { "none", "none" }, { "none", "none" },
            { "none", "none" }, { "very light", "light" }, { "light", "moderate" }, { "moderate", "moderate to heavy" },
            { "moderate to heavy", "heavy" }, { "heavy", "very heavy" }, { "very heavy", "very heavy" } };
    static final String[] ROMAN = { "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X+" };

    /** The lines for one quake, under a group line; empty when USGS has nothing for it. */
    static List<String> lines(Earthquakes.Quake q, Area area) throws java.io.IOException {
        final List<String> out = new ArrayList<>();
        if (q.id == null)
            return out;
        final JSONObject p;
        try {
            final JSONObject ev = new JSONObject(clean(Http.get(Earthquakes.QUERY + "&eventid=" + q.id)));
            p = ev.getJSONObject("properties");
        } catch (org.json.JSONException e) {
            throw new java.io.IOException("the earthquake detail is not valid JSON");
        }
        final JSONObject products = p.optJSONObject("products");
        if (products == null)
            return out;

        // Shaking here, from the ShakeMap intensity grid.
        final String grid = content(products, "shakemap", "download/coverage_mmi_low_res.covjson");
        if (grid != null) {
            final double[] here = shakingHere(clean(Http.get(grid)), area);
            if (here != null) {
                final int max = level(here[0]), mid = level(here[1]);
                out.add("  " + capital(SHAKING[max]) + " shaking (" + ROMAN[max] + ") in the area"
                        + (mid != max ? ", " + SHAKING[mid] + " (" + ROMAN[mid] + ") at its center." : "."));
                if (max >= 4)
                    out.add("  At " + ROMAN[max] + ": " + DAMAGE[max][0] + " damage to resistant buildings, "
                            + DAMAGE[max][1] + " to vulnerable ones.");
                else
                    out.add("  At " + ROMAN[max] + ": no damage expected.");
            }
        }

        // PAGER: the alert sentence and the people exposed.
        final String comments = content(products, "losspager", "json/comments.json");
        if (comments != null) {
            try {
                final String impact = new JSONObject(clean(Http.get(comments))).optString("impact1", "").trim();
                if (!impact.isEmpty())
                    out.add("  USGS PAGER: " + cut(impact, 240));
            } catch (org.json.JSONException e) {
                // left out
            }
        }
        final String exposures = content(products, "losspager", "json/exposures.json");
        if (exposures != null) {
            try {
                final String people = exposed(new JSONObject(clean(Http.get(exposures))));
                if (people != null)
                    out.add("  " + people);
            } catch (org.json.JSONException e) {
                // left out
            }
        }

        // Ground failure: landslide and liquefaction alert levels.
        final JSONObject gf = first(products, "ground-failure");
        if (gf != null) {
            final String ls = color(gf.optString("landslide-alert", "")), lq = color(gf.optString("liquefaction-alert", ""));
            if (ls != null || lq != null)
                out.add("  Ground failure (USGS): landslide " + (ls == null ? "not rated" : ls) + ", liquefaction "
                        + (lq == null ? "not rated" : lq) + ".");
        }

        if (q.url != null)
            out.add(Section.link("  Open the USGS PAGER page", q.url + "#pager"));
        return out;
    }

    /** {max in the area, at the center} from a ShakeMap CoverageJSON MMI grid; null when it does not cover the area. */
    static double[] shakingHere(String covjson, Area area) {
        try {
            final JSONObject c = new JSONObject(covjson);
            final JSONObject ax = c.getJSONObject("domain").getJSONObject("axes");
            final JSONObject x = ax.getJSONObject("x"), y = ax.getJSONObject("y");
            final double x0 = x.getDouble("start"), x1 = x.getDouble("stop"), y0 = y.getDouble("start"),
                    y1 = y.getDouble("stop");
            final int nx = x.getInt("num"), ny = y.getInt("num");
            final JSONObject mmi = c.getJSONObject("ranges").getJSONObject("MMI");
            final JSONArray names = mmi.optJSONArray("axisNames");
            if (names != null && !"y".equals(names.optString(0)))
                return null;
            final JSONArray v = mmi.getJSONArray("values");
            if (nx < 2 || ny < 2 || nx > 2000 || ny > 2000 || v.length() != nx * ny)
                return null;
            final double cLat = (area.south + area.north) / 2, cLon = (area.west + area.east) / 2;
            final double center = cell(v, nx, ny, x0, x1, y0, y1, cLat, cLon);
            if (Double.isNaN(center))
                return null;
            double max = center;
            final double dx = (x1 - x0) / (nx - 1), dy = (y1 - y0) / (ny - 1);
            for (int i = 0; i < ny; i++) {
                final double lat = y0 + i * dy;
                if (lat < area.south || lat > area.north)
                    continue;
                for (int j = 0; j < nx; j++) {
                    final double lon = x0 + j * dx;
                    if (lon < area.west || lon > area.east || !area.contains(lat, lon))
                        continue;
                    final double m = v.optDouble(i * nx + j, Double.NaN);
                    if (m > max)
                        max = m;
                }
            }
            return new double[] { max, center };
        } catch (org.json.JSONException e) {
            return null;
        }
    }

    private static double cell(JSONArray v, int nx, int ny, double x0, double x1, double y0, double y1, double lat,
            double lon) {
        final long i = Math.round((lat - y0) / (y1 - y0) * (ny - 1)), j = Math.round((lon - x0) / (x1 - x0) * (nx - 1));
        if (i < 0 || j < 0 || i >= ny || j >= nx)
            return Double.NaN;
        return v.optDouble((int) (i * nx + j), Double.NaN);
    }

    /** USGS rounds intensity to the nearest level: 4.5 is V. Index 0 is I. */
    static int level(double mmi) {
        return (int) Math.max(0, Math.min(9, Math.round(mmi) - 1));
    }

    /** {@code People exposed: 1,247,000 to moderate shaking (V), 42,000 to strong (VI).} The two strongest levels with people. */
    static String exposed(JSONObject ex) {
        final JSONObject pe = ex.optJSONObject("population_exposure");
        final JSONArray agg = pe == null ? null : pe.optJSONArray("aggregated_exposure");
        if (agg == null || agg.length() < 10)
            return null;
        final List<String> parts = new ArrayList<>();
        for (int k = 9; k >= 3 && parts.size() < 2; k--) {
            final long n = agg.optLong(k, 0);
            if (n < 1000)
                continue;
            parts.add(String.format(Locale.US, "%,d", Math.round(n / 1000.0) * 1000) + " to " + SHAKING[k]
                    + (parts.isEmpty() ? " shaking" : "") + " (" + ROMAN[k] + ")");
        }
        if (parts.isEmpty())
            return null;
        return "People exposed: " + (parts.size() == 1 ? parts.get(0) : parts.get(0) + ", " + parts.get(1)) + ".";
    }

    /** A product file's URL, on the USGS product server only. */
    private static String content(JSONObject products, String type, String file) {
        final JSONObject p = first(products, type);
        final JSONObject contents = p == null ? null : p.optJSONObject("contents");
        final JSONObject f = contents == null ? null : contents.optJSONObject(file);
        final String url = f == null ? null : f.optString("url", null);
        return url != null && url.startsWith(PRODUCT) && url.length() < 300 && !url.contains("..") ? url : null;
    }

    private static JSONObject first(JSONObject products, String type) {
        final JSONArray a = products.optJSONArray(type);
        final JSONObject o = a == null ? null : a.optJSONObject(0);
        if (o == null)
            return null;
        return "ground-failure".equals(type) ? o.optJSONObject("properties") : o;
    }

    private static String color(String s) {
        return s.matches("green|yellow|orange|red") ? s : null;
    }

    /** USGS files carry raw control characters a strict reader refuses; they mean nothing here. */
    static String clean(String body) {
        return body == null ? "" : body.replaceAll("[\\x00-\\x1F]", " ");
    }

    private static String cut(String s, int max) {
        s = s.replaceAll("[\\p{Cntrl}\\s]+", " ");
        return s.length() <= max ? s : s.substring(0, max).trim() + "...";
    }

    private static String capital(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }
}
