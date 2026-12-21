package com.atakmap.android.atmosphere;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.atakmap.android.atmosphere.data.Quakes;

import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class QuakesTest {

    private static final String FEED = "{\"type\":\"FeatureCollection\",\"metadata\":{\"count\":3},\"features\":["
            + "{\"type\":\"Feature\",\"id\":\"ci1\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[-117.9,33.27,11.3]},\"properties\":{"
            + "\"mag\":3.5,\"place\":\"31 km SW of Dana Point, CA\",\"time\":1791300000000,\"felt\":126,\"cdi\":3.1,\"mmi\":null,\"alert\":null,"
            + "\"status\":\"reviewed\",\"tsunami\":0,\"magType\":\"ml\",\"type\":\"earthquake\",\"types\":\",dyfi,origin,phase-data,\","
            + "\"url\":\"https://earthquake.usgs.gov/earthquakes/eventpage/ci1\",\"detail\":\"https://earthquake.usgs.gov/earthquakes/feed/v1.0/detail/ci1.geojson\"}},"
            + "{\"type\":\"Feature\",\"id\":\"us2\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[155.5,-6.9,40]},\"properties\":{"
            + "\"mag\":6.2,\"place\":\"79 km SSE of Panguna, PNG\",\"time\":1791290000000,\"alert\":\"green\",\"status\":\"automatic\",\"tsunami\":1,"
            + "\"magType\":\"mww\",\"type\":\"earthquake\",\"types\":\",losspager,origin,shakemap,\",\"detail\":\"https://earthquake.usgs.gov/d/us2.geojson\"}},"
            + "{\"type\":\"Feature\",\"id\":\"q3\",\"geometry\":{\"type\":\"Point\",\"coordinates\":[-120,36,0]},\"properties\":{"
            + "\"mag\":1.1,\"type\":\"quarry blast\",\"time\":1791290000000}}]}";

    @Test
    public void parsesQuakesAndDropsBlasts() {
        final List<Quakes.Quake> q = Quakes.parse(FEED);
        assertEquals(2, q.size());
        assertEquals("M 3.5", q.get(0).magnitude());
        assertEquals("19 mi SW of Dana Point, CA", q.get(0).place);
        assertEquals("Olancha, CA", Quakes.placeInMiles("Olancha, CA"));
        assertEquals(11.3, q.get(0).depthKm, 1e-9);
        assertEquals(126, q.get(0).felt);
        assertFalse(q.get(0).shakeMap);
        assertTrue(q.get(1).shakeMap);
        assertEquals(1, q.get(1).tsunami);
        assertEquals("green", q.get(1).alert);
        assertTrue(Quakes.parse("{}").isEmpty());
    }

    @Test
    public void agesIntensitiesAndContours() {
        final long now = 1_000_000_000_000L;
        assertEquals(0, Quakes.age(now - 30 * 60 * 1000L, now));
        assertEquals(1, Quakes.age(now - 5 * 3600 * 1000L, now));
        assertEquals(2, Quakes.age(now - 3 * 86400 * 1000L, now));
        assertEquals(3, Quakes.age(now - 20 * 86400 * 1000L, now));
        assertEquals("VI", Quakes.roman(6.2));
        assertEquals("X+", Quakes.roman(10.6));
        assertEquals(9, Quakes.shakingKey().length);
        assertTrue(Quakes.shakingKey()[1][0].startsWith("IV / 4  Light"));
        assertTrue(Quakes.shakingKey()[7][0].startsWith("X+ / 10+  Extreme"));
        assertEquals("Strong", Quakes.shaking(6.2));
        assertEquals(0xFFFF0000, Quakes.mmiColor(10));
        assertEquals(0xFFFFFF00, Quakes.mmiColor(7));
        final String detail = "{\"properties\":{\"products\":{\"shakemap\":[{\"contents\":{"
                + "\"download/cont_mi.json\":{\"url\":\"https://earthquake.usgs.gov/product/shakemap/us2/us/1/download/cont_mi.json\"}}}]}}}";
        assertEquals("https://earthquake.usgs.gov/product/shakemap/us2/us/1/download/cont_mi.json",
                Quakes.contoursUrl(detail));
        assertNull(Quakes.contoursUrl(detail.replace("https://earthquake.usgs.gov/", "https://evil.example/")));
        assertNull(Quakes.contoursUrl("{\"properties\":{\"products\":{}}}"));
        final String contours = "{\"type\":\"FeatureCollection\",\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"value\":1.0},\"geometry\":{\"type\":\"MultiLineString\",\"coordinates\":[[[1,1],[2,2]]]}},"
                + "{\"type\":\"Feature\",\"properties\":{\"value\":5.0},\"geometry\":{\"type\":\"MultiLineString\",\"coordinates\":[[[1,1],[2,2]]]}}]}";
        final List<Quakes.Contour> c = Quakes.parseContours(contours);
        assertEquals(1, c.size());
        assertEquals(5.0, c.get(0).mmi, 1e-9);
        assertTrue(Quakes.url(1).endsWith("all_hour.geojson"));
        assertTrue(Quakes.url(2).endsWith("all_day.geojson"));
        assertTrue(Quakes.url(3).endsWith("all_week.geojson"));
        assertTrue(Quakes.url(4).endsWith("2.5_month.geojson"));
    }

    @Test
    public void pagerReadsAlertsExposureCitiesAndComments() {
        final String xml = "<?xml version=\"1.0\"?><pager><alerts>"
                + "<alert type=\"economic\" level=\"green\" summary=\"yes\" units=\"USD\"/>"
                + "<alert type=\"fatality\" level=\"yellow\" summary=\"no\" units=\"fatalities\"/>"
                + "</alerts>"
                + "<exposure dmin=\"1.5\" dmax=\"2.5\" exposure=\"378752\" rangeInsideMap=\"0\"/>"
                + "<exposure dmin=\"2.5\" dmax=\"3.5\" exposure=\"9636089\" rangeInsideMap=\"0\"/>"
                + "<exposure dmin=\"4.5\" dmax=\"5.5\" exposure=\"1247481\" rangeInsideMap=\"1\"/>"
                + "<exposure dmin=\"5.5\" dmax=\"6.5\" exposure=\"41917\" rangeInsideMap=\"1\"/>"
                + "<city name=\"Long Beach\" lat=\"33.7\" lon=\"-118.1\" population=\"467000\" mmi=\"4.2\" iscapital=\"0\"/>"
                + "<city name=\"Manhattan Beach\" lat=\"33.8\" lon=\"-118.3\" population=\"35585\" mmi=\"5.6\" iscapital=\"0\"/>"
                + "<impact_comment>Green alert for losses. There is a low likelihood.#  </impact_comment>"
                + "<structcomment>Overall, resistant  structures.</structcomment>"
                + "<alertcomment>A M6.6 in 1971 &amp; 65 deaths.</alertcomment></pager>";
        final Quakes.Pager p = Quakes.parsePager(xml, "https://earthquake.usgs.gov/x/onepager.pdf");
        assertEquals("yellow", p.fatalityLevel);
        assertEquals("green", p.economicLevel);
        assertEquals(41917L, p.exposure[6]);
        assertEquals(1247481L, p.exposure[5]);
        assertEquals(9636089L, p.exposure[3]);
        assertEquals("Manhattan Beach", p.cities.get(0)[0]);
        assertEquals("VI", p.cities.get(0)[1]);
        assertEquals("Green alert for losses. There is a low likelihood.", p.impact);
        assertEquals("Overall, resistant structures.", p.structures);
        assertEquals("A M6.6 in 1971 & 65 deaths.", p.history);
        final String t = p.text();
        assertTrue(t.contains("Alert: yellow for deaths, green for losses"));
        assertTrue(t.contains("VI / 6  Strong: 41,917 people. Damage: light to moderate"));
        assertTrue(t.contains("V / 5  Moderate: 1,247,481 people. Damage: very light to light"));
        assertTrue(t.contains("II-III / 2-3  Weak: 10,014,841 people\n"));
        assertFalse(t.contains("IV / 4"));
        assertTrue(t.contains("PAGER report: https://earthquake.usgs.gov/x/onepager.pdf"));
        assertNull(Quakes.parsePager("<html>not pager</html>", null));
    }

    @Test
    public void pagerGoesAboveTheLinks() {
        final String d = "M 5.1\nStatus: reviewed by a seismologist\nUSGS: https://u"
                + "\nTsunami warnings: https://www.tsunami.gov\nFrom: USGS Earthquake Hazards Program";
        final String t = com.atakmap.android.atmosphere.overlay.QuakesOverlay.withPager(d, "\nPAGER\nAlert: green");
        assertTrue(t.indexOf("PAGER") < t.indexOf("USGS: "));
        assertTrue(t.indexOf("Status: ") < t.indexOf("PAGER"));
        assertTrue(t.endsWith("From: USGS Earthquake Hazards Program"));
        assertEquals("x\nPAGER", com.atakmap.android.atmosphere.overlay.QuakesOverlay.withPager("x", "\nPAGER"));
    }

    @Test
    public void pagerUrlsOnlyFromUsgs() {
        final String good = "{\"properties\":{\"products\":{\"losspager\":[{\"contents\":{"
                + "\"pager.xml\":{\"url\":\"https://earthquake.usgs.gov/p/pager.xml\"},"
                + "\"onepager.pdf\":{\"url\":\"https://earthquake.usgs.gov/p/onepager.pdf\"}}}]}}}";
        assertEquals("https://earthquake.usgs.gov/p/pager.xml", Quakes.pagerUrls(good)[0]);
        assertEquals("https://earthquake.usgs.gov/p/onepager.pdf", Quakes.pagerUrls(good)[1]);
        assertNull(Quakes.pagerUrls(good.replace("https://earthquake.usgs.gov/p/pager.xml",
                "https://evil.example/pager.xml")));
        assertNull(Quakes.pagerUrls("{\"properties\":{\"products\":{}}}"));
    }

    /** The floor chips: labels and cutoffs stay parallel, ascending, and M5.5+ is the top. */
    @Test
    public void floorsAreParallelAscendingAndTopOutAtFiveFive() {
        assertEquals(Quakes.FLOORS.length, Quakes.FLOOR_MAG.length);
        for (int i = 1; i < Quakes.FLOOR_MAG.length; i++)
            assertTrue("floor " + i + " must be above floor " + (i - 1),
                    Quakes.FLOOR_MAG[i] > Quakes.FLOOR_MAG[i - 1]);
        assertEquals("All", Quakes.FLOORS[0]);
        assertEquals("M5.5+", Quakes.FLOORS[Quakes.FLOORS.length - 1]);
        assertEquals(5.5d, Quakes.FLOOR_MAG[Quakes.FLOOR_MAG.length - 1], 0.0001d);
        // The old top step is still selectable, so a saved pick keeps its meaning.
        assertEquals(4.5d, Quakes.FLOOR_MAG[3], 0.0001d);
    }

    /** The floor is a display filter: the feed comes from the time window alone. */
    @Test
    public void floorDoesNotChangeTheFeed() {
        final String[] feeds = { "all_hour.geojson", "all_day.geojson",
                "all_week.geojson", "2.5_month.geojson" };
        final Set<String> seen = new HashSet<>();
        for (int w = 1; w <= 4; w++) {
            final String u = Quakes.url(w);
            assertTrue("window " + w + " must come from USGS",
                    u.startsWith("https://" + Quakes.HOST + "/"));
            assertTrue("window " + w + " must read " + feeds[w - 1],
                    u.endsWith("/" + feeds[w - 1]));
            assertTrue("window " + w + " must have its own feed", seen.add(u));
        }
        assertEquals(4, seen.size());
    }
}
