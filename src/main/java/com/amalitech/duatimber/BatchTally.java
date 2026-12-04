package com.amalitech.duatimber;

import com.amalitech.duatimber.cli.CommandLine;
import com.amalitech.duatimber.cli.UsageException;
import com.amalitech.duatimber.model.CauseChain;
import com.amalitech.duatimber.model.ManifestException;
import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.function.IntConsumer;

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
    private static final String USAGE =
            "Usage: BatchTally [run | stress [runs] [threads] | generate]";
    private static final int SUCCESS_EXIT_CODE = 0;
    private static final int FAILURE_EXIT_CODE = 1;
    private static final int USAGE_EXIT_CODE = 2;

    private BatchTally() {
    }

    public static void main(String[] args) throws InterruptedException {
        exitOnFailure(run(args, DATA), System::exit);
    }

    /**
     * Ends the process with {@code exitCode} if the command failed. On success it does nothing, so
     * the process ends normally with code 0. {@code main} passes {@code System::exit}; tests pass
     * an action that records the code, so they can check both paths without stopping the JVM.
     */
    static void exitOnFailure(int exitCode, IntConsumer exit) {
        if (exitCode != SUCCESS_EXIT_CODE) {
            exit.accept(exitCode);
        }
    }

    /**
     * Runs one command against the manifests in {@code dataFolder}.
     *
     * @return the process exit code: 0 on success, 1 if the data or files are at fault, 2 if the
     *     arguments are invalid
     */
    static int run(String[] args, Path dataFolder) throws InterruptedException {
        CommandLine commandLine;
        try {
            commandLine = CommandLine.parse(args);
        } catch (UsageException invalid) {
            System.err.println("Invalid arguments: " + invalid.getMessage());
            System.err.println(USAGE);
            return USAGE_EXIT_CODE;
        }
        String failureLabel = commandLine.command().failureLabel();
        try {
            commandLine.command().execute(commandLine, dataFolder);
            return SUCCESS_EXIT_CODE;
        } catch (ManifestException failure) {
            return reportFailure(failureLabel + failure.getMessage(), failure.getCause());
        } catch (IOException failure) {
            return reportFailure(failureLabel + describe(failure), failure);
        }
    }

    private static int reportFailure(String headline, Throwable firstCause) {
        System.err.println(headline);
        CauseChain.print(firstCause, System.err);
        return FAILURE_EXIT_CODE;
    }

    private static String describe(IOException failure) {
        return failure instanceof NoSuchFileException missing
                ? "file or folder not found: " + missing.getFile()
                : failure.getMessage();
    }
}
