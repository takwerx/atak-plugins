package com.atakmap.android.airaware.ui;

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

    private static final String TAG = "TFR";

    /** Roughly the bar's own width; used when the widget does not give one. */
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

    /**
     * What the scale bar currently reads, e.g. {@code "5 mi"}.
     *
     * @return the bar's own text, or an equivalent computed value if it cannot be read
     */
    public static String text(MapView mv) {
        final ScaleWidget w = widget(mv);
        if (w != null) {
            try {
                // Bar turned off in ATAK's settings: ATAK stops updating the widget, so its
                // text is the last one it drew. Measure the ground under the bar instead.
                if (w.isVisible()) {
                    final String t = w.getText();
                    if (t != null && !t.trim().isEmpty())
                        return t.trim();
                }
            } catch (RuntimeException e) {
                // fall through to arithmetic
            }
        }
        return approximate(mv);
    }

    /** The distance the bar spans, in meters — what a threshold is compared against. */
    public static double meters(MapView mv) {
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
        final double px = barPixels(mv);
        return barMeters(shown, scale, shown ? 0 : groundMeters(mv, px),
                mv == null ? 1 : mv.getMapResolution(), px);
    }

    /**
     * The widget's distance while ATAK shows the bar. With the bar turned off ATAK stops
     * updating the widget, so its value is an old one (ops #3009).
     */
    public static double barMeters(boolean shown, double widgetScale, double groundMeters,
            double resolution, double barPixels) {
        if (shown && usable(widgetScale))
            return widgetScale;
        return barOffMeters(groundMeters, resolution, barPixels);
    }

    /**
     * The width to plan a landing zoom with. With {@code "Enable Map Scale Rounding"} on,
     * ATAK draws the bar at any width from its minimum to its maximum, to get a round
     * number. Only the maximum makes sure that the bar reads the gate or less: the minimum
     * landed Go to at a 25 km bar for a 16 km gate (ops #3011).
     */
    public static double landingPixels(MapView mv) {
        final ScaleWidget w = widget(mv);
        if (w != null) {
            try {
                return landingWidth(w.isVisible() && w.isRounded(), w.getMinWidth(),
                        w.getMaxWidth());
            } catch (LinkageError | RuntimeException e) {
                Log.w(TAG, "no scale bar width; using the fallback", e);
            }
        }
        return FALLBACK_BAR_PIXELS;
    }

    /** The widest bar ATAK can draw: its maximum with rounding on, else its fixed width. */
    public static double landingWidth(boolean rounded, double minWidth, double maxWidth) {
        return rounded ? Math.max(fixedWidth(minWidth), maxWidth) : fixedWidth(minWidth);
    }

    /**
     * The map resolution where the bar reads {@code barMeters} or less. It comes from the
     * bar's width and not from the current view: that view's terrain and curve put the
     * landing beyond the gate (ops #3010).
     */
    public static double resolutionFor(double barMeters, double barPixels) {
        return barMeters / barPixels;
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

    /** Screen pixels the scale bar spans. ATAK draws it at a fixed width. */
    public static double barPixels(MapView mv) {
        final ScaleWidget w = widget(mv);
        if (w != null) {
            try {
                return fixedWidth(w.getMinWidth());
            } catch (LinkageError | RuntimeException e) {
                Log.w(TAG, "no scale bar width; using the fallback", e);
            }
        }
        return FALLBACK_BAR_PIXELS;
    }

    /** The widget's width, or the fallback when it is not a usable number. */
    public static double fixedWidth(double width) {
        return width > 0 ? width : FALLBACK_BAR_PIXELS;
    }

    /** Format a bar-width distance the way ATAK would, in the operator's units. */
    /**
     * A gate's distance the way the picker wrote it: "10 mi", not "10.00 mi".
     *
     * <p>{@link #describe} goes through ATAK's generic span formatter, which is right for
     * reporting what the bar reads now and wrong for reading back a value the operator
     * chose from a list of round numbers.
     */
    public static String gate(long meters) {
        if (meters <= 0)
            return "Always";
        final double big = meters / Units.bigToMeters(1);
        final double rounded = Math.rint(big * 100) / 100;
        final String n = rounded == Math.rint(rounded)
                ? Integer.toString((int) rounded) : Double.toString(rounded);
        return n + " " + Units.bigLabel();
    }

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
