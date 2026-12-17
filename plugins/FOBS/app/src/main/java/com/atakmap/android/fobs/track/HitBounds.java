package com.atakmap.android.fobs.track;

import java.lang.reflect.Method;

/**
 * Widens a marker's tap area where the running ATAK has a setter for it.
 *
 * ATAK 5.6 to 5.8 have Marker.setMarkerHitBounds(int, int, int, int). ATAK 5.9.0.4
 * removed it: the SDK's Marker has no hit-bounds methods, and the tap area now comes
 * from MapItem.getHitRadius(MapView). One FOBS source builds for every ATAK target,
 * so a direct call would not compile on 5.9. This looks the method up at run time
 * and does nothing when it is not there (ops #1959).
 */
final class HitBounds {
    private HitBounds() { }

    /**
     * @return true when the setter exists and was called, false when this ATAK has
     *         no hit-bounds setter (5.9 and later) or the call was refused.
     */
    static boolean set(Object marker, int left, int top, int right, int bottom) {
        if (marker == null) return false;
        try {
            Method m = marker.getClass().getMethod("setMarkerHitBounds",
                    int.class, int.class, int.class, int.class);
            m.invoke(marker, left, top, right, bottom);
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return false;
        }
    }
}
