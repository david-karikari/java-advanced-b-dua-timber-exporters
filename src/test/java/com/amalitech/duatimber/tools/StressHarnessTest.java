package com.amalitech.duatimber.tools;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.duatimber.ConsoleCapture;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The stress harness compares every run with {@code EXPECTED.txt}. Each test uses a one-manifest
 * folder: 20,000 kg plus 27,000 kg on an export limit, so one container is overweight.
 */
class StressHarnessTest {

    private static final String MANIFEST = String.join("\n",
            "VESSEL_001,DUA001-01,EXPORT,20000",
            "VESSEL_001,DUA001-02,EXPORT,27000") + "\n";
    private static final String MANIFEST_FILE = "VESSEL_001_manifest.log";
    private static final String CORRECT_EXPECTATION = "47000,1,1";
    private static final String HEAVY_IS_NOT_A_WEIGHT =
            "weight \"heavy\" is not a whole number of kilograms";
    private static final int RUNS = 3;
    private static final int THREADS = 2;

    @Test
    void correctRunsAreCountedAndEveryReaderIsClosed(@TempDir Path folder) throws Exception {
        writeData(folder, MANIFEST, CORRECT_EXPECTATION);

        List<String> output = stress(folder, RUNS);

        assertEquals(List.of(
                "--- 3 runs on 2 threads: 0 wrong, 0 with a crashed worker, 3 correct",
                "--- log readers opened: 3, closed: 3"), output);
    }

    @ParameterizedTest(name = "expectation \"{0}\" makes every run wrong")
    @ValueSource(strings = {"1,1,1", "47000,9,1", "47000,1,9"})
    void runIsWrongWhenAnyFigureDiffers(String expectation, @TempDir Path folder)
            throws Exception {
        writeData(folder, MANIFEST, expectation);

        List<String> output = stress(folder, 1);

        assertAll(
                () -> assertEquals(3, output.size(), String.join("\n", output)),
                () -> assertTrue(output.get(0).startsWith("run 0: grand 47000 (expected "),
                        output.get(0)),
                () -> assertEquals(
                        "--- 1 runs on 2 threads: 1 wrong, 0 with a crashed worker, 0 correct",
                        output.get(1)));
    }

    @Test
    void failedTallyCountsAsWrongAndCrashedAndSaysWhy(@TempDir Path folder) throws Exception {
        writeData(folder, "VESSEL_001,DUA001-01,EXPORT,heavy\n", CORRECT_EXPECTATION);
        Path manifest = folder.resolve(MANIFEST_FILE);

        List<String> output = stress(folder, 1);

        assertEquals(List.of(
                "run 0: grand 0 (expected 47000), overweight containers 0 (expected 1),"
                        + " overweight flags 0 (expected 1), a worker thread crashed",
                "--- 1 runs on 2 threads: 1 wrong, 1 with a crashed worker, 0 correct",
                "--- log readers opened: 1, closed: 1",
                "--- first failure, run 0: Could not tally manifest " + manifest,
                "  caused by ManifestException: Invalid record at line 1 of " + manifest + ": "
                        + HEAVY_IS_NOT_A_WEIGHT,
                "  caused by IllegalArgumentException: " + HEAVY_IS_NOT_A_WEIGHT,
                "  caused by NumberFormatException: For input string: \"heavy\""), output);
    }

    @Test
    void onlyTheFirstFailureIsExplained(@TempDir Path folder) throws Exception {
        writeData(folder, "VESSEL_001,DUA001-01,EXPORT,heavy\n", CORRECT_EXPECTATION);

        List<String> output = stress(folder, 3);

        assertAll(
                () -> assertEquals(1, output.stream()
                        .filter(line -> line.startsWith("--- first failure")).count()),
                () -> assertTrue(output.contains("--- first failure, run 0: "
                        + "Could not tally manifest " + folder.resolve(MANIFEST_FILE)),
                        String.join("\n", output)));
    }

    @Test
    void onlyTheFirstTenWrongRunsAreDescribed(@TempDir Path folder) throws Exception {
        writeData(folder, MANIFEST, "1,1,1");

        List<String> output = stress(folder, 12);

        assertAll(
                () -> assertEquals(12, output.size(), "10 run lines and 2 summary lines"),
                () -> assertTrue(output.get(9).startsWith("run 9: "), output.get(9)),
                () -> assertTrue(output.get(10).contains("12 wrong"), output.get(10)));
    }

    private static List<String> stress(Path folder, int runs) throws Exception {
        try (ConsoleCapture console = new ConsoleCapture()) {
            new StressHarness(folder).run(runs, THREADS);
            return console.out().lines().toList();
        }
    }

    private static void writeData(Path folder, String manifest, String expectation)
            throws IOException {
        Files.writeString(folder.resolve(MANIFEST_FILE), manifest);
        Files.writeString(folder.resolve("EXPECTED.txt"), expectation + "\n");
    }
}
