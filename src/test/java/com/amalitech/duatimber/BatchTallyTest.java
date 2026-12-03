package com.amalitech.duatimber;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The command line: which command runs, what it prints, and the exit code it returns. */
class BatchTallyTest {

    private static final Path SAMPLE_DATA = Path.of("data");
    private static final int SUCCESS = 0;
    private static final int FAILURE = 1;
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
    void noCommandAndUnknownCommandBothPrintTheReport() throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            BatchTally.run(new String[] {}, SAMPLE_DATA);
            BatchTally.run(new String[] {"report"}, SAMPLE_DATA);

            assertEquals(2 * SAMPLE_REPORT.size(), console.out().lines().count());
        }
    }

    @Test
    void mainPrintsTheReportForTheDataFolder() throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            BatchTally.main(new String[] {"run"});

            assertEquals(SAMPLE_REPORT, console.out().lines().toList());
        }
    }

    @Test
    void failedReportPrintsNothingToOutAndFailsWithTheReason(@TempDir Path folder)
            throws Exception {
        Files.writeString(folder.resolve("VESSEL_001_manifest.log"),
                "VESSEL_001,DUA001-01,EXPORT,heavy\n");

        try (ConsoleCapture console = new ConsoleCapture()) {
            int exitCode = BatchTally.run(new String[] {"run"}, folder);

            assertAll(
                    () -> assertEquals(FAILURE, exitCode),
                    () -> assertEquals("", console.out(), "no partial report"),
                    () -> assertTrue(console.err().startsWith(
                            "Tally failed: Could not tally manifest "), console.err()),
                    () -> assertTrue(console.err().contains("weight \"heavy\""), console.err()));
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

    @Test
    void nonNumericStressArgumentIsRejectedBeforeAnyRun() {
        assertThrows(NumberFormatException.class,
                () -> BatchTally.run(new String[] {"stress", "many"}, SAMPLE_DATA));
    }
}
