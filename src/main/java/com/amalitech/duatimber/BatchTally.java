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
    private static final int SUCCESS_EXIT_CODE = 0;
    private static final int FAILURE_EXIT_CODE = 1;

    private BatchTally() {
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        int exitCode = run(args, DATA);
        if (exitCode != SUCCESS_EXIT_CODE) {
            System.exit(exitCode);
        }
    }

    /**
     * Runs one command against the manifests in {@code dataFolder}.
     *
     * @return the process exit code: 0 on success, 1 if the report could not be produced
     */
    static int run(String[] args, Path dataFolder) throws IOException, InterruptedException {
        String command = args.length > 0 ? args[0] : "run";
        switch (command) {
            case "generate" -> new DataGenerator(dataFolder).generate();
            case "stress" -> new StressHarness(dataFolder).run(
                    intArgument(args, 1, DEFAULT_STRESS_RUNS),
                    intArgument(args, 2, DEFAULT_STRESS_THREADS));
            default -> {
                return printReport(dataFolder);
            }
        }
        return SUCCESS_EXIT_CODE;
    }

    private static int printReport(Path dataFolder) throws IOException, InterruptedException {
        try {
            BatchTallier tallier = new BatchTallier(new ManifestReader(), REPORT_THREADS);
            System.out.print(new TallyReport().format(tallier.tally(dataFolder)));
            return SUCCESS_EXIT_CODE;
        } catch (ManifestException failure) {
            System.err.println("Tally failed: " + failure.getMessage());
            failure.printStackTrace();
            return FAILURE_EXIT_CODE;
        }
    }

    private static int intArgument(String[] args, int index, int defaultValue) {
        return args.length > index ? Integer.parseInt(args[index]) : defaultValue;
    }
}
