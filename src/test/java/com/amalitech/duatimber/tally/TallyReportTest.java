package com.amalitech.duatimber.tally;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.amalitech.duatimber.model.ManifestTally;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** The report text must stay exactly as the original tally printed it. */
class TallyReportTest {

    private static final String NEWLINE = System.lineSeparator();
    private static final Map<String, Long> TWO_VESSELS =
            Map.of("VESSEL_001", 100_000L, "VESSEL_002", 23_456L);

    private final TallyReport report = new TallyReport();

    @Test
    void reportWithNoOverweightContainersHasOnlyTheTwoSummaryLines() {
        ManifestTally tally = new ManifestTally(TWO_VESSELS, 0, List.of());

        assertEquals(lines(
                "2 vessels loaded, 123456 kg in total.",
                "0 containers over their legal limit, for example:"),
                report.format(tally));
    }

    @Test
    void reportShowsEveryFlagWhenThereAreFiveOrFewer() {
        ManifestTally tally = new ManifestTally(TWO_VESSELS, 5, flags(5));

        assertEquals(lines(
                "2 vessels loaded, 123456 kg in total.",
                "5 containers over their legal limit, for example:",
                "  flag 1", "  flag 2", "  flag 3", "  flag 4", "  flag 5"),
                report.format(tally));
    }

    @Test
    void reportShowsOnlyTheFirstFiveFlagsButCountsThemAll() {
        ManifestTally tally = new ManifestTally(TWO_VESSELS, 7, flags(7));

        assertEquals(lines(
                "2 vessels loaded, 123456 kg in total.",
                "7 containers over their legal limit, for example:",
                "  flag 1", "  flag 2", "  flag 3", "  flag 4", "  flag 5"),
                report.format(tally));
    }

    private static List<String> flags(int count) {
        return IntStream.rangeClosed(1, count)
                .mapToObj(number -> "flag " + number)
                .toList();
    }

    private static String lines(String... lines) {
        return String.join(NEWLINE, lines) + NEWLINE;
    }
}
