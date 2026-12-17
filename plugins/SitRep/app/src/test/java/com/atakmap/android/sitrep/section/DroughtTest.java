package com.atakmap.android.sitrep.section;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

/** Drought Monitor CSV: this week, the worst covering 10%, weeks in drought. */
public class DroughtTest {

    private static final String CSV = "MapDate,FIPS,County,State,None,D0,D1,D2,D3,D4,ValidStart,ValidEnd,StatisticFormatID\n"
            + "20261124,06037,Los Angeles County,CA,93.00,7.00,0.00,0.00,0.00,0.00,2026-11-24,2026-11-30,1\n"
            + "20140715,06037,Los Angeles County,CA,0.00,0.00,0.00,0.00,23.00,77.00,2014-07-15,2014-07-21,1\n"
            + "20140708,06037,Los Angeles County,CA,0.00,0.00,0.00,0.00,30.00,70.00,2014-07-08,2014-07-14,1\n"
            + "20050101,06037,Los Angeles County,CA,95.00,0.00,0.00,0.00,0.00,5.00,2005-01-01,2005-01-07,1\n"
            + "junk,row\n";

    @Test
    public void thisWeekWorstAndWeeks() throws Exception {
        final Drought.County c = Drought.parse(CSV);
        assertEquals("Los Angeles County", c.name);
        assertEquals(0, Drought.worstNow(c));
        assertEquals("7% abnormally dry (D0)", Drought.shares(c.now));
        assertEquals(4, c.worst);
        assertEquals(77, Math.round(c.worstShare));
        assertEquals("Jul 15, 2014", c.worstDate);
        assertEquals(4, c.weeks);
        assertEquals(3, c.droughtWeeks);
    }

    @Test
    public void noRowsIsNull() throws Exception {
        assertNull(Drought.parse("MapDate,FIPS\n"));
    }

    @Test(expected = java.io.IOException.class)
    public void htmlIsAPlainFailure() throws Exception {
        Drought.parse("<html>Request Rejected</html>");
    }
}
