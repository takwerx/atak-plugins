package com.atakmap.android.ipaws.data;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * The "When" setting: look at the alerts that apply at a later date and time.
 *
 * <p>Pure Java with no Android or org.json types, so a JUnit test can run it. The
 * limit is the feed's, and the plugin says it out loud: NWS lists an alert shortly
 * before it starts (measured 2026-12-20: the farthest start was four days out), so a
 * far date shows only what has already been issued, never a forecast.
 */
public final class WhenView {

    private WhenView() {
    }

    /** 0 is Now: the plugin's behaviour before this setting existed. */
    public static final long NOW = 0L;

    /** A saved time that has passed is Now: nobody wants a list frozen in the past. */
    public static long clean(long viewAt, long nowMs) {
        return viewAt > nowMs ? viewAt : NOW;
    }

    /**
     * Whether an alert applies at {@code at}.
     *
     * <p>{@code start} is the alert's onset, else its effective time, else 0 for
     * unknown; {@code end} is its end, else its expiry, else 0 for none given. An
     * unknown start or a missing end never hides an alert: the row says so instead.
     * The end is exclusive (an alert ending at 3:00 is over at 3:00).
     */
    public static boolean activeAt(long start, long end, long at) {
        if (at <= NOW)
            return true;
        if (start > 0 && start > at)
            return false;
        return !(end > 0 && end <= at);
    }

    /** The alert's own start for this rule: onset, else effective, else 0. */
    public static long startOf(long onset, long effective) {
        return onset > 0 ? onset : effective;
    }

    /** "Sun Dec 20, 9:00 PM" in the device's time zone. */
    public static String label(long ms) {
        return new SimpleDateFormat("EEE MMM d, h:mm a", Locale.US).format(new Date(ms));
    }

    /** The text on the settings button. */
    public static String button(long viewAt) {
        return viewAt <= NOW ? "Now" : label(viewAt);
    }
}
