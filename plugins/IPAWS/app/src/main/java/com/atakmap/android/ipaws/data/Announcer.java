package com.atakmap.android.ipaws.data;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Which alerts are news. The decision {@code AlertManager.announce} used to make inline,
 * moved here as pure Java so a JUnit test can reach it (ops #2157: the When setting
 * must never change a notification, and "read the code" is not a test of that).
 *
 * <p>Seen-ness is tracked against everything the FEED returned, not against what the
 * filter kept, so an alert the filter dropped is not forgotten and announced when a
 * severity or category is switched back on. The first pass after start, and the first
 * after the areas change, only record what is there.
 *
 * <p>The When setting hides alerts from the list and the map. It must not reach this
 * class: the caller passes the alerts kept <b>before</b> the time window.
 */
public final class Announcer {

    /** Whether an alert is in the place the operator asked to be told about. */
    public interface Where {
        boolean accepts(Alert a, Set<String> keptIds);
    }

    private final Set<String> announced = new HashSet<>();
    private boolean primed;
    /**
     * The areas the last pass asked for. When this changes, the next pass re-primes:
     * alerts from newly chosen states were always there, we just were not looking.
     */
    private Set<String> announcedAreas = new LinkedHashSet<>();

    /**
     * The alerts to tell the operator about, worst first. Empty on the first pass and
     * on a pass where the areas changed.
     *
     * @param raw  every alert the feed returned
     * @param kept the alerts the filter keeps, before the When time window
     */
    public List<Alert> fresh(List<Alert> raw, List<Alert> kept, Filter filter,
            Where where, Comparator<Alert> order) {
        final Set<String> keptIds = new HashSet<>();
        for (Alert a : kept)
            keptIds.add(a.id);

        final Set<String> areasNow = new LinkedHashSet<>(filter.areas);
        final boolean areasChanged = !areasNow.equals(announcedAreas);
        announcedAreas = areasNow;

        final List<Alert> fresh = new ArrayList<>();
        for (Alert a : raw)
            if (announced.add(a.id) && primed && !areasChanged
                    && filter.shouldNotify(a) && where.accepts(a, keptIds))
                fresh.add(a);
        Collections.sort(fresh, order);
        primed = true;
        // Ids the FEED has dropped are forgotten, or the set grows all day; one that
        // comes back after expiring is genuinely new again.
        final Set<String> live = new HashSet<>();
        for (Alert a : raw)
            live.add(a.id);
        announced.retainAll(live);
        return fresh;
    }
}
