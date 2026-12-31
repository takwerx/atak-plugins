package com.atakmap.android.firecast;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.net.HttpURLConnection;

/** The POST that asks FEMS for its station list (ops #3075). No network: nothing here connects. */
public class EsriPostTest {

    @Test
    public void jsonPostIsAPostWithAJsonContentType() throws Exception {
        final HttpURLConnection c = Esri.openJsonPost("https://fems.fs2c.usda.gov/api/climatology/graphql/",
                "Accept", "application/json");
        assertEquals("POST", c.getRequestMethod());
        assertEquals("application/json", c.getRequestProperty("Content-Type"));
        assertEquals("application/json", c.getRequestProperty("Accept"));
        assertEquals("FireCast (ATAK plugin)", c.getRequestProperty("User-Agent"));
    }

    @Test
    public void getStaysAGet() throws Exception {
        final HttpURLConnection c = Esri.open("https://example.org/x?y=1", "GET", "Accept", "application/json");
        assertEquals("GET", c.getRequestMethod());
        assertEquals("application/json", c.getRequestProperty("Accept"));
    }

    @Test
    public void postOverHttpIsRefused() throws Exception {
        try {
            Esri.postJson("http://fems.fs2c.usda.gov/api/climatology/graphql/", "{}");
            fail("http must be refused");
        } catch (IllegalStateException expected) {
            assertTrue(expected.getMessage().startsWith("not https"));
        }
    }
}
