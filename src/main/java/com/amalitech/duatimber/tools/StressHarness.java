package com.amalitech.duatimber.tools;

import com.amalitech.duatimber.model.CauseChain;
import com.amalitech.duatimber.model.ManifestException;
import com.amalitech.duatimber.model.ManifestTally;
import com.amalitech.duatimber.tally.BatchTallier;
import com.amalitech.duatimber.tally.ManifestReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Runs the tally many times and compares each result with the known correct answer in
 * {@code EXPECTED.txt}. A run is wrong if any figure differs or if the tally failed; a failed run
 * is also counted as having a crashed worker. If any run failed, the first failure and its causes
 * are printed after the summary.
 */
public final class StressHarness {

    private static final int MAX_RUNS_SHOWN = 10;
    private static final String CRASH_SUFFIX = ", a worker thread crashed";

    private final Path dataFolder;

    public StressHarness(Path dataFolder) {
        this.dataFolder = dataFolder;
    }

    public void run(int runs, int threads) throws IOException, InterruptedException {
        Expected expected = Expected.readFrom(dataFolder.resolve(DataGenerator.EXPECTED_FILE));
        ManifestReader reader = new ManifestReader();
        BatchTallier tallier = new BatchTallier(reader, threads);
        int wrong = 0;
        int crashed = 0;
        RunOutcome firstFailure = null;
        for (int run = 0; run < runs; run++) {
            RunOutcome outcome = tallyOnce(tallier, run);
            if (outcome.failed()) {
                crashed++;
                if (firstFailure == null) {
                    firstFailure = outcome;
                }
            }
            if (outcome.failed() || !expected.matches(outcome.tally())) {
                if (wrong < MAX_RUNS_SHOWN) {
                    String description = describeRun(run, outcome.tally(), expected);
                    System.out.println(outcome.failed() ? description + CRASH_SUFFIX : description);
                }
                wrong++;
            }
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrong + " wrong, "
                + crashed + " with a crashed worker, " + (runs - wrong) + " correct");
        System.out.println("--- log readers opened: " + reader.readersOpened()
                + ", closed: " + reader.readersClosed());
        if (firstFailure != null) {
            printFailure(firstFailure);
        }
    }

    private RunOutcome tallyOnce(BatchTallier tallier, int run)
            throws IOException, InterruptedException {
        try {
            return new RunOutcome(run, tallier.tally(dataFolder), null);
        } catch (ManifestException failure) {
            return new RunOutcome(run, ManifestTally.EMPTY, failure);
        }
    }

    /** Prints why a run failed: its message, then one line per cause, without stack frames. */
    private static void printFailure(RunOutcome outcome) {
        System.out.println("--- first failure, run " + outcome.run() + ": "
                + outcome.failure().getMessage());
        CauseChain.print(outcome.failure().getCause(), System.out);
    }

    private static String describeRun(int run, ManifestTally tally, Expected expected) {
        return "run " + run + ": grand " + tally.grandTotalKg()
                + " (expected " + expected.grandTotalKg() + "), overweight containers "
                + tally.overweightContainers()
                + " (expected " + expected.overweightContainers() + "), overweight flags "
                + tally.overweightFlags().size()
                + " (expected " + expected.overweightFlags() + ")";
    }

    /** One run's result: its tally, or the failure that stopped it (then the tally is empty). */
    private record RunOutcome(int run, ManifestTally tally, ManifestException failure) {

        boolean failed() {
            return failure != null;
        }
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
