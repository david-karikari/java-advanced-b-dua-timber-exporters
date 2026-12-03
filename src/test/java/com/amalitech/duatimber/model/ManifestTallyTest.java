package com.amalitech.duatimber.model;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Merging tallies, and the immutability that lets a tally cross from a worker thread. */
class ManifestTallyTest {

    private static final ManifestTally FIRST = new ManifestTally(
            Map.of("VESSEL_001", 50_000L), 2, List.of("flag A", "flag B"));
    private static final ManifestTally SECOND = new ManifestTally(
            Map.of("VESSEL_002", 30_000L), 1, List.of("flag C"));

    @Test
    void plusAddsVesselTotalsAndOverweightCounts() {
        ManifestTally total = FIRST.plus(SECOND);

        assertAll(
                () -> assertEquals(Map.of("VESSEL_001", 50_000L, "VESSEL_002", 30_000L),
                        total.vesselTotalsKg()),
                () -> assertEquals(2, total.vesselCount()),
                () -> assertEquals(80_000L, total.grandTotalKg()),
                () -> assertEquals(3, total.overweightContainers()));
    }

    @Test
    void plusSumsAVesselThatAppearsInBothTallies() {
        ManifestTally again = new ManifestTally(Map.of("VESSEL_001", 7_000L), 0, List.of());

        assertEquals(Map.of("VESSEL_001", 57_000L), FIRST.plus(again).vesselTotalsKg());
    }

    @Test
    void plusKeepsFlagsInOrderThisTallyFirst() {
        assertEquals(List.of("flag A", "flag B", "flag C"), FIRST.plus(SECOND).overweightFlags());
    }

    @Test
    void plusKeepsOnlyTheFirstOccurrenceOfARepeatedFlagButCountsEveryContainer() {
        ManifestTally repeat = new ManifestTally(Map.of(), 1, List.of("flag C", "flag A"));

        ManifestTally total = FIRST.plus(repeat);

        assertAll(
                () -> assertEquals(List.of("flag A", "flag B", "flag C"), total.overweightFlags()),
                () -> assertEquals(3, total.overweightContainers()));
    }

    @Test
    void emptyIsTheIdentityForPlus() {
        assertAll(
                () -> assertEquals(FIRST, ManifestTally.EMPTY.plus(FIRST)),
                () -> assertEquals(FIRST, FIRST.plus(ManifestTally.EMPTY)),
                () -> assertEquals(0, ManifestTally.EMPTY.vesselCount()),
                () -> assertEquals(0L, ManifestTally.EMPTY.grandTotalKg()));
    }

    @Test
    void tallyCannotBeChangedThroughItsAccessors() {
        assertAll(
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> FIRST.vesselTotalsKg().put("VESSEL_009", 1L)),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> FIRST.overweightFlags().add("flag Z")));
    }

    @Test
    void tallyIsNotChangedWhenTheCollectionsItWasBuiltFromChange() {
        Map<String, Long> totals = new HashMap<>(Map.of("VESSEL_001", 1_000L));
        List<String> flags = new ArrayList<>(List.of("flag A"));
        ManifestTally tally = new ManifestTally(totals, 1, flags);

        totals.put("VESSEL_002", 2_000L);
        flags.add("flag B");

        assertAll(
                () -> assertEquals(Map.of("VESSEL_001", 1_000L), tally.vesselTotalsKg()),
                () -> assertEquals(List.of("flag A"), tally.overweightFlags()));
    }
}
