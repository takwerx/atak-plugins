// SPDX-License-Identifier: AGPL-3.0-or-later
// Atmosphere — an ATAK plugin
// Copyright (C) 2026 Andreas Johansson (TAKWERX)
//
// This program is free software: you can redistribute it and/or modify it under
// the terms of the GNU Affero General Public License as published by the Free
// Software Foundation, either version 3 of the License, or (at your option) any
// later version, with the additional permission in LICENSE-EXCEPTION.md.
//
// This program is distributed in the hope that it will be useful, but WITHOUT ANY
// WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
// PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.

package com.atakmap.android.atmosphere.data;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The tectonic plates, bundled: the PB2002 model (Peter Bird, 2003), the standard
 * digital model of the plate boundaries, carried in the APK as an asset and never
 * fetched. The boundaries come classed — subduction, spreading ridge, transform,
 * convergent, rift — beside the plate outlines and the orogens, the regions
 * deforming too broadly for a single line.
 *
 * <p>The asset was derived from the model's GeoJSON conversion at
 * github.com/fraxen/tectonicplates (ODC-By 1.0). Every line in it was split
 * wherever a segment stepped more than 180° of longitude: ATAK draws a
 * −180°→+180° segment the long way round the globe, and the two features that
 * carried one (North America, Antarctica) smeared the whole Pacific at globe
 * zoom until they were cut at the antimeridian.
 */
public final class Plates {

    /** The bundled asset, in the plugin's own assets. */
    public static final String ASSET = "plate_boundaries.json";

    public static final int BOUNDARY = 0;
    public static final int OUTLINE = 1;
    public static final int OROGEN = 2;
    /** A plate's name, placed inside it (operator, 2026-11-28: "nothing labels the actual zone only the border"). */
    public static final int NAME = 3;
    /** The class of a NAME that names a collision zone, not a plate. */
    public static final String ZONE = "ZONE";

    /** Boundary class codes, PB2002's own, in legend order. */
    public static final String[] CLASSES = { "SUB", "OCB", "CCB", "OSR", "CRB", "OTF", "CTF" };

    /** One feature of the model: a classed boundary, a plate outline or an orogen. */
    public static final class Feature {
        public final int kind;
        /** PB2002 class code for a boundary ("SUB"), empty otherwise. */
        public final String cls;
        public final String name;
        /** The plate pair for a boundary ("Pacific / North America"), empty otherwise. */
        public final String pair;
        /** The model's literature source for a boundary, empty otherwise. */
        public final String source;
        /** GeoJSON geometry: LineString or MultiLineString; Polygon for an orogen. */
        public final JSONObject geometry;

        Feature(int kind, String cls, String name, String pair, String source,
                JSONObject geometry) {
            this.kind = kind;
            this.cls = cls;
            this.name = name;
            this.pair = pair;
            this.source = source;
            this.geometry = geometry;
        }
    }

    private Plates() {
    }

    /** The class's name as the legend writes it. */
    public static String label(String cls) {
        switch (cls) {
            case "SUB": return "Subduction zone";
            case "OCB": return "Oceanic convergent";
            case "CCB": return "Continental convergent";
            case "OSR": return "Oceanic spreading ridge";
            case "CRB": return "Continental rift";
            case "OTF": return "Oceanic transform fault";
            case "CTF": return "Continental transform fault";
            default: return "Unclassified boundary";
        }
    }

    /** The class's line color, opaque ARGB. */
    public static int color(String cls) {
        switch (cls) {
            case "SUB": return 0xFFCC2222;
            case "OCB": return 0xFFEE6644;
            case "CCB": return 0xFFFF9933;
            case "OSR": return 0xFF39FF14;
            case "CRB": return 0xFF88DD44;
            case "OTF": return 0xFFFFE500;
            case "CTF": return 0xFFFFB300;
            default: return 0xFFDDDDDD;
        }
    }

    /** The class's line weight; the subduction zones draw heaviest. */
    public static float weight(String cls) {
        return "SUB".equals(cls) ? 3.5f : "OTF".equals(cls) ? 2f : 2.5f;
    }

    /** The plate outlines' color: white, translucent, under everything else. */
    public static final int OUTLINE_COLOR = 0x80FFFFFF;

    /** The orogens' edge and fill. */
    public static final int OROGEN_STROKE = 0xA0FFB300;
    public static final int OROGEN_FILL = 0x30FFB300;

    /** Reads the bundled asset; empty on any failure, never a throw. */
    public static List<Feature> load(Context pluginContext) {
        try {
            final InputStream in = pluginContext.getAssets().open(ASSET);
            try {
                final ByteArrayOutputStream buf = new ByteArrayOutputStream();
                final byte[] chunk = new byte[16384];
                int n;
                while ((n = in.read(chunk)) > 0)
                    buf.write(chunk, 0, n);
                return parse(new String(buf.toByteArray(), StandardCharsets.UTF_8));
            } finally {
                in.close();
            }
        } catch (Exception e) {
            // A missing or unreadable asset draws nothing; it must never take ATAK down.
            return new ArrayList<>();
        }
    }

    /** Parses the asset's JSON; a bad record is skipped, never a throw for the lot. */
    public static List<Feature> parse(String body) {
        final List<Feature> out = new ArrayList<>();
        try {
            final JSONObject doc = new JSONObject(body);
            final JSONArray bs = doc.optJSONArray("boundaries");
            for (int i = 0; bs != null && i < bs.length(); i++) {
                final JSONObject f = bs.optJSONObject(i);
                if (f == null)
                    continue;
                final JSONObject g = f.optJSONObject("g");
                if (g == null)
                    continue;
                out.add(new Feature(BOUNDARY, f.optString("c", "UNK"), f.optString("n", ""),
                        f.optString("p", ""), f.optString("s", ""), g));
            }
            final JSONArray ps = doc.optJSONArray("outlines");
            for (int i = 0; ps != null && i < ps.length(); i++) {
                final JSONObject f = ps.optJSONObject(i);
                if (f == null)
                    continue;
                final JSONObject g = f.optJSONObject("g");
                if (g == null)
                    continue;
                out.add(new Feature(OUTLINE, "", f.optString("n", ""), "", "", g));
            }
            final JSONArray os = doc.optJSONArray("orogens");
            for (int i = 0; os != null && i < os.length(); i++) {
                final JSONObject f = os.optJSONObject(i);
                if (f == null)
                    continue;
                final JSONObject g = f.optJSONObject("g");
                if (g == null)
                    continue;
                out.add(new Feature(OROGEN, "", f.optString("n", ""), "", "", g));
            }
        } catch (Exception e) {
            // An unreadable document yields what was read before it broke; see load().
        }
        out.addAll(names(out));
        return out;
    }

    private static final String[][] ADJECTIVE = { { "North America", "North American" },
            { "South America", "South American" }, { "Africa", "African" },
            { "Eurasia", "Eurasian" }, { "Australia", "Australian" },
            { "Antarctica", "Antarctic" }, { "India", "Indian" }, { "Arabia", "Arabian" },
            { "Somalia", "Somali" }, { "Philippine Sea", "Philippine Sea" } };

    /** "Pacific (PA)" as a map reads it: "Pacific Plate", "North American Plate". */
    public static String plateName(String raw) {
        String n = raw == null ? "" : raw.replaceAll("\\s*\\([A-Za-z0-9]{1,4}\\)\\s*$", "").trim();
        for (String[] a : ADJECTIVE)
            if (a[0].equals(n))
                n = a[1];
        return n.isEmpty() ? "" : n + " Plate";
    }

    /**
     * One name label per plate, inside its largest outline piece: the outline's
     * area-weighted center, with longitudes unwrapped across the date line. A piece
     * that circles a pole (Antarctica) is labeled at its mean latitude.
     */
    static List<Feature> names(List<Feature> features) {
        final java.util.Map<String, double[]> best = new java.util.LinkedHashMap<>();
        for (Feature f : features) {
            if (f.kind != OUTLINE)
                continue;
            final String name = plateName(f.name);
            if (name.isEmpty())
                continue;
            final double[] fixed = PLACED.get(name);
            final double[] c = fixed != null ? new double[] { fixed[0], fixed[1], 1e12 }
                    : center(f.geometry);
            if (c == null)
                continue;
            final double[] have = best.get(name);
            if (have == null || c[2] > have[2])
                best.put(name, c);
        }
        final List<Feature> out = new ArrayList<>();
        // Collision zones are named too, at the center of their largest piece.
        final java.util.Map<String, double[]> zones = new java.util.LinkedHashMap<>();
        for (Feature f : features) {
            if (f.kind != OROGEN || f.name.trim().isEmpty())
                continue;
            final double[] c = center(f.geometry);
            final String name = f.name.trim() + " collision zone";
            if (c != null && (!zones.containsKey(name) || c[2] > zones.get(name)[2]))
                zones.put(name, c);
        }
        for (java.util.Map.Entry<String, double[]> e : zones.entrySet()) {
            try {
                final JSONObject g = new JSONObject();
                g.put("type", "Point");
                g.put("coordinates", new JSONArray().put(e.getValue()[1]).put(e.getValue()[0]));
                out.add(new Feature(NAME, ZONE, e.getKey(), "", "", g));
            } catch (Exception ignored) {
                // a name that cannot be placed is left out
            }
        }
        for (java.util.Map.Entry<String, double[]> e : best.entrySet()) {
            try {
                final JSONObject g = new JSONObject();
                g.put("type", "Point");
                g.put("coordinates", new JSONArray().put(e.getValue()[1]).put(e.getValue()[0]));
                out.add(new Feature(NAME, "", e.getKey(), "", "", g));
            } catch (Exception ignored) {
                // a name that cannot be placed is left out
            }
        }
        return out;
    }

    /**
     * The two plates whose outlines reach a pole and come open, split at the date
     * line: their labels are placed by hand, in the middle of the land a crew knows.
     */
    private static final java.util.Map<String, double[]> PLACED = new java.util.HashMap<>();
    static {
        PLACED.put("North American Plate", new double[] { 48, -100 });
        PLACED.put("Antarctic Plate", new double[] { -80, 20 });
    }

    /**
     * {lat, lon, area} of a closed line or polygon's outer ring, or null; for a
     * multi-line (an outline split at the date line), its largest closed piece.
     */
    static double[] center(JSONObject g) {
        JSONArray ring = null;
        final String type = g.optString("type", "");
        final JSONArray coords = g.optJSONArray("coordinates");
        if (coords == null)
            return null;
        if ("MultiLineString".equals(type)) {
            double[] best = null;
            for (int i = 0; i < coords.length(); i++) {
                try {
                    final JSONObject part = new JSONObject();
                    part.put("type", "LineString");
                    part.put("coordinates", coords.optJSONArray(i));
                    final double[] c = center(part);
                    if (c != null && (best == null || c[2] > best[2]))
                        best = c;
                } catch (Exception ignored) {
                    // a bad piece is skipped
                }
            }
            return best;
        }
        if ("LineString".equals(type))
            ring = coords;
        else if ("Polygon".equals(type))
            ring = coords.optJSONArray(0);
        if (ring == null || ring.length() < 4)
            return null;
        final int n = ring.length();
        final double[] x = new double[n], y = new double[n];
        double prev = Double.NaN;
        for (int i = 0; i < n; i++) {
            final JSONArray p = ring.optJSONArray(i);
            if (p == null)
                return null;
            double lon = p.optDouble(0, Double.NaN);
            final double lat = p.optDouble(1, Double.NaN);
            if (Double.isNaN(lon) || Double.isNaN(lat))
                return null;
            if (!Double.isNaN(prev) && Math.abs(lon - prev) > 180)
                lon += lon > prev ? -360 * Math.round((lon - prev) / 360)
                        : 360 * Math.round((prev - lon) / 360);
            x[i] = lon;
            y[i] = lat;
            prev = lon;
        }
        // Only a closed ring has a center; an open piece is left to PLACED.
        if (Math.abs(x[n - 1] - x[0]) > 1e-6 || Math.abs(y[n - 1] - y[0]) > 1e-6)
            return null;
        double a = 0, cx = 0, cy = 0;
        for (int i = 0; i < n - 1; i++) {
            final double k = x[i] * y[i + 1] - x[i + 1] * y[i];
            a += k;
            cx += (x[i] + x[i + 1]) * k;
            cy += (y[i] + y[i + 1]) * k;
        }
        if (Math.abs(a) < 1e-6)
            return null;
        a /= 2;
        final double lat = cy / (6 * a);
        double lon = cx / (6 * a);
        if (Double.isNaN(lon) || Double.isInfinite(lon) || Double.isNaN(lat)
                || Math.abs(lat) > 90)
            return null;
        lon = ((lon + 180) % 360 + 360) % 360 - 180;
        return new double[] { lat, lon, Math.abs(a) };
    }
}
