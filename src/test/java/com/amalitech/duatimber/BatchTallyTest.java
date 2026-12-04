package com.amalitech.duatimber;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The command line: which command runs, what it prints, and the exit code it returns. */
class BatchTallyTest {

    private static final Path SAMPLE_DATA = Path.of("data");
    private static final int SUCCESS = 0;
    private static final int FAILURE = 1;
    private static final int USAGE_ERROR = 2;
    private static final String USAGE =
            "Usage: BatchTally [run | stress [runs] [threads] | generate]";
    private static final String HEAVY_IS_NOT_A_WEIGHT =
            "weight \"heavy\" is not a whole number of kilograms";
    private static final List<String> SAMPLE_REPORT = List.of(
            "150 vessels loaded, 191802923 kg in total.",
            "251 containers over their legal limit, for example:",
            "  Overweight: DUA001-23 on VESSEL_001, 26334 kg (export limit 26000)",
            "  Overweight: DUA001-27 on VESSEL_001, 26156 kg (export limit 26000)",
            "  Overweight: DUA002-21 on VESSEL_002, 26596 kg (export limit 26000)",
            "  Overweight: DUA002-47 on VESSEL_002, 26148 kg (export limit 26000)",
            "  Overweight: DUA003-48 on VESSEL_003, 26496 kg (export limit 26000)");

    @Test
    void runPrintsTheSampleReportAndSucceeds() throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {"run"}, SAMPLE_DATA);

            assertAll(
                    () -> assertEquals(SUCCESS, exitCode),
                    () -> assertEquals(SAMPLE_REPORT, console.out().lines().toList()),
                    () -> assertEquals("", console.err()));
        }
    }

    @Test
    void noCommandPrintsTheReport() throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {}, SAMPLE_DATA);

            assertAll(
                    () -> assertEquals(SUCCESS, exitCode),
                    () -> assertEquals(SAMPLE_REPORT, console.out().lines().toList()));
        }
    }

    @ParameterizedTest(name = "\"{0}\" is not a command")
    @ValueSource(strings = {"report", "strss", "RUN"})
    void unknownCommandIsAUsageErrorAndRunsNothing(String command) throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {command}, SAMPLE_DATA);

            assertAll(
                    () -> assertEquals(USAGE_ERROR, exitCode),
                    () -> assertEquals("", console.out(), "nothing was run"),
                    () -> assertEquals(List.of(
                            "Invalid arguments: unknown command \"" + command + "\".",
                            USAGE), console.err().lines().toList()));
        }
    }

    @Test
    void mainPrintsTheReportForTheDataFolder() throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            BatchTally.main(new String[] {"run"});

            assertEquals(SAMPLE_REPORT, console.out().lines().toList());
        }
    }

    @ParameterizedTest(name = "exit code {0} ends the process with it")
    @ValueSource(ints = {FAILURE, USAGE_ERROR})
    void failedRunEndsTheProcessWithItsExitCode(int exitCode) {
        List<Integer> exits = new ArrayList<>();

        BatchTally.exitOnFailure(exitCode, exits::add);

        assertEquals(List.of(exitCode), exits);
    }

    @Test
    void successfulRunLetsTheProcessEndNormally() {
        List<Integer> exits = new ArrayList<>();

        BatchTally.exitOnFailure(SUCCESS, exits::add);

        assertEquals(List.of(), exits, "System.exit is not called, so exit code 0 is the default");
    }

    @Test
    void failedReportPrintsNothingToOutAndEveryCauseWithoutStackFrames(@TempDir Path folder)
            throws Exception {
        Path manifest = Files.writeString(folder.resolve("VESSEL_001_manifest.log"),
                "VESSEL_001,DUA001-01,EXPORT,heavy\n");

        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {"run"}, folder);

            assertAll(
                    () -> assertEquals(FAILURE, exitCode),
                    () -> assertEquals("", console.out(), "no partial report"),
                    () -> assertEquals(List.of(
                            "Tally failed: Could not tally manifest " + manifest,
                            "  caused by ManifestException: Invalid record at line 1 of "
                                    + manifest + ": " + HEAVY_IS_NOT_A_WEIGHT,
                            "  caused by IllegalArgumentException: " + HEAVY_IS_NOT_A_WEIGHT,
                            "  caused by NumberFormatException: For input string: \"heavy\""),
                            console.err().lines().toList()));
        }
    }

    @Test
    void missingDataFolderFailsNamingItWithoutStackFrames(@TempDir Path parent)
            throws Exception {
        Path missing = parent.resolve("data");

        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {"run"}, missing);

            assertAll(
                    () -> assertEquals(FAILURE, exitCode),
                    () -> assertEquals(List.of(
                            "Tally failed: file or folder not found: " + missing,
                            "  caused by NoSuchFileException: " + missing),
                            console.err().lines().toList()));
        }
    }

    @Test
    void stressWithoutExpectedAnswerFailsNamingTheFile(@TempDir Path folder) throws Exception {
        Path expected = folder.resolve("EXPECTED.txt");

        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {"stress", "1"}, folder);

            assertAll(
                    () -> assertEquals(FAILURE, exitCode),
                    () -> assertEquals(List.of(
                            "Stress test failed: file or folder not found: " + expected,
                            "  caused by NoSuchFileException: " + expected),
                            console.err().lines().toList()));
        }
    }

    @Test
    void generateIntoAFileInsteadOfAFolderFails(@TempDir Path parent) throws Exception {
        Path notAFolder = Files.writeString(parent.resolve("data"), "a file, not a folder");

        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {"generate"}, notAFolder);

            List<String> errors = console.err().lines().toList();
            assertAll(
                    () -> assertEquals(FAILURE, exitCode),
                    () -> assertEquals("Generate failed: " + notAFolder, errors.get(0)),
                    () -> assertEquals("  caused by FileAlreadyExistsException: " + notAFolder,
                            errors.get(1)));
        }
    }

    @Test
    void stressUsesTheGivenRunsAndTheDefaultThreads() throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {"stress", "2"}, SAMPLE_DATA);

            assertAll(
                    () -> assertEquals(SUCCESS, exitCode),
                    () -> assertTrue(console.out().contains("--- 2 runs on 16 threads: 0 wrong,"
                            + " 0 with a crashed worker, 2 correct"), console.out()));
        }
    }

    @Test
    void stressUsesTheGivenThreads() throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            BatchTally.run(new String[] {"stress", "1", "3"}, SAMPLE_DATA);

            assertTrue(console.out().contains("--- 1 runs on 3 threads: 0 wrong"), console.out());
        }
    }

    @Test
    void generateWritesTheDataIntoTheGivenFolder(@TempDir Path folder) throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {"generate"}, folder);

            assertAll(
                    () -> assertEquals(SUCCESS, exitCode),
                    () -> assertTrue(Files.exists(folder.resolve("EXPECTED.txt"))),
                    () -> assertTrue(console.out().startsWith("Generated 150 files."),
                            console.out()));
        }
    }

    @ParameterizedTest(name = "\"{0}\" is a usage error about {1}")
    @CsvSource({
        "stress many,     runs,    many",
        "stress 0,        runs,    0",
        "stress 5 -1,     threads, -1",
        "stress 5 three,  threads, three",
        "stress 5 0,      threads, 0",
    })
    void invalidStressArgumentIsAUsageErrorBeforeAnyRun(String commandLine, String argument,
            String value) throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(commandLine.split(" "), SAMPLE_DATA);

            assertAll(
                    () -> assertEquals(USAGE_ERROR, exitCode),
                    () -> assertEquals("", console.out(), "nothing was run"),
                    () -> assertEquals(List.of(
                            "Invalid arguments: " + argument
                                    + " must be a whole number of at least 1, but was \""
                                    + value + "\".",
                            USAGE),
                            console.err().lines().toList()));
        }
    }
}
