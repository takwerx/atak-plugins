package com.atakmap.android.sitrep.section;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.List;

/** SPC tornado squares read safely, ranked by strength then deaths, F before EF. */
public class TornadoesTest {

    private static final String SQUARE = "{\"v\":1,\"t\":["
            + "[2003,5,4,4,4,30,33.0,880,37.42,-95.1,37.58,-94.53,\"KS\"],"
            + "[2011,5,22,5,158,1150,21.6,1600,37.0524,-94.5932,36.9838,-94.2213,\"MO\"],"
            + "[1956,4,3,4,0,59,41.8,400,36.77,-94.97,37.15,-94.42,\"OK\"],"
            + "[1999,1,1,9,0,0,1,1,37,-94,37,-94,\"MO\"],"
            + "[1999,13,1,1,0,0,1,1,37,-94,37,-94,\"MO\"],"
            + "[1999,1,1,1,0,0,1,1,137,-94,37,-94,\"MO\"]"
            + "]}";

    @Test
    public void squareIsCheckedAndRanked() throws Exception {
        final List<Tornadoes.Track> all = Tornadoes.parse(SQUARE);
        assertEquals(3, all.size());
        final List<Tornadoes.Track> top = Tornadoes.strongest(all, 5);
        assertEquals(158, top.get(0).fat);
        // Two F4s: the deadlier first.
        assertEquals(2003, top.get(1).yr);
    }

    @Test
    public void ratingIsFBeforeFebruary2007() throws Exception {
        final Tornadoes.Track t = Tornadoes.parse(SQUARE).get(2);
        assertEquals("F4", Tornadoes.rating(t));
        t.yr = 2007;
        t.mo = 1;
        assertEquals("F4", Tornadoes.rating(t));
        t.mo = 2;
        assertEquals("EF4", Tornadoes.rating(t));
        t.mag = -9;
        assertEquals("unrated", Tornadoes.rating(t));
    }

    @Test
    public void spcRiskNames() {
        assertEquals("Marginal risk", Tornadoes.risk(3));
        assertEquals("High risk", Tornadoes.risk(8));
        assertEquals("", Tornadoes.risk(0));
    }
}
