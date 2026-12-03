package com.amalitech.duatimber;

import com.amalitech.duatimber.model.CauseChain;
import com.amalitech.duatimber.model.ManifestException;
import com.amalitech.duatimber.tally.BatchTallier;
import com.amalitech.duatimber.tally.ManifestReader;
import com.amalitech.duatimber.tally.TallyReport;
import com.amalitech.duatimber.tools.DataGenerator;
import com.amalitech.duatimber.tools.StressHarness;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/**
 * Dua Timber Exporters daily manifest tally. Reads the port's manifest files, one per vessel,
 * totals the weight loaded on each vessel, and flags every container over its legal limit.
 *
 * <p>Usage: {@code run} (default) prints the report; {@code stress [runs] [threads]} runs the
 * stress harness; {@code generate} rewrites the sample data.
 *
 * <p>Exit codes: 0 on success; 1 when the data or files are at fault, with the reason and its
 * causes on standard error; 2 when the arguments are invalid, with a usage line.
 */
public final class BatchTally {

    private static final Path DATA = Path.of("data");
    private static final int REPORT_THREADS = 8;
    private static final Argument STRESS_RUNS = new Argument(1, "runs", 200);
    private static final Argument STRESS_THREADS = new Argument(2, "threads", 16);
    private static final String USAGE =
            "Usage: BatchTally [run | stress [runs] [threads] | generate]";
    private static final int SUCCESS_EXIT_CODE = 0;
    private static final int FAILURE_EXIT_CODE = 1;
    private static final int USAGE_EXIT_CODE = 2;

    private BatchTally() {
    }

    public static void main(String[] args) throws InterruptedException {
        int exitCode = run(args, DATA);
        if (exitCode != SUCCESS_EXIT_CODE) {
            System.exit(exitCode);
        }
    }

    /**
     * Runs one command against the manifests in {@code dataFolder}.
     *
     * @return the process exit code: 0 on success, 1 if the data or files are at fault, 2 if the
     *     arguments are invalid
     */
    static int run(String[] args, Path dataFolder) throws InterruptedException {
        String command = args.length > 0 ? args[0] : "run";
        try {
            switch (command) {
                case "generate" -> new DataGenerator(dataFolder).generate();
                case "stress" -> new StressHarness(dataFolder).run(
                        positiveArgument(args, STRESS_RUNS),
                        positiveArgument(args, STRESS_THREADS));
                default -> printReport(dataFolder);
            }
            return SUCCESS_EXIT_CODE;
        } catch (UsageException invalid) {
            System.err.println("Invalid arguments: " + invalid.getMessage());
            System.err.println(USAGE);
            return USAGE_EXIT_CODE;
        } catch (ManifestException failure) {
            return reportFailure(failureLabel(command) + failure.getMessage(), failure.getCause());
        } catch (IOException failure) {
            return reportFailure(failureLabel(command) + describe(failure), failure);
        }
    }

    private static void printReport(Path dataFolder) throws IOException, InterruptedException {
        BatchTallier tallier = new BatchTallier(new ManifestReader(), REPORT_THREADS);
        System.out.print(new TallyReport().format(tallier.tally(dataFolder)));
    }

    private static int reportFailure(String headline, Throwable firstCause) {
        System.err.println(headline);
        CauseChain.print(firstCause, System.err);
        return FAILURE_EXIT_CODE;
    }

    private static String failureLabel(String command) {
        return switch (command) {
            case "stress" -> "Stress test failed: ";
            case "generate" -> "Generate failed: ";
            default -> "Tally failed: ";
        };
    }

    private static String describe(IOException failure) {
        return failure instanceof NoSuchFileException missing
                ? "file or folder not found: " + missing.getFile()
                : failure.getMessage();
    }

    private static int positiveArgument(String[] args, Argument argument) throws UsageException {
        if (args.length <= argument.index()) {
            return argument.defaultValue();
        }
        String text = args[argument.index()];
        int value;
        try {
            value = Integer.parseInt(text);
        } catch (NumberFormatException notANumber) {
            throw new UsageException(argument.mustBePositive(text), notANumber);
        }
        if (value < 1) {
            throw new UsageException(argument.mustBePositive(text), null);
        }
        return value;
    }

    /** A numeric command-line argument: its position, its name in messages, and its default. */
    private record Argument(int index, String name, int defaultValue) {

        String mustBePositive(String text) {
            return name + " must be a whole number of at least 1, but was \"" + text + "\".";
        }
    }

    /** The user typed invalid arguments: nothing to debug, so its stack trace is never printed. */
    private static final class UsageException extends Exception {

        UsageException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
