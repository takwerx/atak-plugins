// SPDX-License-Identifier: AGPL-3.0-or-later
// Atmosphere — an ATAK plugin
// Copyright (C) 2026 Andreas Johansson (TAKWERX)
//
// This program is free software: you can redistribute it and/or modify it under
// the terms of the GNU Affero General Public License as published by the Free
// Software Foundation, either version 3 of the License, or (at your option) any
// later version, with the additional permission in LICENSE-EXCEPTION.md.
//
// This program is distributed in the hope that it will be useful, but WITHOUT ANY
// WARRANTY; without even the implied warranty of MERCHANTABILITY or FITNESS FOR A
// PARTICULAR PURPOSE. See the GNU Affero General Public License for more details.

package com.atakmap.android.atmosphere;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import com.atakmap.android.atmosphere.overlay.QuakesOverlay;

import org.junit.Test;

/**
 * The plates key for each collision zone mode: the zone row is in the key while
 * zones are on the map (filled or dashed) and gone when they are off, and no other
 * row is ever dropped. The cycle the button walks is filled, dashed, off.
 */
public class PlatesKeyZonesTest {

    private static final String ZONE_ROW = "Collision zone: plates crumpling into mountains";

    private static boolean hasZoneRow(String[][] key) {
        for (String[] row : key)
            if (ZONE_ROW.equals(row[0]))
                return true;
        return false;
    }

    @Test
    public void zoneRowShowsWhileZonesAreOnTheMap() {
        assertTrue(hasZoneRow(QuakesOverlay.platesLegend(QuakesOverlay.ZONES_FILLED)));
        assertTrue(hasZoneRow(QuakesOverlay.platesLegend(QuakesOverlay.ZONES_DASHED)));
    }

    @Test
    public void zoneRowGoesWhenZonesAreOff() {
        final String[][] off = QuakesOverlay.platesLegend(QuakesOverlay.ZONES_OFF);
        assertFalse(hasZoneRow(off));
    }

    @Test
    public void onlyTheZoneRowIsDropped() {
        final String[][] on = QuakesOverlay.platesLegend(QuakesOverlay.ZONES_DASHED);
        final String[][] off = QuakesOverlay.platesLegend(QuakesOverlay.ZONES_OFF);
        assertEquals(on.length - 1, off.length);
        for (int i = 0; i < off.length; i++)
            assertEquals(on[i][0], off[i][0]);
    }

    @Test
    public void modesAreDistinct() {
        assertNotEquals(QuakesOverlay.ZONES_FILLED, QuakesOverlay.ZONES_DASHED);
        assertNotEquals(QuakesOverlay.ZONES_DASHED, QuakesOverlay.ZONES_OFF);
        assertNotEquals(QuakesOverlay.ZONES_FILLED, QuakesOverlay.ZONES_OFF);
    }
}
