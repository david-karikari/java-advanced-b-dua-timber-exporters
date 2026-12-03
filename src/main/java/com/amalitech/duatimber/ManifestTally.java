package com.amalitech.duatimber;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The tally of one manifest, or of several merged together: kilograms per vessel, the number of
 * overweight containers, and the overweight flags in the order they were found. Immutable, so it is
 * safe to hand from a worker thread to the thread that merges.
 */
record ManifestTally(Map<String, Long> vesselTotalsKg, long overweightContainers,
        List<String> overweightFlags) {

    static final ManifestTally EMPTY = new ManifestTally(Map.of(), 0, List.of());

    ManifestTally {
        vesselTotalsKg = Collections.unmodifiableMap(new LinkedHashMap<>(vesselTotalsKg));
        overweightFlags = List.copyOf(overweightFlags);
    }

    /**
     * Returns this tally followed by {@code other}. Vessel totals are added, overweight counts are
     * added, and flags keep their first occurrence in order, as the original report did.
     */
    ManifestTally plus(ManifestTally other) {
        Map<String, Long> totals = new LinkedHashMap<>(vesselTotalsKg);
        other.vesselTotalsKg.forEach((vessel, kg) -> totals.merge(vessel, kg, Long::sum));
        Set<String> flags = new LinkedHashSet<>(overweightFlags);
        flags.addAll(other.overweightFlags);
        return new ManifestTally(totals, overweightContainers + other.overweightContainers,
                new ArrayList<>(flags));
    }

    int vesselCount() {
        return vesselTotalsKg.size();
    }

    long grandTotalKg() {
        return vesselTotalsKg.values().stream().mapToLong(Long::longValue).sum();
    }
}
