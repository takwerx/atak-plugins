package com.atakmap.android.sitrep.section;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.atakmap.android.sitrep.Area;

import org.junit.Test;

import java.util.List;

/** HURDAT2 squares: closest pass and strength there, Saffir-Simpson, ranking. */
public class HurricanesTest {

    /** Miami-ish box. */
    private static final Area MIAMI = new Area(new double[][] { { 25.7, -80.4 }, { 25.9, -80.4 }, { 25.9, -80.1 }, { 25.7, -80.1 } });

    private static final String SQUARE = "{\"v\":1,\"s\":["
            // Passes right over the box at 115 kt (Cat 4), peak 155.
            + "[\"AL112017\",\"Irma\",2017,155,[[24.0,-80.0,130,\"HU\",0],[26.0,-80.3,100,\"HU\",1],[28.0,-81.0,70,\"HU\",0]]],"
            // Passes about 200 mi off: kept by parse, dropped by the reach.
            + "[\"AL091979\",\"David\",1979,150,[[23.0,-77.0,120,\"HU\",0],[24.0,-77.0,120,\"HU\",0]]],"
            + "[\"\",\"Bad\",2000,50,[[24,-80,50,\"TS\",0]]]"
            + "]}";

    @Test
    public void closestPassAndStrengthThere() throws Exception {
        final List<Hurricanes.Pass> p = Hurricanes.parse(SQUARE, MIAMI);
        assertEquals(2, p.size());
        final Hurricanes.Pass irma = p.get(0);
        assertEquals(0, irma.d, 0.1);
        assertTrue(irma.kt > 100 && irma.kt < 125);
        assertTrue(irma.landfall);
        assertTrue(p.get(1).d > Hurricanes.REACH_M);
    }

    @Test
    public void saffirSimpson() {
        assertEquals("Category 5", Hurricanes.category(140));
        assertEquals("Category 1", Hurricanes.category(64));
        assertEquals("Tropical storm", Hurricanes.category(40));
        assertEquals("Tropical depression", Hurricanes.category(30));
        assertEquals("130 mph", Hurricanes.mph(113));
    }
}
