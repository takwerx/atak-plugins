package com.atakmap.android.ipaws.plugin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import org.junit.Test;

/**
 * Sit Rep's "Open IPAWS Alerts" button sends one system broadcast, and nothing
 * answered it (ops #2469). Pure Java, so it runs without ATAK or Android.
 */
public class ShowActionTest {

    /** The action Sit Rep's Alerts section sends (SitRep section/Alerts.java, alsoAction). */
    private static final String WHAT_SIT_REP_SENDS = "com.atakmap.android.ipaws.SHOW";

    @Test
    public void answersTheActionSitRepSends() {
        assertEquals(WHAT_SIT_REP_SENDS, IPAWS.ACTION_SHOW);
    }

    /** The receiver must be a system one: Sit Rep uses sendSystemBroadcast. */
    @Test
    public void registersItAsASystemReceiverAndRemovesIt() throws Exception {
        final File src = new File("src/main/java/com/atakmap/android/ipaws/plugin/IPAWS.java");
        final String s = new String(Files.readAllBytes(src.toPath()), StandardCharsets.UTF_8);
        assertTrue(s.contains("registerSystemReceiver(r, f)"));
        assertTrue(s.contains("unregisterSystemReceiver(showReceiver)"));
        assertTrue(s.contains("registerShowReceiver();"));
        assertTrue(s.contains("unregisterShowReceiver();"));
    }
}
