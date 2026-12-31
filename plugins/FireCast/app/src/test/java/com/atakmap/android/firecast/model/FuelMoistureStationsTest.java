package com.atakmap.android.firecast.model;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

/**
 * The FEMS station list request (ops #3075). FEMS answers a GET of this query with HTTP 500
 * and the same query as a JSON POST with HTTP 200, so the request must stay a POST with the
 * query in the body and not in the address.
 */
public class FuelMoistureStationsTest {

    @Test
    public void theStationQueryTravelsInTheBodyNotTheAddress() throws Exception {
        assertFalse("a query in the address is the GET that FEMS refuses",
                FuelMoisture.STATIONS_URL.contains("?"));
        assertTrue(FuelMoisture.STATIONS_URL.startsWith("https://fems.fs2c.usda.gov/"));
        final JSONObject body = new JSONObject(FuelMoisture.stationsBody());
        final String q = body.getString("query");
        assertTrue(q.contains("stationMetaData(returnAll:true)"));
        assertTrue(q.contains("station_id") && q.contains("latitude") && q.contains("station_status"));
        assertEquals("query is the only member", 1, body.length());
    }

    /** The first rows of a real answer (POST, 31 Dec 2026), plus one inactive station. */
    private static final String ANSWER = "{\"data\":{\"stationMetaData\":{\"data\":["
            + "{\"station_id\":102004,\"station_name\":\"3 MILE\",\"latitude\":44.39583,"
            + "\"longitude\":-112.10806,\"elevation\":6625,\"station_status\":\"A\"},"
            + "{\"station_id\":313302,\"station_name\":\"7 MILE RIDGE\",\"latitude\":35.803,"
            + "\"longitude\":-82.6504,\"elevation\":2061,\"station_status\":\"A\"},"
            + "{\"station_id\":999999,\"station_name\":\"GONE\",\"latitude\":40.0,"
            + "\"longitude\":-100.0,\"elevation\":1,\"station_status\":\"I\"}]}}}";

    @Test
    public void aRealAnswerParsesToTheActiveStations() throws Exception {
        final List<FuelMoisture.Station> s = FuelMoisture.parseStations(ANSWER);
        assertEquals(2, s.size());
    }
}
