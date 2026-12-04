package com.amalitech.duatimber.tools;

import com.amalitech.duatimber.model.CauseChain;
import com.amalitech.duatimber.model.ManifestException;
import com.amalitech.duatimber.model.ManifestTally;
import com.amalitech.duatimber.tally.BatchTallier;
import com.amalitech.duatimber.tally.ManifestReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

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
        Scoreboard scoreboard = new Scoreboard(expected);
        for (int run = 0; run < runs; run++) {
            scoreboard.record(tallyOnce(tallier, run));
        }
        scoreboard.printWrongRuns();
        System.out.println("--- " + runs + " runs on " + threads + " threads: "
                + scoreboard.summary());
        System.out.println("--- log readers opened: " + reader.readersOpened()
                + ", closed: " + reader.readersClosed());
        scoreboard.printFirstFailure();
    }

    private RunOutcome tallyOnce(BatchTallier tallier, int run)
            throws IOException, InterruptedException {
        try {
            return new RunOutcome(run, tallier.tally(dataFolder), null);
        } catch (ManifestException failure) {
            return new RunOutcome(run, ManifestTally.EMPTY, failure);
        }
    }

    /**
     * Keeps count of wrong and crashed runs as they are recorded, keeps the description of the
     * first few wrong runs, and remembers the first failure. Recording prints nothing; the
     * {@code print} and {@code summary} methods report the results once every run is in.
     */
    private static final class Scoreboard {

        private final Expected expected;
        private final List<String> wrongRunsShown = new ArrayList<>();
        private int recorded;
        private int wrong;
        private int crashed;
        private RunOutcome firstFailure;

        Scoreboard(Expected expected) {
            this.expected = expected;
        }

        void record(RunOutcome outcome) {
            recorded++;
            if (outcome.failed()) {
                recordCrash(outcome);
            }
            if (outcome.failed() || !expected.matches(outcome.tally())) {
                recordWrong(outcome);
            }
        }

        private void recordCrash(RunOutcome outcome) {
            crashed++;
            if (firstFailure == null) {
                firstFailure = outcome;
            }
        }

        private void recordWrong(RunOutcome outcome) {
            if (wrong < MAX_RUNS_SHOWN) {
                wrongRunsShown.add(describe(outcome));
            }
            wrong++;
        }

        private String describe(RunOutcome outcome) {
            ManifestTally tally = outcome.tally();
            String description = "run " + outcome.run() + ": grand " + tally.grandTotalKg()
                    + " (expected " + expected.grandTotalKg() + "), overweight containers "
                    + tally.overweightContainers()
                    + " (expected " + expected.overweightContainers() + "), overweight flags "
                    + tally.overweightFlags().size()
                    + " (expected " + expected.overweightFlags() + ")";
            return outcome.failed() ? description + CRASH_SUFFIX : description;
        }

        /** Prints one line for each of the first wrong runs, in the order they were recorded. */
        void printWrongRuns() {
            wrongRunsShown.forEach(System.out::println);
        }

        String summary() {
            return wrong + " wrong, " + crashed + " with a crashed worker, "
                    + (recorded - wrong) + " correct";
        }

        /** Prints why the first failed run failed: its message, then one line per cause. */
        void printFirstFailure() {
            if (firstFailure == null) {
                return;
            }
            System.out.println("--- first failure, run " + firstFailure.run() + ": "
                    + firstFailure.failure().getMessage());
            CauseChain.print(firstFailure.failure().getCause(), System.out);
        }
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
