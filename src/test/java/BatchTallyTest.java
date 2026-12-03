import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Regression tests for the defects recorded in ROOT_CAUSE_ANALYSIS.md.
 *
 * <p>The expected figures are those of the sample data in {@code data/} (see data/EXPECTED.txt).
 */
class BatchTallyTest {

    private static final int EXPECTED_VESSELS = 150;
    private static final long EXPECTED_GRAND_TOTAL_KG = 191_802_923L;
    private static final long EXPECTED_OVERWEIGHT_CONTAINERS = 251;
    private static final int EXPECTED_OVERWEIGHT_FLAGS = 251;
    private static final int CONCURRENT_THREADS = 16;
    private static final int CONCURRENT_RUNS = 50;

    @Test
    void closesEveryReaderItOpens() throws Exception {
        BatchTally.READERS_OPENED.set(0);
        BatchTally.READERS_CLOSED.set(0);

        new BatchTally().tally(1);

        assertEquals(BatchTally.READERS_OPENED.get(), BatchTally.READERS_CLOSED.get(),
                "every log reader that was opened must be closed");
    }

    @Test
    void multiThreadedTallyIsCorrectOnEveryRun() throws Exception {
        for (int run = 0; run < CONCURRENT_RUNS; run++) {
            BatchTally job = new BatchTally();
            long grandTotal = job.tally(CONCURRENT_THREADS);
            String context = "run " + run + " on " + CONCURRENT_THREADS + " threads";

            assertAll(context,
                    () -> assertEquals(EXPECTED_VESSELS, job.totals.size(), "vessels"),
                    () -> assertEquals(EXPECTED_GRAND_TOTAL_KG, grandTotal, "grand total kg"),
                    () -> assertEquals(EXPECTED_OVERWEIGHT_CONTAINERS, job.overweightContainers,
                            "overweight containers"),
                    () -> assertEquals(EXPECTED_OVERWEIGHT_FLAGS, job.warnings.size(),
                            "overweight flags"));
        }
    }

    @Test
    void malformedManifestFailsTheWholeTallyNamingTheFile(@TempDir Path folder) throws IOException {
        writeManifest(folder, "VESSEL_001_manifest.log", "VESSEL_001,DUA001-01,EXPORT,20000");
        writeManifest(folder, "VESSEL_002_manifest.log", "VESSEL_002,DUA002-01,EXPORT,not-a-number");

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> new BatchTally().tally(folder, CONCURRENT_THREADS));

        assertAll(
                () -> assertTrue(failure.getMessage().contains("VESSEL_002_manifest.log"),
                        "message names the failing file: " + failure.getMessage()),
                () -> assertInstanceOf(NumberFormatException.class, failure.getCause(),
                        "original parsing failure kept as the cause"));
    }

    @Test
    void failedTallyStillClosesEveryReader(@TempDir Path folder) throws IOException {
        writeManifest(folder, "VESSEL_001_manifest.log", "VESSEL_001,DUA001-01,EXPORT,20000");
        writeManifest(folder, "VESSEL_002_manifest.log", "VESSEL_002,DUA002-01,EXPORT,not-a-number");
        BatchTally.READERS_OPENED.set(0);
        BatchTally.READERS_CLOSED.set(0);

        assertThrows(Exception.class, () -> new BatchTally().tally(folder, CONCURRENT_THREADS));

        assertEquals(BatchTally.READERS_OPENED.get(), BatchTally.READERS_CLOSED.get(),
                "readers are closed even when a manifest fails");
    }

    @Test
    void unreadableManifestFailsWithFileNameAndCause(@TempDir Path folder) {
        Path missingManifest = folder.resolve("VESSEL_999_manifest.log");

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> new BatchTally().processFile(missingManifest));

        assertAll(
                () -> assertTrue(failure.getMessage().contains("VESSEL_999_manifest.log"),
                        "message names the file: " + failure.getMessage()),
                () -> assertInstanceOf(IOException.class, failure.getCause(),
                        "original IOException kept as the cause"));
    }

    private static void writeManifest(Path folder, String fileName, String line) throws IOException {
        Files.writeString(folder.resolve(fileName), line + "\n");
    }
}
