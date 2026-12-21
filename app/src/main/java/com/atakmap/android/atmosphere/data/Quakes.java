package com.atakmap.android.atmosphere.data;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * USGS earthquakes: the summary feeds the Earthquake Hazards Program publishes
 * every minute (every quake of the past day or week, or those of M2.5 and up for
 * the past month), and, for the larger ones, the ShakeMap's intensity contours.
 *
 * <p>Drawn the way USGS's own map draws them: a circle sized by magnitude, colored
 * by age (past hour red, past day orange, past week yellow, older white); the
 * contours in the ShakeMap's intensity colors, with the Roman numeral.
 *
 * <p>No Android types.
 */
public final class Quakes {

    public static final String HOST = "earthquake.usgs.gov";
    private static final String FEEDS = "https://" + HOST + "/earthquakes/feed/v1.0/summary/";

    /** The feed for the day row's pick, 1 to 3: past day, past week, past month (M2.5+). */
    public static String url(int window) {
        switch (window) {
            case 1:
                return FEEDS + "all_hour.geojson";
            case 2:
                return FEEDS + "all_day.geojson";
            case 4:
                return FEEDS + "2.5_month.geojson";
            default:
                return FEEDS + "all_week.geojson";
        }
    }

    public static final String[] WINDOWS = { "Past hour", "Past day", "Past week", "Past month" };
    public static final String[] FLOORS = { "All", "M1+", "M2.5+", "M4.5+",
            "M5.5+" };
    public static final double[] FLOOR_MAG = { -10d, 1d, 2.5d, 4.5d, 5.5d };

    /** USGS's age colors: past hour, past day, past week, older. */
    public static final String[] AGES = { "Past hour", "Past day", "Past week", "Older" };
    public static final int[] AGE_COLORS = { 0xFFFF0000, 0xFFFFA500, 0xFFFFFF00, 0xFFFFFFFF };

    public static int age(long time, long now) {
        final long a = now - time;
        if (a <= 60L * 60 * 1000)
            return 0;
        if (a <= 24L * 60 * 60 * 1000)
            return 1;
        if (a <= 7L * 24 * 60 * 60 * 1000)
            return 2;
        return 3;
    }

    /** The ShakeMap intensity colors, I to X+, as USGS prints them. */
    private static final int[] MMI_COLORS = { 0xFFFFFFFF, 0xFFBFCCFF, 0xFFBFCCFF, 0xFFA0E6FF,
            0xFF80FFFF, 0xFF7AFF93, 0xFFFFFF00, 0xFFFFC800, 0xFFFF9100, 0xFFFF0000 };

    public static int mmiColor(double mmi) {
        final int i = Math.max(1, Math.min(10, (int) Math.round(mmi)));
        return MMI_COLORS[i - 1];
    }

    private static final String[] ROMAN = { "I", "II", "III", "IV", "V", "VI", "VII", "VIII",
            "IX", "X" };

    /**
     * The intensity in Roman numerals, as USGS prints it. Roman on purpose: it keeps
     * a ring's intensity from reading as a magnitude beside an "M 5.0" pill (operator
     * kept them, 2026-11-28, with the rings on their own switch and key).
     */
    public static String roman(double mmi) {
        final int i = Math.max(1, Math.min(10, (int) Math.round(mmi)));
        return ROMAN[i - 1] + (mmi >= 10.5 ? "+" : "");
    }

    /**
     * The shaking key, {text, color}: II to X+ as the rings draw them (I is "not
     * felt" and never drawn; II and III share USGS's color and word). Each numeral
     * carries its plain number, "V / 5" (operator, 2026-11-28).
     */
    public static String[][] shakingKey() {
        final String[][] out = new String[9][];
        out[0] = new String[] { "II-III / 2-3  Weak: felt by a few people at rest",
                String.valueOf(MMI_COLORS[1]) };
        final String[] what = { "Light: felt indoors by most, dishes rattle",
                "Moderate: felt by nearly everyone, some dishes break",
                "Strong: felt by all, furniture moves, slight damage",
                "Very strong: damage in poorly built structures",
                "Severe: considerable damage, chimneys fall",
                "Violent: heavy damage, buildings shift off foundations",
                "Extreme: most masonry structures destroyed" };
        for (int i = 4; i <= 10; i++)
            out[i - 3] = new String[] { ROMAN[i - 1] + (i == 10 ? "+" : "") + " / " + i
                    + (i == 10 ? "+" : "") + "  " + what[i - 4],
                    String.valueOf(MMI_COLORS[i - 1]) };
        out[8] = new String[] { "Rings show how hard the ground shook at that place (intensity),"
                + " not the magnitude. From the USGS ShakeMap, for the largest quakes.", "0" };
        return out;
    }

    /** What an intensity feels like, USGS's words. */
    public static String shaking(double mmi) {
        final int i = Math.max(1, Math.min(10, (int) Math.round(mmi)));
        switch (i) {
            case 1:
                return "Not felt";
            case 2:
            case 3:
                return "Weak";
            case 4:
                return "Light";
            case 5:
                return "Moderate";
            case 6:
                return "Strong";
            case 7:
                return "Very strong";
            case 8:
                return "Severe";
            case 9:
                return "Violent";
            default:
                return "Extreme";
        }
    }

    private static final java.util.regex.Pattern KM_PLACE =
            java.util.regex.Pattern.compile("^(\\d+(?:\\.\\d+)?)\\s*km\\s+(.*)$");

    /**
     * USGS writes "16 km WSW of Olancha, CA"; the crews read miles (operator,
     * 2026-10-12). Whole miles, the rest of the phrase as USGS wrote it.
     */
    public static String placeInMiles(String place) {
        if (place == null)
            return "";
        final java.util.regex.Matcher m = KM_PLACE.matcher(place.trim());
        if (!m.matches())
            return place;
        try {
            final double mi = Double.parseDouble(m.group(1)) * 0.621371;
            return Math.round(mi) + " mi " + m.group(2);
        } catch (NumberFormatException e) {
            return place;
        }
    }

    public static final class Quake {
        public final String id, place, magType, status, alert, url, detail;
        public final double mag, depthKm, lat, lon, cdi, mmi;
        public final long time;
        public final int felt, tsunami;
        public final boolean shakeMap;
        /** USGS ran PAGER for this quake: the feed's types name losspager. */
        public final boolean pager;

        Quake(String id, String place, String magType, String status, String alert, String url,
                String detail, double mag, double depthKm, double lat, double lon, double cdi,
                double mmi, long time, int felt, int tsunami, boolean shakeMap, boolean pager) {
            this.id = id;
            this.place = placeInMiles(place);
            this.magType = magType;
            this.status = status;
            this.alert = alert;
            this.url = url;
            this.detail = detail;
            this.mag = mag;
            this.depthKm = depthKm;
            this.lat = lat;
            this.lon = lon;
            this.cdi = cdi;
            this.mmi = mmi;
            this.time = time;
            this.felt = felt;
            this.tsunami = tsunami;
            this.shakeMap = shakeMap;
            this.pager = pager;
        }

        /** "M 4.5" the way USGS writes it. */
        public String magnitude() {
            return String.format(java.util.Locale.US, "M %.1f", mag);
        }
    }

    public static List<Quake> parse(String body) {
        final List<Quake> out = new ArrayList<>();
        if (body == null || body.isEmpty())
            return out;
        try {
            final JSONArray fs = new JSONObject(body).optJSONArray("features");
            if (fs == null)
                return out;
            for (int i = 0; i < fs.length(); i++) {
                final JSONObject f = fs.optJSONObject(i);
                if (f == null)
                    continue;
                final JSONObject p = f.optJSONObject("properties");
                final JSONObject g = f.optJSONObject("geometry");
                if (p == null || g == null)
                    continue;
                final JSONArray c = g.optJSONArray("coordinates");
                if (c == null || c.length() < 2)
                    continue;
                final double lon = c.optDouble(0, Double.NaN), lat = c.optDouble(1, Double.NaN);
                final double depth = c.length() > 2 ? c.optDouble(2, Double.NaN) : Double.NaN;
                final double mag = p.optDouble("mag", Double.NaN);
                if (Double.isNaN(lat) || Double.isNaN(lon) || Double.isNaN(mag))
                    continue;
                final String type = StormReports.text(p, "type");
                if (!type.isEmpty() && !"earthquake".equals(type))
                    continue;
                final String types = "," + StormReports.text(p, "types") + ",";
                out.add(new Quake(f.optString("id", ""), StormReports.text(p, "place"),
                        StormReports.text(p, "magType"), StormReports.text(p, "status"),
                        StormReports.text(p, "alert"), StormReports.text(p, "url"),
                        StormReports.text(p, "detail"), mag, depth, lat, lon,
                        p.optDouble("cdi", Double.NaN), p.optDouble("mmi", Double.NaN),
                        p.optLong("time", 0), p.optInt("felt", 0), p.optInt("tsunami", 0),
                        types.contains(",shakemap,"), types.contains(",losspager,")));
            }
        } catch (Exception e) {
            return out;
        }
        return out;
    }

    /**
     * From a quake's detail document, the URL of its ShakeMap's intensity contours,
     * or null when it has none. The first ShakeMap listed is the preferred one.
     */
    public static String contoursUrl(String detailBody) {
        if (detailBody == null || detailBody.isEmpty())
            return null;
        try {
            final JSONObject products = new JSONObject(detailBody).getJSONObject("properties")
                    .getJSONObject("products");
            final JSONArray sm = products.optJSONArray("shakemap");
            if (sm == null || sm.length() == 0)
                return null;
            final JSONObject contents = sm.getJSONObject(0).optJSONObject("contents");
            if (contents == null)
                return null;
            final JSONObject c = contents.optJSONObject("download/cont_mi.json");
            final String url = c == null ? null : c.optString("url", null);
            return url != null && url.startsWith("https://" + HOST + "/") ? url : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * From a quake's detail document, its PAGER files: {pager.xml, onepager.pdf}, or
     * null when USGS ran no PAGER for it. Only URLs on USGS's own host are taken.
     */
    public static String[] pagerUrls(String detailBody) {
        if (detailBody == null || detailBody.isEmpty())
            return null;
        try {
            final JSONObject products = new JSONObject(detailBody).getJSONObject("properties")
                    .getJSONObject("products");
            final JSONArray lp = products.optJSONArray("losspager");
            if (lp == null || lp.length() == 0)
                return null;
            final JSONObject contents = lp.getJSONObject(0).optJSONObject("contents");
            if (contents == null)
                return null;
            final String xml = urlOf(contents, "pager.xml");
            if (xml == null)
                return null;
            return new String[] { xml, urlOf(contents, "onepager.pdf") };
        } catch (Exception e) {
            return null;
        }
    }

    private static String urlOf(JSONObject contents, String name) {
        final JSONObject c = contents.optJSONObject(name);
        final String url = c == null ? null : c.optString("url", null);
        return url != null && url.startsWith("https://" + HOST + "/") ? url : null;
    }

    /**
     * USGS PAGER, read from {@code pager.xml}: the alert levels, how many people were in
     * each intensity, the cities in the strongest shaking and USGS's own sentences.
     */
    public static final class Pager {
        public String fatalityLevel = "", economicLevel = "";
        public String impact = "", structures = "", history = "";
        /** People at intensity 1 to 10, index 0 unused. */
        public final long[] exposure = new long[11];
        public final List<String[]> cities = new ArrayList<>();
        public String onePager;

        /** The section the quake's details page shows. */
        public String text() {
            final StringBuilder b = new StringBuilder("\n\nPAGER, USGS's estimate of the impact");
            if (!fatalityLevel.isEmpty() || !economicLevel.isEmpty())
                b.append("\nAlert: ").append(word(fatalityLevel)).append(" for deaths, ")
                        .append(word(economicLevel)).append(" for losses");
            if (!impact.isEmpty())
                b.append("\n").append(impact);
            boolean header = false;
            for (int i = 10; i >= 2; i--) {
                long n = exposure[i];
                if (i == 2)
                    continue;
                if (i == 3)
                    n += exposure[2];
                if (n <= 0)
                    continue;
                if (!header) {
                    b.append("\nPeople in the shaking:");
                    header = true;
                }
                b.append("\n  ").append(i == 3 ? "II-III / 2-3  Weak" : roman(i) + " / " + i
                        + (i == 10 ? "+" : "") + "  " + shaking(i)).append(": ")
                        .append(String.format(java.util.Locale.US, "%,d", n)).append(" people");
                final String damage = damage(i);
                if (!damage.isEmpty())
                    b.append(". Damage: ").append(damage);
            }
            if (!cities.isEmpty()) {
                b.append("\nStrongest shaking in:");
                for (String[] c : cities)
                    b.append("\n  ").append(c[0]).append(", ").append(c[1]).append(" (")
                            .append(c[2]).append(" people)");
            }
            if (!structures.isEmpty())
                b.append("\nBuildings: ").append(structures);
            if (!history.isEmpty())
                b.append("\nBefore: ").append(history);
            if (onePager != null)
                b.append("\nPAGER report: ").append(onePager);
            return b.toString();
        }

        /**
         * USGS PAGER's potential damage at an intensity, resistant to vulnerable
         * buildings, the one-pager's own table; empty where it says none.
         */
        static String damage(int mmi) {
            switch (mmi) {
                case 5:
                    return "very light to light";
                case 6:
                    return "light to moderate";
                case 7:
                    return "moderate to moderate/heavy";
                case 8:
                    return "moderate/heavy to heavy";
                case 9:
                    return "heavy to very heavy";
                case 10:
                    return "very heavy";
                default:
                    return "";
            }
        }

        private static String word(String level) {
            return level.isEmpty() ? "no level" : level;
        }
    }

    private static final java.util.regex.Pattern ALERT = java.util.regex.Pattern.compile(
            "<alert\\s+type=\"(fatality|economic)\"\\s+level=\"([a-z]+)\"");
    private static final java.util.regex.Pattern EXPOSURE = java.util.regex.Pattern.compile(
            "<exposure\\s+dmin=\"([0-9.]+)\"\\s+dmax=\"[0-9.]+\"\\s+exposure=\"([0-9]+)\"");
    private static final java.util.regex.Pattern CITY = java.util.regex.Pattern.compile(
            "<city\\s+name=\"([^\"<>]{1,80})\"[^>]*?population=\"([0-9]+)\"\\s+mmi=\"([0-9.]+)\"");
    /** Cities the details page names. */
    private static final int PAGER_CITIES = 6;

    public static Pager parsePager(String xml, String onePager) {
        if (xml == null || !xml.contains("<pager"))
            return null;
        final Pager p = new Pager();
        java.util.regex.Matcher m = ALERT.matcher(xml);
        while (m.find()) {
            if ("fatality".equals(m.group(1)))
                p.fatalityLevel = m.group(2);
            else
                p.economicLevel = m.group(2);
        }
        m = EXPOSURE.matcher(xml);
        while (m.find()) {
            try {
                final int i = (int) Math.round(Double.parseDouble(m.group(1)) + 0.5);
                if (i >= 1 && i <= 10)
                    p.exposure[i] = Long.parseLong(m.group(2));
            } catch (NumberFormatException ignored) {
                // one bad bin is left out
            }
        }
        m = CITY.matcher(xml);
        final List<double[]> order = new ArrayList<>();
        final List<String[]> all = new ArrayList<>();
        while (m.find()) {
            try {
                final double mmi = Double.parseDouble(m.group(3));
                final long pop = Long.parseLong(m.group(2));
                all.add(new String[] { unescape(m.group(1)), roman(mmi),
                        String.format(java.util.Locale.US, "%,d", pop) });
                order.add(new double[] { mmi, pop, all.size() - 1 });
            } catch (NumberFormatException ignored) {
                // a city with a bad number is left out
            }
        }
        java.util.Collections.sort(order, new java.util.Comparator<double[]>() {
            @Override
            public int compare(double[] a, double[] b) {
                final int c = Double.compare(b[0], a[0]);
                return c != 0 ? c : Double.compare(b[1], a[1]);
            }
        });
        for (int i = 0; i < Math.min(PAGER_CITIES, order.size()); i++)
            p.cities.add(all.get((int) order.get(i)[2]));
        p.impact = sentence(between(xml, "impact_comment"));
        p.structures = sentence(between(xml, "structcomment"));
        p.history = sentence(between(xml, "alertcomment"));
        p.onePager = onePager;
        return p;
    }

    private static String between(String xml, String tag) {
        final int a = xml.indexOf("<" + tag + ">");
        if (a < 0)
            return "";
        final int b = xml.indexOf("</" + tag + ">", a);
        return b < 0 ? "" : xml.substring(a + tag.length() + 2, b);
    }

    /** USGS joins two sentences with '#' and pads with spaces; one clean line. */
    private static String sentence(String raw) {
        final StringBuilder b = new StringBuilder();
        for (String part : unescape(raw).split("#")) {
            final String t = part.trim().replaceAll("\\s+", " ");
            if (!t.isEmpty())
                b.append(b.length() == 0 ? "" : " ").append(t);
        }
        return b.toString();
    }

    private static String unescape(String s) {
        return s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&apos;", "'").replace("&amp;", "&");
    }

    /** One intensity contour. */
    public static final class Contour {
        public final double mmi;
        public final JSONObject geometry;

        Contour(double mmi, JSONObject geometry) {
            this.mmi = mmi;
            this.geometry = geometry;
        }
    }

    /** The contours of a {@code cont_mi.json}, from intensity II up; I is "not felt". */
    public static List<Contour> parseContours(String body) {
        final List<Contour> out = new ArrayList<>();
        if (body == null || body.isEmpty())
            return out;
        try {
            final JSONArray fs = new JSONObject(body).optJSONArray("features");
            if (fs == null)
                return out;
            for (int i = 0; i < fs.length(); i++) {
                final JSONObject f = fs.optJSONObject(i);
                if (f == null)
                    continue;
                final JSONObject p = f.optJSONObject("properties");
                final JSONObject g = f.optJSONObject("geometry");
                if (p == null || g == null)
                    continue;
                final double v = p.optDouble("value", Double.NaN);
                if (Double.isNaN(v) || v < 1.5)
                    continue;
                out.add(new Contour(v, g));
            }
        } catch (Exception e) {
            return out;
        }
        return out;
    }

    private Quakes() {
    }
}
