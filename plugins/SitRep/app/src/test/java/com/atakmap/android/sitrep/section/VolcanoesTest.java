package com.atakmap.android.sitrep.section;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** USGS volcano list read safely; raised levels; years. */
public class VolcanoesTest {

    private static final String LIST = "{\"features\":["
            + "{\"geometry\":{\"coordinates\":[-122.18,46.2]},\"properties\":{\"volcanoName\":\"Mount St. Helens\","
            + "\"vnum\":\"321050\",\"alertLevel\":\"NORMAL\",\"colorCode\":\"GREEN\",\"nvewsThreat\":\"Very High Threat\"}},"
            + "{\"geometry\":{\"coordinates\":[-176.13,52.08]},\"properties\":{\"volcanoName\":\"Great Sitkin\","
            + "\"vnum\":\"311120\",\"alertLevel\":\"WATCH\",\"colorCode\":\"ORANGE\",\"nvewsThreat\":\"High Threat\","
            + "\"noticeSynopsis\":\"Lava effusion continues\"}},"
            + "{\"geometry\":{\"coordinates\":[-176,52]},\"properties\":{\"volcanoName\":\"Bad\",\"vnum\":\"x\"}},"
            + "{\"geometry\":{\"coordinates\":[-276,52]},\"properties\":{\"volcanoName\":\"Bad2\",\"vnum\":\"311121\"}}"
            + "]}";

    @Test
    public void listIsCheckedAndLevelsRead() throws Exception {
        final List<Volcanoes.Volcano> v = Volcanoes.parse(LIST);
        assertEquals(2, v.size());
        assertEquals("very high", v.get(0).threat);
        assertFalse(Volcanoes.raised(v.get(0)));
        assertTrue(Volcanoes.raised(v.get(1)));
        assertEquals("Lava effusion continues", v.get(1).synopsis);
        assertNull(v.get(0).synopsis);
    }

    @Test
    public void yearsAndVei() {
        assertEquals("1980", Volcanoes.year(1980));
        assertEquals("2340 BCE", Volcanoes.year(-2340));
        assertTrue(Volcanoes.vei(5).contains("St. Helens"));
    }
}
