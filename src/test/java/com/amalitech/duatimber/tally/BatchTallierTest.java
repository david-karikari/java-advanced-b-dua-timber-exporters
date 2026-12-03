package com.amalitech.duatimber.tally;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.duatimber.model.ManifestException;
import com.amalitech.duatimber.model.ManifestTally;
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
class BatchTallierTest {

    private static final Path SAMPLE_DATA = Path.of("data");
    private static final int EXPECTED_VESSELS = 150;
    private static final long EXPECTED_GRAND_TOTAL_KG = 191_802_923L;
    private static final long EXPECTED_OVERWEIGHT_CONTAINERS = 251;
    private static final int EXPECTED_OVERWEIGHT_FLAGS = 251;
    private static final int CONCURRENT_THREADS = 16;
    private static final int CONCURRENT_RUNS = 50;
    private static final String VALID_RECORD = "VESSEL_001,DUA001-01,EXPORT,20000";
    private static final String NON_NUMERIC_WEIGHT_RECORD = "VESSEL_002,DUA002-01,EXPORT,heavy";

    @Test
    void closesEveryReaderItOpens() throws Exception {
        ManifestReader reader = new ManifestReader();

        new BatchTallier(reader, 1).tally(SAMPLE_DATA);

        assertEquals(reader.readersOpened(), reader.readersClosed(),
                "every log reader that was opened must be closed");
    }

    @Test
    void multiThreadedTallyIsCorrectOnEveryRun() throws Exception {
        for (int run = 0; run < CONCURRENT_RUNS; run++) {
            ManifestTally tally = new BatchTallier(new ManifestReader(), CONCURRENT_THREADS)
                    .tally(SAMPLE_DATA);
            String context = "run " + run + " on " + CONCURRENT_THREADS + " threads";

            assertAll(context,
                    () -> assertEquals(EXPECTED_VESSELS, tally.vesselCount(), "vessels"),
                    () -> assertEquals(EXPECTED_GRAND_TOTAL_KG, tally.grandTotalKg(),
                            "grand total kg"),
                    () -> assertEquals(EXPECTED_OVERWEIGHT_CONTAINERS, tally.overweightContainers(),
                            "overweight containers"),
                    () -> assertEquals(EXPECTED_OVERWEIGHT_FLAGS, tally.overweightFlags().size(),
                            "overweight flags"));
        }
    }

    @Test
    void malformedManifestFailsTheWholeTallyNamingTheFile(@TempDir Path folder) throws IOException {
        writeManifest(folder, "VESSEL_001_manifest.log", VALID_RECORD);
        writeManifest(folder, "VESSEL_002_manifest.log", NON_NUMERIC_WEIGHT_RECORD);
        BatchTallier tallier = new BatchTallier(new ManifestReader(), CONCURRENT_THREADS);

        ManifestException failure = assertThrows(ManifestException.class,
                () -> tallier.tally(folder));

        assertAll(
                () -> assertTrue(failure.getMessage().contains("VESSEL_002_manifest.log"),
                        "message names the failing file: " + failure.getMessage()),
                () -> assertTrue(failure.getCause().getMessage().contains("line 1"),
                        "cause names the failing line: " + failure.getCause().getMessage()),
                () -> assertInstanceOf(NumberFormatException.class, rootCause(failure),
                        "original parsing failure kept at the root of the cause chain"));
    }

    @Test
    void failedTallyStillClosesEveryReader(@TempDir Path folder) throws IOException {
        writeManifest(folder, "VESSEL_001_manifest.log", VALID_RECORD);
        writeManifest(folder, "VESSEL_002_manifest.log", NON_NUMERIC_WEIGHT_RECORD);
        ManifestReader reader = new ManifestReader();
        BatchTallier tallier = new BatchTallier(reader, CONCURRENT_THREADS);

        assertThrows(ManifestException.class, () -> tallier.tally(folder));

        assertEquals(reader.readersOpened(), reader.readersClosed(),
                "readers are closed even when a manifest fails");
    }

    private static Throwable rootCause(Throwable failure) {
        Throwable cause = failure;
        while (cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    private static void writeManifest(Path folder, String fileName, String line)
            throws IOException {
        Files.writeString(folder.resolve(fileName), line + "\n");
    }
}
