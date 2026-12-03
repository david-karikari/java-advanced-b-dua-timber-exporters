package com.amalitech.duatimber;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Dua Timber Exporters daily manifest tally. Reads the port's manifest files, one per vessel,
 * totals the weight loaded on each vessel, and flags every container over its legal limit.
 *
 * <p>Usage: {@code run} (default) prints the report; {@code stress [runs] [threads]} runs the
 * stress harness; {@code generate} rewrites the sample data.
 */
public final class BatchTally {

    private static final Path DATA = Path.of("data");
    private static final int REPORT_THREADS = 8;
    private static final int DEFAULT_STRESS_RUNS = 200;
    private static final int DEFAULT_STRESS_THREADS = 16;
    private static final int FAILURE_EXIT_CODE = 1;

    private BatchTally() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        String command = args.length > 0 ? args[0] : "run";
        switch (command) {
            case "generate" -> new DataGenerator(DATA).generate();
            case "stress" -> new StressHarness(DATA).run(
                    intArgument(args, 1, DEFAULT_STRESS_RUNS),
                    intArgument(args, 2, DEFAULT_STRESS_THREADS));
            default -> printReport();
        }
    }

    private static void printReport() throws IOException, InterruptedException {
        try {
            BatchTallier tallier = new BatchTallier(new ManifestReader(), REPORT_THREADS);
            System.out.print(new TallyReport().format(tallier.tally(DATA)));
        } catch (ManifestException failure) {
            System.err.println("Tally failed: " + failure.getMessage());
            failure.printStackTrace();
            System.exit(FAILURE_EXIT_CODE);
        }
    }

    private static int intArgument(String[] args, int index, int defaultValue) {
        return args.length > index ? Integer.parseInt(args[index]) : defaultValue;
    }
}
