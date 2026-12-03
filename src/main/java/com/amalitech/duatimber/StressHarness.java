package com.amalitech.duatimber;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Runs the tally many times and compares each result with the known correct answer in
 * {@code EXPECTED.txt}. A run is wrong if any figure differs or if the tally failed; a failed run
 * is also counted as having a crashed worker.
 */
final class StressHarness {

    private static final int MAX_RUNS_SHOWN = 10;
    private static final String CRASH_SUFFIX = ", a worker thread crashed";

    private final Path dataFolder;

    StressHarness(Path dataFolder) {
        this.dataFolder = dataFolder;
    }

    void run(int runs, int threads) throws IOException, InterruptedException {
        Expected expected = Expected.readFrom(dataFolder.resolve(DataGenerator.EXPECTED_FILE));
        ManifestReader reader = new ManifestReader();
        BatchTallier tallier = new BatchTallier(reader, threads);
        int wrong = 0;
        int crashed = 0;
        for (int run = 0; run < runs; run++) {
            Optional<ManifestTally> result = tallyOnce(tallier);
            ManifestTally tally = result.orElse(ManifestTally.EMPTY);
            boolean failed = result.isEmpty();
            if (failed) {
                crashed++;
            }
            if (failed || !expected.matches(tally)) {
                if (wrong < MAX_RUNS_SHOWN) {
                    String description = describeRun(run, tally, expected);
                    System.out.println(failed ? description + CRASH_SUFFIX : description);
                }
                wrong++;
            }
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrong + " wrong, "
                + crashed + " with a crashed worker, " + (runs - wrong) + " correct");
        System.out.println("--- log readers opened: " + reader.readersOpened()
                + ", closed: " + reader.readersClosed());
    }

    private Optional<ManifestTally> tallyOnce(BatchTallier tallier)
            throws IOException, InterruptedException {
        try {
            return Optional.of(tallier.tally(dataFolder));
        } catch (ManifestException failure) {
            return Optional.empty();
        }
    }

    private static String describeRun(int run, ManifestTally tally, Expected expected) {
        return "run " + run + ": grand " + tally.grandTotalKg()
                + " (expected " + expected.grandTotalKg() + "), overweight containers "
                + tally.overweightContainers()
                + " (expected " + expected.overweightContainers() + "), overweight flags "
                + tally.overweightFlags().size()
                + " (expected " + expected.overweightFlags() + ")";
    }

    private record Expected(long grandTotalKg, long overweightContainers, int overweightFlags) {

        static Expected readFrom(Path file) throws IOException {
            String[] fields = Files.readString(file).trim().split(",");
            return new Expected(Long.parseLong(fields[0]), Long.parseLong(fields[1]),
                    Integer.parseInt(fields[2]));
        }

        boolean matches(ManifestTally tally) {
            return tally.grandTotalKg() == grandTotalKg
                    && tally.overweightContainers() == overweightContainers
                    && tally.overweightFlags().size() == overweightFlags;
        }
    }
}
