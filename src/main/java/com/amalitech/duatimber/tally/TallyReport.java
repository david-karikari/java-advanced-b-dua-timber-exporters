package com.amalitech.duatimber.tally;

import com.amalitech.duatimber.model.ManifestTally;
import java.util.ArrayList;
import java.util.List;

/** The daily report text, worded exactly as the original tally printed it. */
public final class TallyReport {

    private static final int EXAMPLE_FLAGS = 5;

    public String format(ManifestTally tally) {
        List<String> lines = new ArrayList<>();
        lines.add(tally.vesselCount() + " vessels loaded, " + tally.grandTotalKg()
                + " kg in total.");
        lines.add(tally.overweightContainers()
                + " containers over their legal limit, for example:");
        tally.overweightFlags().stream()
                .limit(EXAMPLE_FLAGS)
                .forEach(flag -> lines.add("  " + flag));
        StringBuilder report = new StringBuilder();
        lines.forEach(line -> report.append(line).append(System.lineSeparator()));
        return report.toString();
    }
}
