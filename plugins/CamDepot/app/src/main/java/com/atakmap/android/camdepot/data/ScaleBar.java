package com.atakmap.android.camdepot.data;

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
 * <p>ATAK's {@code ScaleWidget} implements the stable {@code IScaleWidget2} interface,
 * but there is no stable way to <em>find</em> it — the widget tree is reached through
 * {@code MapView.getComponentExtra("rootLayoutWidget")}, which is internal and
 * obfuscated, and CLAUDE.md is explicit that internals decide whether a plugin
 * survives an ATAK upgrade. So the lookup is best-effort and cached, and there is a
 * pure-arithmetic fallback that is close enough to be useful if the widget ever moves.
 */
public final class ScaleBar {

    private static final String TAG = "CamDepotScaleBar";

    /** Roughly the bar's own width; used when the widget cannot be found. */
    private static final double FALLBACK_BAR_PIXELS = 200;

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

    /** The drawn width the last time a rounded bar had a reading; for the globe view. */
    private static double lastRoundedWidth;

    /**
     * Screen pixels the scale bar spans: what turns a zoom threshold into a bar
     * reading and back, so use it for <b>both</b> ends of one. With "Enable Map Scale
     * Rounding" on, ATAK stretches the bar to a round number, and the width it drew is
     * the one that agrees with the bar (ops #3011). Do not work it out from the zoom:
     * in hills the map resolution is not the ground under the bar (ops #3028).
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

    /**
     * The line under the zoom buttons. {@code drawnAt} is null for "Always". With no
     * bar reading, "hidden" describes the layer and is said one time.
     */
    public static String gateLine(String drawnAt, String bar, boolean drawn) {
        final boolean noBar = HIDDEN.equals(bar);
        if (drawnAt == null)
            return noBar ? "Always drawn" : "Always drawn  ·  scale bar: " + bar;
        final String head = "Drawn at " + drawnAt + " or closer";
        if (noBar)
            return drawn ? head : head + "  ·  hidden at this zoom";
        return head + "  ·  scale bar now: " + bar + (drawn ? "" : "  — hidden");
    }

    /** A limit hides only this far past it, so small terrain changes do not flicker the map. */
    private static final double LIMIT_SLACK = 1.02;

    /**
     * Meters under the bar for each bar pixel: the unit a zoom limit is saved in. It is
     * not the map resolution, which was 13 % higher in hills (ops #3028).
     */
    public static double resolution(MapView mv) {
        return meters(mv) / barPixels(mv);
    }

    public static double resolution(boolean shown, double widgetScale, double groundMeters,
            double mapResolution, double barPixels) {
        return barMeters(shown, widgetScale, groundMeters, mapResolution, barPixels) / barPixels;
    }

    public static boolean within(double resolution, double limit) {
        return resolution <= limit * LIMIT_SLACK;
    }

    /** "Always" is Double.MAX_VALUE in memory, and a float preference turns that into infinity. */
    public static double savedLimit(float stored) {
        return stored >= Float.MAX_VALUE / 2 ? Double.MAX_VALUE : stored;
    }

    /** The distance the bar spans, in meters. */
    private static double meters(MapView mv) {
        final ScaleWidget w = widget(mv);
        boolean shown = false;
        double scale = 0;
        if (w != null) {
            try {
                shown = w.isVisible();
                scale = w.getScale();
            } catch (LinkageError | RuntimeException e) {
                Log.w(TAG, "no scale bar value; measuring the ground", e);
                shown = false;
            }
        }
        final double px = barPixels(mv);
        return barMeters(shown, scale, shown ? 0 : groundMeters(mv, px),
                mv == null ? 1 : mv.getMapResolution(), px);
    }

    /**
     * The widget's distance while ATAK shows the bar. With the bar turned off ATAK stops
     * updating the widget, so its value is an old one.
     */
    public static double barMeters(boolean shown, double widgetScale, double groundMeters,
            double mapResolution, double barPixels) {
        if (shown && usable(widgetScale))
            return widgetScale;
        return barOffMeters(groundMeters, mapResolution, barPixels);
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
            return SpanUtilities.formatType(Units.type(), barMeters, Span.METER);
        } catch (LinkageError | RuntimeException e) {
            return Math.round(barMeters) + " m";
        }
    }

    private static String approximate(MapView mv) {
        final double px = barPixels(mv);
        return barOffText(groundMeters(mv, px), mv == null ? 0 : mv.getMapResolution(), px);
    }
}
