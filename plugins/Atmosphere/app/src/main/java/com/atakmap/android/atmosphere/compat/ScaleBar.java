package com.atakmap.android.atmosphere.compat;

import com.atakmap.android.maps.MapView;
import com.atakmap.android.widgets.AbstractParentWidget;
import com.atakmap.android.widgets.MapWidget;
import com.atakmap.android.widgets.ScaleWidget;
import com.atakmap.coremap.conversions.Span;
import com.atakmap.coremap.conversions.SpanUtilities;
import com.atakmap.coremap.log.Log;
import com.atakmap.coremap.maps.coords.GeoPoint;

/**
 * Reads the same number as ATAK's scale bar in the lower left.
 *
 * <p>The point is to give the operator one reference instead of two. A zoom threshold
 * expressed in meters per pixel, or as an invented band like "county level", is a
 * second scale they have to learn and reconcile against the bar already on screen.
 * Quoting the bar means the panel and the map agree by construction.
 *
 * <p>Copied forward from Cam Depot, which is how a helper travels between these
 * plugins -- there is no shared module -- with only its package, its log tag and its
 * unit lookup changed.
 *
 * <p>ATAK's {@code ScaleWidget} implements the stable {@code IScaleWidget2} interface,
 * but there is no stable way to <em>find</em> it — the widget tree is reached through
 * {@code MapView.getComponentExtra("rootLayoutWidget")}, which is internal and
 * obfuscated, and CLAUDE.md is explicit that internals decide whether a plugin
 * survives an ATAK upgrade. So the lookup is best-effort and cached, and there is a
 * pure-arithmetic fallback that is close enough to be useful if the widget ever moves.
 */
public final class ScaleBar {

    private static final String TAG = "AtmosphereScaleBar";

    /** Roughly the bar's own width; used when the widget cannot be found. */
    public static final double FALLBACK_BAR_PIXELS = 200;

    /** Where ATAK draws the bar's line: fixed pixels from the left and the bottom. */
    private static final float BAR_X = 24f;
    private static final float BAR_ABOVE_BOTTOM = 18.5f;

    private static ScaleWidget cached;
    private static boolean lookupFailed;

    private ScaleBar() {
    }

    private static ScaleWidget widget(MapView mv) {
        if (cached != null || lookupFailed || mv == null)
            return cached;
        try {
            final Object root = mv.getComponentExtra("rootLayoutWidget");
            if (root instanceof AbstractParentWidget)
                cached = find((AbstractParentWidget) root, 0);
        } catch (LinkageError | RuntimeException e) {
            Log.w(TAG, "scale widget lookup failed; using arithmetic instead", e);
        }
        if (cached == null)
            lookupFailed = true;        // do not re-walk the tree on every frame
        return cached;
    }

    private static ScaleWidget find(AbstractParentWidget parent, int depth) {
        if (depth > 6)
            return null;                // the tree is shallow; this is a cycle guard
        for (int i = 0; i < parent.getChildCount(); i++) {
            final MapWidget w = parent.getChildAt(i);
            if (w instanceof ScaleWidget)
                return (ScaleWidget) w;
            if (w instanceof AbstractParentWidget) {
                final ScaleWidget found = find((AbstractParentWidget) w, depth + 1);
                if (found != null)
                    return found;
            }
        }
        return null;
    }

    /** What {@link #text} says when ATAK is showing no scale bar (globe view). */
    public static final String HIDDEN = "hidden";

    /**
     * What the scale bar currently reads, e.g. {@code "5 mi"}.
     *
     * <p>Zoomed out to the whole globe ATAK hides its bar, but the widget still holds
     * the text {@code "NaN"} (seen on 5.9.0.4). That is not a reading, so it comes
     * back as {@link #HIDDEN} rather than being quoted in a panel.
     *
     * @return the bar's own text; {@link #HIDDEN} if ATAK shows none; or an equivalent
     *         computed value if the widget cannot be found
     */
    public static String text(MapView mv) {
        final ScaleWidget w = widget(mv);
        if (w != null) {
            try {
                // Bar turned off in ATAK's settings: ATAK stops updating the widget, so its
                // text is the last one it drew. Measure the ground under the bar instead.
                if (w.isVisible()) {
                    final String t = reading(w.getText());
                    return t != null ? t : HIDDEN;
                }
            } catch (RuntimeException e) {
                // fall through to arithmetic
            }
        }
        return approximate(mv);
    }

    /**
     * The bar's text if it is a real reading, else null.
     *
     * <p>A reading has a digit and is not {@code NaN}. Empty, blank, null and
     * {@code "Infinity"} are not readings either.
     */
    public static String reading(String raw) {
        if (raw == null)
            return null;
        final String t = raw.trim();
        if (t.isEmpty() || t.toLowerCase(java.util.Locale.ROOT).contains("nan"))
            return null;
        for (int i = 0; i < t.length(); i++)
            if (Character.isDigit(t.charAt(i)))
                return t;
        return null;
    }

    /** Terrain can load after the map stops; check a limit one more time after this. */
    public static final long TERRAIN_SETTLE_MS = 3000L;

    /** A bar reading moves a little as terrain loads; "Use this zoom" must still show. */
    private static final double LIMIT_SLACK = 1.02;

    /**
     * Bar meters per bar pixel: what a zoom limit is saved and compared as. The map's
     * own resolution ignores terrain and is up to 1.5x coarser than the bar in hills
     * (ops #3028).
     */
    public static double resolution(MapView mv) {
        final double px = barPixels(mv);
        return meters(mv, px) / px;
    }

    /** Whether something with this limit is drawn at this {@link #resolution}. */
    public static boolean within(double resolution, double limit) {
        return resolution <= limit * LIMIT_SLACK;
    }

    /** The distance the bar spans, in meters. */
    public static double meters(MapView mv) {
        return meters(mv, barPixels(mv));
    }

    private static double meters(MapView mv, double px) {
        final ScaleWidget w = widget(mv);
        boolean shown = false;
        double scale = 0;
        if (w != null) {
            try {
                shown = w.isVisible();
                scale = w.getScale();
            } catch (RuntimeException e) {
                // fall through to arithmetic
            }
        }
        return barMeters(shown, scale, shown ? 0 : groundMeters(mv, px),
                mv == null ? 1 : mv.getMapResolution(), px);
    }

    /** The drawn width the last time a rounded bar had a reading; for the globe view. */
    private static double lastRoundedWidth;

    /**
     * Screen pixels the scale bar spans: what turns a zoom threshold into a bar reading
     * and back, so use it for <b>both</b> ends of one. ATAK draws the bar at a fixed
     * width, so this does not depend on the zoom. With "Enable Map Scale Rounding" on,
     * ATAK stretches the bar to a round number, up to about twice that width, and the
     * width it drew is the one that agrees with the bar (ops #3011).
     */
    public static double barPixels(MapView mv) {
        final ScaleWidget w = widget(mv);
        if (w != null) {
            try {
                final boolean rounded = w.isVisible() && w.isRounded();
                final double px = barWidth(rounded, w.getScale(), w.getWidth(),
                        w.getMinWidth(), lastRoundedWidth);
                if (rounded)
                    lastRoundedWidth = px;
                return px;
            } catch (LinkageError | RuntimeException e) {
                Log.w(TAG, "no scale bar width; using the fallback", e);
            }
        }
        return FALLBACK_BAR_PIXELS;
    }

    /** The width ATAK drew for a rounded bar, or the fixed width of a bar that is not. */
    public static double barWidth(boolean rounded, double scale, double drawn,
            double minWidth, double lastRounded) {
        if (rounded && usable(scale) && usable(drawn))
            return drawn;
        return rounded && usable(lastRounded) ? lastRounded : fixedWidth(minWidth);
    }

    /** The widget's width, or the fallback when it is not a usable number. */
    public static double fixedWidth(double width) {
        return width > 0 ? width : FALLBACK_BAR_PIXELS;
    }

    private static final String HIDDEN_BY_GATE = "  — hidden";
    private static final String HIDDEN_AT_GLOBE = "  ·  hidden at this zoom";

    /**
     * The line under a gate button. {@code drawnAt} is null for "Always". With no bar
     * reading, "hidden" describes the layer and is said one time.
     */
    public static String gateLine(String what, String drawnAt, String bar, boolean drawn) {
        final boolean noBar = HIDDEN.equals(bar);
        final String head = drawnAt == null ? what + " always drawn"
                : what + " drawn at " + drawnAt + " or closer";
        final boolean shown = drawn || drawnAt == null;
        if (noBar)
            return shown ? head : head + HIDDEN_AT_GLOBE;
        return head + "  ·  scale bar now " + bar + (shown ? "" : HIDDEN_BY_GATE);
    }

    /** A gate line for a layer the view is too wide to fetch; still one "hidden". */
    public static String tooWide(String line, String noun, String widest) {
        String head = line;
        if (head.endsWith(HIDDEN_BY_GATE))
            head = head.substring(0, head.length() - HIDDEN_BY_GATE.length());
        else if (head.endsWith(HIDDEN_AT_GLOBE))
            head = head.substring(0, head.length() - HIDDEN_AT_GLOBE.length());
        return head + HIDDEN_BY_GATE + ", the view is too wide; " + noun + " draw at "
                + widest + " or closer";
    }

    /**
     * What a layer's count leaves out at this zoom, for its status line: "Not on the
     * map at this zoom: zoom in to 16 mi to see them.", or empty when the layer draws.
     * A gate is a {@link #resolution}; one of 1e12 or more means
     * "always". A count the map does not show reads as a fault: on the signed 0.16 the
     * stations status said "253 stations, 2 at criteria" over an empty map, in the
     * middle of a weather event (operator, 2026-10-15: "can't turn the stations on").
     */
    public static String zoomInHint(MapView mv, double gate) {
        if (!(gate < 1e12) || mv == null)
            return "";
        final double res = resolution(mv);
        if (res <= 0 || within(res, gate))
            return "";
        return "Not on the map at this zoom: zoom in to " + describe(gate * barPixels(mv))
                + " to see them.";
    }

    /**
     * The widget's distance while ATAK shows the bar. With the bar turned off in ATAK's
     * settings ({@code "Enable Map Scale Display"}) ATAK stops updating the widget, so its
     * value is an old one (ops #3009: 230.2 km at a true 7 km).
     */
    public static double barMeters(boolean shown, double widgetScale, double groundMeters,
            double resolution, double barPixels) {
        if (shown && usable(widgetScale))
            return widgetScale;
        return barOffMeters(groundMeters, resolution, barPixels);
    }

    /** What the bar would read when ATAK is not drawing one, in the bar's units. */
    public static String barOffText(double groundMeters, double resolution, double barPixels) {
        return describe(barOffMeters(groundMeters, resolution, barPixels));
    }

    /**
     * The ground under the bar, as ATAK measures it. The zoom alone does not know the
     * terrain height and was 13 % high at close zoom in hills (ops #3010).
     */
    public static double barOffMeters(double groundMeters, double resolution, double barPixels) {
        return usable(groundMeters) ? groundMeters : resolution * barPixels;
    }

    private static boolean usable(double meters) {
        return meters > 0 && !Double.isInfinite(meters);
    }

    /** Distance between the two ends of the bar on the terrain, or 0 if either misses. */
    private static double groundMeters(MapView mv, double barPixels) {
        if (mv == null)
            return 0;
        try {
            final float y = mv.getHeight() - BAR_ABOVE_BOTTOM;
            final GeoPoint a = mv.inverseWithElevation(BAR_X, y).get();
            final GeoPoint b = mv.inverseWithElevation(BAR_X + (float) barPixels, y).get();
            return a.isValid() && b.isValid() ? a.distanceTo(b) : 0;
        } catch (LinkageError | RuntimeException e) {
            Log.w(TAG, "no ground distance under the bar; using the zoom", e);
            return 0;
        }
    }

    /** Format a bar-width distance the way ATAK would, in the operator's units. */
    public static String describe(double barMeters) {
        try {
            return SpanUtilities.formatType(rangeUnits(), barMeters, Span.METER);
        } catch (LinkageError | RuntimeException e) {
            return Math.round(barMeters) + " m";
        }
    }

    /**
     * The unit ATAK is set to show ranges in.
     *
     * <p>Note that {@code Span.ENGLISH} is 0 and {@code METRIC} is 1; assuming the
     * obvious ordering gets every distance in the plugin exactly backwards.
     */
    private static int rangeUnits() {
        try {
            final MapView mv = MapView.getMapView();
            if (mv != null) {
                final android.content.SharedPreferences p = android.preference
                        .PreferenceManager.getDefaultSharedPreferences(mv.getContext());
                return Integer.parseInt(p.getString("rab_rng_units_pref",
                        String.valueOf(Span.ENGLISH)));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "could not read the range unit preference", e);
        }
        return Span.ENGLISH;
    }

    /**
     * The big distance unit ATAK is set to, as a label: "mi", "km" or "NM".
     *
     * <p>Note that {@code Span.ENGLISH} is 0 and {@code METRIC} is 1. Assuming the
     * obvious ordering gets every distance in the plugin exactly backwards.
     */
    public static String bigLabel() {
        final int units = rangeUnits();
        if (units == Span.METRIC)
            return "km";
        return units == Span.NM ? "NM" : "mi";
    }

    /**
     * A distance in that big unit, in meters.
     *
     * <p>Its own method because the obvious shortcut is wrong: the plugin's
     * {@code Units.toCanonical} with no unit named hands the number straight back, so
     * a five mile preset silently becomes five meters and every gate built from the
     * ladder is off by a factor of sixteen hundred.
     */
    public static double bigToMeters(double big) {
        final int units = rangeUnits();
        if (units == Span.METRIC)
            return big * 1000d;
        return units == Span.NM ? big * 1852d : big * 1609.344d;
    }

    private static String approximate(MapView mv) {
        final double px = barPixels(mv);
        return barOffText(groundMeters(mv, px), mv == null ? 0 : mv.getMapResolution(), px);
    }
}
