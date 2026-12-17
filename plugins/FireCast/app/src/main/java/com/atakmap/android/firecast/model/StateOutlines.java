package com.atakmap.android.firecast.model;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The lower 48 states and DC as simplified outlines, read from {@code state-outlines.json}
 * in the APK (made by {@code tools/make-state-outlines.py} from the Census cartographic
 * boundary file). They ship inside the plugin because the Census hosts refuse FirstNet's
 * IPv6, so a phone on FirstNet could not fetch them.
 */
final class StateOutlines {

    static final class State {
        final String code, name;
        /** Flat longitude, latitude pairs, one array per ring. */
        final List<double[]> rings;
        private List<int[]> tiles;

        State(String code, String name, List<double[]> rings) {
            this.code = code;
            this.name = name;
            this.rings = rings;
        }

        /** The tiles that touch this state, from the outline grown by the simplification. */
        synchronized List<int[]> tiles(double grow) {
            if (tiles == null)
                tiles = Collections.unmodifiableList(Tiles.touching(rings, grow));
            return tiles;
        }
    }

    final double tolerance;
    final List<State> states;

    private StateOutlines(double tolerance, List<State> states) {
        this.tolerance = tolerance;
        this.states = Collections.unmodifiableList(states);
    }

    State byCode(String code) {
        for (State s : states)
            if (s.code.equals(code))
                return s;
        return null;
    }

    /** The tiles a state needs. */
    List<int[]> tilesOf(State s) {
        return s.tiles(tolerance);
    }

    static StateOutlines read(InputStream in) throws IOException, JSONException {
        final ByteArrayOutputStream bo = new ByteArrayOutputStream();
        final byte[] buf = new byte[16384];
        int r;
        while ((r = in.read(buf)) > 0)
            bo.write(buf, 0, r);
        return parse(new String(bo.toByteArray(), "UTF-8"));
    }

    static StateOutlines parse(String json) throws JSONException {
        final JSONObject o = new JSONObject(json);
        final JSONArray a = o.getJSONArray("states");
        final List<State> out = new ArrayList<>();
        for (int i = 0; i < a.length(); i++) {
            final JSONObject s = a.getJSONObject(i);
            final JSONArray rr = s.getJSONArray("r");
            final List<double[]> rings = new ArrayList<>();
            for (int k = 0; k < rr.length(); k++) {
                final JSONArray p = rr.getJSONArray(k);
                final double[] ring = new double[p.length()];
                for (int j = 0; j < ring.length; j++)
                    ring[j] = p.getDouble(j);
                rings.add(ring);
            }
            out.add(new State(s.getString("c"), s.getString("n"), rings));
        }
        return new StateOutlines(o.optDouble("tol", 0.004d), out);
    }
}
