package com.atakmap.android.firecast;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import com.atak.plugins.impl.PluginLayoutInflater;
import com.atakmap.android.dropdown.DropDown.OnStateListener;
import com.atakmap.android.dropdown.DropDownReceiver;
import com.atakmap.android.firecast.plugin.R;
import com.atakmap.android.maps.MapView;
import com.atakmap.coremap.log.Log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Where is it burning?" - the panel that answers the question the rest of the plugin
 * cannot.
 *
 * <p>Everything else here works from the map extent, which is right for reading a fire
 * and useless for finding one. This asks the service to summarize instead: the whole
 * country, or one state, ranked by how hard it is burning, in two small queries that
 * carry no detections at all. Tapping a row flies the map there and the ordinary fetch
 * draws the footprints on arrival.
 */
public class ActivityReceiver extends DropDownReceiver implements OnStateListener {

    private static final String TAG = "FireCast";
    public static final String ACTION = "com.atakmap.android.firecast.ACTIVITY";

    private final Context pluginContext;
    private final DetectionFeed feed;
    private final View view;
    private final ListView list;
    private final Adapter adapter = new Adapter();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private List<Activity.Fire> fires = new ArrayList<>();
    /**
     * NASA's fire event perimeters in the same area (operator, 2026-10-30: "can we do
     * both"): each GOES fire that sits in one says so on its row, and every one has its
     * own row in a section under the fires.
     */
    private List<com.atakmap.android.firecast.model.Feds.Fire> perimeters = new ArrayList<>();
    private final java.util.Map<Activity.Fire, com.atakmap.android.firecast.model.Feds.Fire> matched = new java.util.HashMap<>();
    /** County and state per perimeter, by its fire number; looked up after the list is up. */
    private final java.util.Map<String, String> places = new java.util.HashMap<>();
    private final ExecutorService placeWorker = Executors.newSingleThreadExecutor();
    private static final int NAMED_ROWS = 25;
    /**
     * One list (operator, 2026-10-30: "why isnt it one list"): the GOES fires burning now,
     * then NASA perimeters no GOES fire sits in, nearest first, then the one-scan GOES
     * detections. Each row is an {@link Activity.Fire} or a NASA perimeter.
     */
    private List<Object> rows = new ArrayList<>();
    /** Perimeters that have their own row: the ones no GOES fire sits in. */
    private int loosePerimeters;
    /** How the one list is ordered (operator, 2026-10-30: "filter by time like newest"). */
    private static final String[] SORTS = { "Strongest first", "Newest first", "Nearest first", "Biggest first" };
    private int sort;
    private Button sortButton, windowButton;
    private List<String> states = new ArrayList<>();
    /** Null is everywhere the feed covers. */
    private String state;
    private boolean loading;
    /** The box the last load answered, so a pan inside it does not ask again. */
    private Esri.Box loadedBox;
    /** The map followed while the panel is open on What is in view. GL thread: post only. */
    private final com.atakmap.map.AtakMapView.OnMapMovedListener moved =
            new com.atakmap.map.AtakMapView.OnMapMovedListener() {
                @Override
                public void onMapMoved(com.atakmap.map.AtakMapView v, boolean animate) {
                    main.removeCallbacks(settled);
                    main.postDelayed(settled, 500);
                }
            };
    private final Runnable settled = new Runnable() {
        @Override
        public void run() {
            if (!AREA_VIEW.equals(area) || loading || !isVisible())
                return;
            // A move the list made itself (a row tapped) keeps the list it came from, so
            // the next fire is still there to tap; the operator's own pan or zoom reloads.
            if (System.currentTimeMillis() < keepListUntil)
                return;
            final Esri.Box now = feed.viewBox();
            final Esri.Box was = loadedBox;
            if (now == null)
                return;
            // Inside the box already answered, and not much smaller than it: nothing new.
            if (was != null && was.contains(now.south, now.west) && was.contains(now.north, now.east)
                    && now.spanLon() > was.spanLon() * 0.5)
                return;
            load();
        }
    };
    private long keepListUntil;
    /**
     * A mark on a tapped fire at once, while its area is fetched; off when the fetch has
     * drawn, or after a minute. The squares or the outline take a few seconds to arrive
     * and an empty map in the meantime read as nothing there (operator, 2026-10-30).
     */
    private com.atakmap.android.maps.Marker pending;
    private final Runnable clearPending = new Runnable() {
        @Override
        public void run() {
            final com.atakmap.android.maps.Marker m = pending;
            pending = null;
            main.removeCallbacks(this);
            if (m != null && m.getGroup() != null)
                m.removeFromGroup();
        }
    };

    private void markPending(double lat, double lon, String title) {
        clearPending.run();
        try {
            final com.atakmap.android.maps.Marker m = new com.atakmap.android.maps.Marker(
                    new com.atakmap.coremap.maps.coords.GeoPoint(lat, lon), "firecast.pending." + System.nanoTime());
            m.setType("b-m-p-s-m");
            m.setTitle(title);
            m.setMetaString("callsign", title);
            // Working mark: not saved by ATAK, not sent, not something to tap.
            m.setMetaBoolean("archive", false);
            m.setMetaBoolean("removable", true);
            m.setMovable(false);
            m.setClickable(false);
            m.setMetaInteger("color", 0xFFFF40C0);
            com.atakmap.android.maps.MapGroup g = getMapView().getRootGroup().findMapGroup("FireCast");
            if (g == null) {
                g = new com.atakmap.android.maps.DefaultMapGroup("FireCast");
                getMapView().getRootGroup().addGroup(g);
            }
            g.addItem(m);
            pending = m;
            main.postDelayed(clearPending, 60000);
            feed.whenRefreshed(clearPending);
        } catch (Exception e) {
            Log.w(TAG, "could not mark the fire", e);
        }
    }
    /** The area the list answers: {@link #AREA_ANY}, {@link #AREA_VIEW} or {@link #AREA_RADIUS}. */
    private String area;
    private double areaM;
    private static final String AREA_ANY = "any", AREA_VIEW = "view", AREA_RADIUS = "radius";
    /** Wider than the pane's: this list is for finding a fire, not reading the one in front of you. */
    private static final int[] AREA_CHOICES = { 25, 50, 100, 200 };
    private final android.content.SharedPreferences prefs;
    /** The point the last load measured from, for the distance on each row; null for none. */
    private double[] from;
    private boolean noFix;

    public ActivityReceiver(MapView mapView, Context pluginContext, DetectionFeed feed) {
        super(mapView);
        this.pluginContext = pluginContext;
        this.feed = feed;
        this.view = PluginLayoutInflater.inflate(pluginContext, R.layout.activity_panel, null);
        DetectionFeed.coveredBy(view);
        this.prefs = mapView.getContext().getSharedPreferences("firecast", Context.MODE_PRIVATE);
        area = prefs.getString("activity.area", AREA_ANY);
        areaM = prefs.getFloat("activity.areaM", (float) Units.bigToMeters(50));
        this.list = view.findViewById(R.id.activity_list);
        // Sort and how far back, over the list: a header row so it scrolls with it.
        final android.widget.LinearLayout controls = new android.widget.LinearLayout(view.getContext());
        controls.setOrientation(android.widget.LinearLayout.HORIZONTAL);
        sort = Math.max(0, Math.min(SORTS.length - 1, prefs.getInt("activity.sort", 0)));
        sortButton = controlButton(controls, false);
        windowButton = controlButton(controls, true);
        sortButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                new AlertDialog.Builder(getMapView().getContext())
                        .setTitle("Order the list")
                        .setSingleChoiceItems(SORTS, sort, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                sort = which;
                                prefs.edit().putInt("activity.sort", sort).apply();
                                buildRows();
                                labelControls();
                                adapter.notifyDataSetChanged();
                                list.setSelection(0);
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
        windowButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final String[] labels = new String[Filters.WINDOW_CHOICES.length];
                int current = 0;
                for (int i = 0; i < labels.length; i++) {
                    final int h = Filters.WINDOW_CHOICES[i];
                    labels[i] = h >= 48 ? "Last " + (h / 24) + " days" : "Last " + h + " hours";
                    if (h == feed.filters.windowHours)
                        current = i;
                }
                new AlertDialog.Builder(getMapView().getContext())
                        .setTitle("How far back")
                        .setSingleChoiceItems(labels, current, new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                // The same window as the pane's Filters: one setting, so the
                                // list and the map never answer different questions.
                                feed.filters.windowHours = Filters.WINDOW_CHOICES[which];
                                feed.filters.save();
                                feed.refresh();
                                labelControls();
                                load();
                            }
                        })
                        .setNegativeButton("Cancel", null)
                        .show();
            }
        });
        list.addHeaderView(controls, null, false);
        list.setAdapter(adapter);
        labelControls();
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View v, int position, long id) {
                final int p = position - list.getHeaderViewsCount();
                if (p < 0 || p >= rows.size())
                    return;
                final Object row = rows.get(p);
                if (row instanceof Activity.Fire)
                    goTo((Activity.Fire) row);
                else
                    goTo((com.atakmap.android.firecast.model.Feds.Fire) row);
            }
        });
        view.findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeDropDown();
                feed.reopenPane();
            }
        });
        view.findViewById(R.id.btn_reload).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                load();
            }
        });
        view.findViewById(R.id.btn_where).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickState();
            }
        });
        view.findViewById(R.id.btn_area).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickArea();
            }
        });
        labelButtons();
    }

    private void labelButtons() {
        ((Button) view.findViewById(R.id.btn_where)).setText(state == null ? "Where: Any state" : "Where: " + state);
        ((Button) view.findViewById(R.id.btn_area)).setText("Area: " + areaName());
    }

    private String areaName() {
        if (AREA_VIEW.equals(area))
            return "What is in view";
        if (AREA_RADIUS.equals(area))
            return "Within " + Units.formatBig(areaM) + " of My Location";
        return "Lower 48";
    }

    /** The same Area control as the pane, with Lower 48 in place of Everything. */
    private void pickArea() {
        final String[] labels = new String[2 + AREA_CHOICES.length];
        labels[0] = "Lower 48";
        labels[1] = "What is in view";
        int current = AREA_VIEW.equals(area) ? 1 : 0;
        for (int i = 0; i < AREA_CHOICES.length; i++) {
            labels[2 + i] = "Within " + AREA_CHOICES[i] + " " + Units.bigLabel() + " of My Location";
            if (AREA_RADIUS.equals(area) && Math.abs(Units.bigToMeters(AREA_CHOICES[i]) - areaM) < 1)
                current = 2 + i;
        }
        new AlertDialog.Builder(getMapView().getContext())
                .setTitle("Area")
                .setSingleChoiceItems(labels, current, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        dialog.dismiss();
                        if (which == 0)
                            area = AREA_ANY;
                        else if (which == 1)
                            area = AREA_VIEW;
                        else {
                            area = AREA_RADIUS;
                            areaM = Units.bigToMeters(AREA_CHOICES[which - 2]);
                        }
                        prefs.edit().putString("activity.area", area).putFloat("activity.areaM", (float) areaM).apply();
                        labelButtons();
                        load();
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        showDropDown(view, HALF_WIDTH, FULL_HEIGHT, FULL_WIDTH, HALF_HEIGHT, this);
        load();
    }

    /** Takes the map to a fire; the list stays open. */
    private void goTo(Activity.Fire f) {
        keepListUntil = System.currentTimeMillis() + 8000;
        markPending(f.lat, f.lon, "Loading " + f.title() + "...");
        areaHolds(f.lat, f.lon);
        // Wide enough to hold a fire and its detections, not so wide that the extent
        // fetch comes back with a county's worth of industry around it.
        final double half = 0.08d;
        try {
            DetectionFeed.fitVisible(getMapView(), f.lat - half, f.lon - half, f.lat + half, f.lon + half);
        } catch (Exception e) {
            Log.w(TAG, "go to fire failed", e);
        }
        // The list is GOES's, so GOES is drawn: a tapped fire with the feed off showed
        // nothing (operator, 2026-10-30). Its NASA perimeter, when the row names one, is
        // drawn too: the row said "NASA perimeter: 54 ac" over a map with no outline.
        if (!feed.filters.isOn("goes"))
            feed.filters.setOn("goes", true);
        if (matched.get(f) != null && !feed.filters.isOn("feds"))
            feed.filters.setOn("feds", true);
        // The list stays open, so the next fire is one tap away (operator, 2026-10-30):
        // the map goes there and the feeds ask for that area now.
        keepListUntil = System.currentTimeMillis() + 8000;
        feed.refreshFor(f.lat - half, f.lon - half, f.lat + half, f.lon + half);
    }

    /**
     * An Area of "within N of My Location" that does not hold the fire becomes "What is
     * in view", or the feeds keep asking around My Location and the fire never draws:
     * a fire in Arizona tapped with the device's location in Louisiana showed a
     * Loading mark and then nothing (operator, 2026-12-16). Said, not done quietly.
     */
    private void areaHolds(double lat, double lon) {
        final Filters f = feed.filters;
        if (!f.areaIsRadius())
            return;
        final double[] p = feed.areaPoint();
        if (p != null && DetectionFeed.metersBetween(p, lat, lon) <= f.areaM)
            return;
        f.area = Filters.AREA_VIEW;
        f.save();
        android.widget.Toast.makeText(getMapView().getContext(),
                "Area is now What is in view, so the map shows this fire.", android.widget.Toast.LENGTH_LONG).show();
    }

    /** One of the two buttons over the list, half the row each. */
    private Button controlButton(android.widget.LinearLayout row, boolean second) {
        final View holder = PluginLayoutInflater.inflate(pluginContext, R.layout.model_run_row, null);
        final Button b = holder.findViewById(R.id.run_name);
        ((ViewGroup) b.getParent()).removeView(b);
        b.setGravity(android.view.Gravity.CENTER);
        final android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (second)
            lp.leftMargin = (int) (6 * view.getContext().getResources().getDisplayMetrics().density);
        row.addView(b, lp);
        return b;
    }

    private void labelControls() {
        if (sortButton == null)
            return;
        sortButton.setText(SORTS[sort]);
        windowButton.setText("Last " + feed.filters.windowLabel());
    }

    /** Takes the map to a NASA perimeter and draws it: the feed is turned on if it was off. */
    private void goTo(com.atakmap.android.firecast.model.Feds.Fire p) {
        keepListUntil = System.currentTimeMillis() + 8000;
        markPending(p.lat(), p.lon(), "Loading NASA perimeter...");
        areaHolds(p.lat(), p.lon());
        final double padLat = (p.north - p.south) * 0.3 + 0.01, padLon = (p.east - p.west) * 0.3 + 0.01;
        try {
            DetectionFeed.fitVisible(getMapView(), p.south - padLat, p.west - padLon, p.north + padLat, p.east + padLon);
        } catch (Exception e) {
            Log.w(TAG, "go to perimeter failed", e);
        }
        if (!feed.filters.isOn("feds"))
            feed.filters.setOn("feds", true);
        keepListUntil = System.currentTimeMillis() + 8000;
        feed.refreshFor(p.south - padLat, p.west - padLon, p.north + padLat, p.east + padLon);
    }

    private void pickState() {
        final List<String> options = new ArrayList<>();
        options.add("Any state");
        options.addAll(states);
        int current = 0;
        for (int i = 0; i < states.size(); i++)
            if (states.get(i).equals(state))
                current = i + 1;
        new AlertDialog.Builder(getMapView().getContext())
                .setTitle("Where to look")
                .setSingleChoiceItems(options.toArray(new String[0]), current,
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface dialog, int which) {
                                dialog.dismiss();
                                state = which == 0 ? null : options.get(which);
                                labelButtons();
                                load();
                            }
                        })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Fetches the summary on the worker and redraws. */
    private void load() {
        if (loading)
            return;
        loading = true;
        status("Looking…");
        final long since = feed.filters.since(System.currentTimeMillis());
        final String want = state;
        // The area, read on main where the map can be asked. A radius is a box to the
        // service and a circle here; the view is the view.
        Esri.Box box = null;
        from = null;
        noFix = false;
        if (AREA_VIEW.equals(area)) {
            box = feed.viewBox();
            loadedBox = box;
            from = feed.areaPoint();
            noFix = feed.noFix;
        } else if (AREA_RADIUS.equals(area)) {
            from = feed.areaPoint();
            noFix = feed.noFix;
            if (from != null)
                box = DetectionFeed.boxAround(from, areaM);
        }
        final Esri.Box wantBox = box;
        final double[] measureFrom = from;
        final double within = AREA_RADIUS.equals(area) ? areaM : -1;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                List<Activity.Fire> found = null;
                List<String> foundStates = null;
                List<com.atakmap.android.firecast.model.Feds.Fire> foundPerimeters = null;
                String error = null;
                try {
                    found = Activity.fires(since, want, wantBox);
                    if (within > 0 && measureFrom != null) {
                        final List<Activity.Fire> inside = new ArrayList<>();
                        for (Activity.Fire f : found)
                            if (DetectionFeed.metersBetween(measureFrom, f.lat, f.lon) <= within)
                                inside.add(f);
                        found = inside;
                    }
                    // NASA's perimeters for the same area: the box asked for, or around the
                    // fires found when the area is a state or everywhere. A failure here
                    // leaves the fires as they are.
                    try {
                        Esri.Box pbox = wantBox;
                        if (pbox == null && !found.isEmpty()) {
                            double s0 = 90, w0 = 180, n0 = -90, e0 = -180;
                            for (Activity.Fire f : found) {
                                s0 = Math.min(s0, f.lat);
                                n0 = Math.max(n0, f.lat);
                                w0 = Math.min(w0, f.lon);
                                e0 = Math.max(e0, f.lon);
                            }
                            pbox = new Esri.Box(Math.max(-90, s0 - 0.3), Math.max(-180, w0 - 0.3),
                                    Math.min(90, n0 + 0.3), Math.min(180, e0 + 0.3));
                        }
                        foundPerimeters = pbox == null ? new ArrayList<com.atakmap.android.firecast.model.Feds.Fire>()
                                : com.atakmap.android.firecast.model.Feds.inBox(pbox.south, pbox.west, pbox.north, pbox.east);
                        if (within > 0 && measureFrom != null) {
                            final List<com.atakmap.android.firecast.model.Feds.Fire> inside = new ArrayList<>();
                            for (com.atakmap.android.firecast.model.Feds.Fire p : foundPerimeters)
                                if (DetectionFeed.metersBetween(measureFrom, p.lat(), p.lon()) <= within)
                                    inside.add(p);
                            foundPerimeters = inside;
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "NASA perimeters for the list: " + e);
                    }
                    // The state list is only worth rebuilding while looking everywhere;
                    // inside one state the feed would only ever name that one.
                    if (want == null)
                        foundStates = Activity.states(since);
                } catch (Exception e) {
                    Log.w(TAG, "activity summary failed", e);
                    error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                }
                final List<Activity.Fire> result = found;
                final List<String> resultStates = foundStates;
                final List<com.atakmap.android.firecast.model.Feds.Fire> resultPerimeters = foundPerimeters;
                final String err = error;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        loading = false;
                        if (err != null) {
                            status("Could not read the summary: " + err);
                            return;
                        }
                        fires = result;
                        perimeters = resultPerimeters != null ? resultPerimeters
                                : new ArrayList<com.atakmap.android.firecast.model.Feds.Fire>();
                        // Nearest first: a big outline far away is not what "in view" is asking.
                        if (measureFrom != null)
                            java.util.Collections.sort(perimeters, new java.util.Comparator<com.atakmap.android.firecast.model.Feds.Fire>() {
                                @Override
                                public int compare(com.atakmap.android.firecast.model.Feds.Fire a,
                                        com.atakmap.android.firecast.model.Feds.Fire b) {
                                    return Double.compare(DetectionFeed.metersBetween(measureFrom, a.lat(), a.lon()),
                                            DetectionFeed.metersBetween(measureFrom, b.lat(), b.lon()));
                                }
                            });
                        matched.clear();
                        for (Activity.Fire f : fires)
                            for (com.atakmap.android.firecast.model.Feds.Fire p : perimeters)
                                if (f.lat >= p.south - 0.01 && f.lat <= p.north + 0.01
                                        && f.lon >= p.west - 0.01 && f.lon <= p.east + 0.01) {
                                    matched.put(f, p);
                                    break;
                                }
                        namePerimeters();
                        buildRows();
                        if (resultStates != null)
                            states = resultStates;
                        adapter.notifyDataSetChanged();
                        describe();
                    }
                });
            }
        });
    }

    private void describe() {
        String where = state == null ? "the lower 48" : state;
        if (AREA_VIEW.equals(area))
            where = "the area on screen" + (state == null ? "" : " in " + state);
        else if (AREA_RADIUS.equals(area))
            where = "within " + Units.formatBig(areaM) + (noFix ? " of the map center (no GPS fix)" : " of you")
                    + (state == null ? "" : " in " + state);
        if (fires.isEmpty()) {
            status("Nothing burning in " + where + " in the last " + feed.filters.windowLabel()
                    + " that GOES has seen." + (perimeters.isEmpty() ? ""
                    : " " + perimeters.size() + " NASA " + (perimeters.size() == 1 ? "perimeter" : "perimeters")
                            + " from the last 3 days below."));
            return;
        }
        // The limit goes on the panel, not in a manual nobody has open: this is GOES, and
        // GOES here is CONUS, so an empty list is not the same as empty ground.
        int established = 0;
        for (Activity.Fire f : fires)
            if (f.established())
                established++;
        final int onceOnly = fires.size() - established;
        final StringBuilder sb = new StringBuilder();
        sb.append(established).append(established == 1 ? " fire in " : " fires in ").append(where)
                .append(", last ").append(feed.filters.windowLabel()).append('.');
        if (onceOnly > 0)
            sb.append(' ').append(onceOnly).append(" seen once, often a burn pile.");
        sb.append(" MW is heat seen from space. GOES, lower 48 only.");
        if (loosePerimeters > 0)
            sb.append(' ').append(loosePerimeters).append(loosePerimeters == 1 ? " NASA perimeter" : " NASA perimeters")
                    .append(" from the last 3 days with no GOES fire in it, listed after the fires.");
        status(sb.toString());
    }

    private void status(String s) {
        ((TextView) view.findViewById(R.id.activity_status)).setText(s);
    }

    /** The one list: fires burning now, then perimeters no fire sits in, then one-scan detections. */
    private void buildRows() {
        final java.util.Set<com.atakmap.android.firecast.model.Feds.Fire> used = new java.util.HashSet<>(matched.values());
        final List<Object> out = new ArrayList<>();
        for (Activity.Fire f : fires)
            if (f.established())
                out.add(f);
        loosePerimeters = 0;
        for (com.atakmap.android.firecast.model.Feds.Fire p : perimeters)
            if (!used.contains(p)) {
                out.add(p);
                loosePerimeters++;
            }
        for (Activity.Fire f : fires)
            if (!f.established())
                out.add(f);
        if (sort != 0)
            java.util.Collections.sort(out, new java.util.Comparator<Object>() {
                @Override
                public int compare(Object a, Object b) {
                    switch (sort) {
                        case 1:
                            return Long.compare(seen(b), seen(a));
                        case 2:
                            return Double.compare(distance(a), distance(b));
                        default:
                            final int c = Double.compare(acresOf(b), acresOf(a));
                            return c != 0 ? c : Double.compare(power(b), power(a));
                    }
                }
            });
        rows = out;
    }

    /** When a row was last seen: the newest detection, or when NASA drew the outline. */
    private static long seen(Object r) {
        return r instanceof Activity.Fire ? ((Activity.Fire) r).last : ((com.atakmap.android.firecast.model.Feds.Fire) r).atMs;
    }

    private double distance(Object r) {
        final double[] p = from != null ? from : center();
        if (p == null)
            return 0;
        if (r instanceof Activity.Fire)
            return DetectionFeed.metersBetween(p, ((Activity.Fire) r).lat, ((Activity.Fire) r).lon);
        final com.atakmap.android.firecast.model.Feds.Fire f = (com.atakmap.android.firecast.model.Feds.Fire) r;
        return DetectionFeed.metersBetween(p, f.lat(), f.lon());
    }

    private double[] center() {
        final com.atakmap.coremap.maps.coords.GeoPoint c = getMapView().getPoint().get();
        return c == null ? null : new double[] { c.getLatitude(), c.getLongitude() };
    }

    /** Acres, from the NASA perimeter the row is or sits in; 0 when there is none. */
    private double acresOf(Object r) {
        final com.atakmap.android.firecast.model.Feds.Fire p = r instanceof Activity.Fire ? matched.get(r)
                : (com.atakmap.android.firecast.model.Feds.Fire) r;
        return p == null || Double.isNaN(p.areaKm2) ? 0 : p.areaKm2;
    }

    private static double power(Object r) {
        return r instanceof Activity.Fire ? ((Activity.Fire) r).peakMw : 0;
    }

    private class Adapter extends BaseAdapter {
        @Override
        public int getCount() {
            return rows.size();
        }

        @Override
        public Object getItem(int position) {
            return rows.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            View v = convertView;
            if (v == null) {
                v = PluginLayoutInflater.inflate(pluginContext, R.layout.activity_row, null);
                // Two lines: the second carries the NASA perimeter a fire sits in.
                final TextView d = v.findViewById(R.id.fire_detail);
                d.setSingleLine(false);
                d.setMaxLines(2);
            }
            final Object row = rows.get(position);
            if (!(row instanceof Activity.Fire))
                return perimeterRow(v, (com.atakmap.android.firecast.model.Feds.Fire) row);
            final Activity.Fire f = (Activity.Fire) row;
            ((TextView) v.findViewById(R.id.fire_name)).setText(f.title());
            final StringBuilder sb = new StringBuilder();
            if (f.name != null && f.state != null)
                sb.append(f.state).append(" · ");
            if (f.durationHours >= 0.5)
                sb.append(String.format(Locale.US, "burning %.1f h", f.durationHours));
            else if (f.hits > 1)
                sb.append(f.hits).append(" detections");
            else
                // Said plainly, because it is the row's biggest caveat: one scan is not a
                // fire yet, and in farm country most of them are not fires at all.
                sb.append("one scan only");
            if (f.durationHours >= 0.5 && f.hits > 1)
                sb.append(" · ").append(f.hits).append(" detections");
            if (f.last > 0)
                sb.append(" · last ").append(ago(f.last));
            if (from != null)
                sb.append(" · ").append(Units.rangeBearing(from, f.lat, f.lon))
                        .append(noFix ? " of map center" : " of you");
            final com.atakmap.android.firecast.model.Feds.Fire p = matched.get(f);
            if (p != null)
                sb.append("\nNASA perimeter: ").append(acres(p)).append(", outline ").append(age(p.atMs)).append(" old");
            ((TextView) v.findViewById(R.id.fire_detail)).setText(sb.toString());
            runButton(v, p);
            ((TextView) v.findViewById(R.id.fire_power)).setText(f.powerText());
            return v;
        }
    }

    /** "Coconino County, AZ / burning 3 days · outline 37 h old · 40 mi NE of you / 6,192 ac". */
    private View perimeterRow(View v, com.atakmap.android.firecast.model.Feds.Fire p) {
        final String place = places.get(p.id);
        ((TextView) v.findViewById(R.id.fire_name)).setText(place != null ? place : "NASA fire event perimeter");
        final StringBuilder sb = new StringBuilder("NASA perimeter · ");
        if (!Double.isNaN(p.burningDays))
            sb.append(p.burningDays <= 0 ? "first seen in this outline" : p.burningDays < 1 ? "burning half a day"
                    : "burning " + Math.round(p.burningDays) + (Math.round(p.burningDays) == 1 ? " day" : " days"));
        sb.append(Double.isNaN(p.burningDays) ? "" : " · ").append("outline ").append(age(p.atMs)).append(" old");
        if (from != null)
            sb.append(" · ").append(Units.rangeBearing(from, p.lat(), p.lon())).append(noFix ? " of map center" : " of you");
        ((TextView) v.findViewById(R.id.fire_detail)).setText(sb.toString());
        ((TextView) v.findViewById(R.id.fire_power)).setText(acres(p));
        runButton(v, p);
        return v;
    }

    /** Shows the row's Run a Model button when it has a NASA perimeter, and hides it when not. */
    private void runButton(View v, final com.atakmap.android.firecast.model.Feds.Fire p) {
        final View b = v.findViewById(R.id.run_model);
        b.setVisibility(p == null ? View.GONE : View.VISIBLE);
        b.setOnClickListener(p == null ? null : new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                // The same way in as the perimeter's own detail panel: the model page opens
                // with this outline as the start.
                final android.content.Intent i = new android.content.Intent(com.atakmap.android.firecast.model.ModelReceiver.ACTION)
                        .putExtra("fedsId", p.id).putExtra("fedsAt", p.atMs)
                        .putExtra("fedsBox", new double[] { p.south, p.west, p.north, p.east })
                        .putExtra("fedsDays", p.burningDays);
                closeDropDown();
                com.atakmap.android.ipc.AtakBroadcast.getInstance().sendBroadcast(i);
            }
        });
    }

    private static String acres(com.atakmap.android.firecast.model.Feds.Fire p) {
        return Double.isNaN(p.areaKm2) ? "size not known" : String.format(Locale.US, "%,.0f ac", p.areaKm2 * 247.105d);
    }

    /** County and state for the first rows, one at a time, the list redrawn as they come. */
    private void namePerimeters() {
        final List<com.atakmap.android.firecast.model.Feds.Fire> want = new ArrayList<>();
        for (int i = 0; i < perimeters.size() && want.size() < NAMED_ROWS; i++)
            if (!places.containsKey(perimeters.get(i).id))
                want.add(perimeters.get(i));
        if (want.isEmpty())
            return;
        placeWorker.execute(new Runnable() {
            @Override
            public void run() {
                for (final com.atakmap.android.firecast.model.Feds.Fire p : want) {
                    String name;
                    try {
                        name = com.atakmap.android.firecast.model.Feds.place(p.lat(), p.lon());
                    } catch (Exception e) {
                        name = null;
                    }
                    if (name == null)
                        continue;
                    final String got = name;
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            places.put(p.id, got);
                            adapter.notifyDataSetChanged();
                        }
                    });
                }
            }
        });
    }

    /** "14 h", "40 min": how long ago, without the word. */
    private static String age(long when) {
        final long mins = Math.max(0L, System.currentTimeMillis() - when) / 60000L;
        return mins < 120 ? mins + " min" : (mins / 60) + " h";
    }

    private static String ago(long when) {
        final long mins = Math.max(0L, System.currentTimeMillis() - when) / 60000L;
        if (mins < 60)
            return mins + " min ago";
        return (mins / 60) + " h ago";
    }

    @Override
    public void onDropDownSelectionRemoved() {
    }

    @Override
    public void onDropDownVisible(boolean v) {
        try {
            if (v)
                getMapView().addOnMapMovedListener(moved);
            else {
                getMapView().removeOnMapMovedListener(moved);
                main.removeCallbacks(settled);
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onDropDownSizeChanged(double width, double height) {
    }

    @Override
    public void onDropDownClose() {
        try {
            getMapView().removeOnMapMovedListener(moved);
        } catch (Exception ignored) {
        }
        main.removeCallbacks(settled);
    }

    @Override
    protected void disposeImpl() {
        clearPending.run();
        worker.shutdownNow();
        placeWorker.shutdownNow();
    }
}
