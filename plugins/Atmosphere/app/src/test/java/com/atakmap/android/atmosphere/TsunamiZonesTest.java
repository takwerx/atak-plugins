package com.atakmap.android.atmosphere;

import com.atakmap.android.atmosphere.data.TsunamiZones;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TsunamiZonesTest {

    @Test
    public void manifestKeepsOnlyCleanKeysAndStates() throws Exception {
        final TsunamiZones.Manifest m = TsunamiZones.manifest("{\"v\":1,\"built\":\"2026-11-28\","
                + "\"tiles\":[\"-248_66\",\"../x\",\"-319_39\"],\"states\":[\"CA\",\"OR\",\"<b>\"],"
                + "\"notCovered\":[\"WA\",\"AK\"]}");
        assertEquals("2026-11-28", m.built);
        assertEquals(2, m.tiles.size());
        assertTrue(m.tiles.contains("-248_66"));
        assertEquals(2, m.states.size());
        assertFalse(m.states.contains("<b>"));
    }

    @Test(expected = IllegalArgumentException.class)
    public void tileUrlRefusesAPath() {
        TsunamiZones.tileUrl("../../etc");
    }

    @Test
    public void tileParsesZonesAndTellsInsideFromOutside() throws Exception {
        final String tile = "{\"v\":1,\"f\":[{\"i\":\"or_00000_7\",\"s\":\"OR\",\"k\":\"distant\","
                + "\"n\":\"Distant Tsunami Evacuation Zone\",\"w\":\"Leave for a far tsunami.\","
                + "\"a\":\"Oregon DOGAMI\",\"g\":[[[-124.0,44.0,-123.9,44.0,-123.9,44.1,"
                + "-124.0,44.1,-124.0,44.0]]]},{\"i\":\"x\",\"s\":\"ZZZ\",\"k\":\"weird\","
                + "\"g\":[[[1,2]]]}]}";
        final List<TsunamiZones.Zone> z = TsunamiZones.parseTile(tile);
        assertEquals(1, z.size());
        assertEquals("distant", z.get(0).kind);
        assertFalse(z.get(0).local());
        assertTrue(z.get(0).contains(44.05, -123.95));
        assertFalse(z.get(0).contains(44.5, -123.95));
        assertTrue(z.get(0).details().contains("From: Oregon DOGAMI"));
        assertTrue(z.get(0).details().contains("not a warning"));
    }

    @Test
    public void statesFromTheView() {
        assertEquals(Arrays.asList("CA"), TsunamiZones.statesIn(-119.0, 34.0, -118.0, 34.5));
        assertEquals(Arrays.asList("HI"), TsunamiZones.statesIn(-158.2, 21.2, -157.6, 21.7));
        assertTrue(TsunamiZones.statesIn(-123.5, 46.0, -123.0, 46.5).contains("WA"));
        assertTrue(TsunamiZones.statesIn(-150.0, 60.0, -149.0, 61.0).contains("AK"));
        assertTrue(TsunamiZones.statesIn(-100.0, 35.0, -99.0, 36.0).isEmpty());
    }
}
