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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ManifestReaderTest {

    private static final String VALID_RECORD = "VESSEL_001,DUA001-01,EXPORT,20000";

    @Test
    void unreadableManifestFailsWithFileNameAndCause(@TempDir Path folder) {
        Path missingManifest = folder.resolve("VESSEL_999_manifest.log");

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> new ManifestReader().read(missingManifest));

        assertAll(
                () -> assertTrue(failure.getMessage().contains("VESSEL_999_manifest.log"),
                        "message names the file: " + failure.getMessage()),
                () -> assertInstanceOf(IOException.class, failure.getCause(),
                        "original IOException kept as the cause"));
    }

    @Test
    void unknownConsignmentTypeFailsNamingFileLineAndValidTypes(@TempDir Path folder)
            throws IOException {
        Path manifest = writeManifest(folder, VALID_RECORD,
                "VESSEL_001,DUA001-02,TRANSHIPMENT,20000");

        ManifestException failure = assertThrows(ManifestException.class,
                () -> new ManifestReader().read(manifest));

        assertAll(
                () -> assertTrue(failure.getMessage().contains("VESSEL_001_manifest.log"),
                        "names the file: " + failure.getMessage()),
                () -> assertTrue(failure.getMessage().contains("line 2"),
                        "names the line: " + failure.getMessage()),
                () -> assertTrue(failure.getMessage().contains("TRANSHIPMENT"),
                        "names the unknown type: " + failure.getMessage()),
                () -> assertTrue(failure.getMessage().contains("DOMESTIC")
                                && failure.getMessage().contains("EXPORT"),
                        "lists the valid types: " + failure.getMessage()));
    }

    @Test
    void recordWithMissingFieldFailsNamingFileAndLine(@TempDir Path folder) throws IOException {
        Path manifest = writeManifest(folder, VALID_RECORD, VALID_RECORD,
                "VESSEL_001,DUA001-03,EXPORT");

        ManifestException failure = assertThrows(ManifestException.class,
                () -> new ManifestReader().read(manifest));

        assertAll(
                () -> assertTrue(failure.getMessage().contains("VESSEL_001_manifest.log"),
                        "names the file: " + failure.getMessage()),
                () -> assertTrue(failure.getMessage().contains("line 3"),
                        "names the line: " + failure.getMessage()));
    }

    @Test
    void emptyManifestGivesAnEmptyTally(@TempDir Path folder) throws IOException {
        Path manifest = Files.writeString(folder.resolve("VESSEL_001_manifest.log"), "");

        assertEquals(ManifestTally.EMPTY, new ManifestReader().read(manifest),
                "no vessel, no weight, no flags (as the original)");
    }

    @Test
    void windowsLineEndingsAreReadLikeUnixOnes(@TempDir Path folder) throws IOException {
        Path manifest = Files.writeString(folder.resolve("VESSEL_001_manifest.log"),
                "VESSEL_001,DUA001-01,EXPORT,27000\r\nVESSEL_001,DUA001-02,DOMESTIC,28001\r\n");

        ManifestTally tally = new ManifestReader().read(manifest);

        assertAll(
                () -> assertEquals(Map.of("VESSEL_001", 55_001L), tally.vesselTotalsKg()),
                () -> assertEquals(2, tally.overweightContainers()),
                () -> assertEquals(List.of(
                        "Overweight: DUA001-01 on VESSEL_001, 27000 kg (export limit 26000)",
                        "Overweight: DUA001-02 on VESSEL_001, 28001 kg (domestic limit 28000)"),
                        tally.overweightFlags(), "no carriage return left in the flag text"));
    }

    /**
     * The original crashed a worker here and silently lost the rest of the file. Whether blank
     * lines should be skipped instead is an open question for operations (DESIGN_DECISIONS.md).
     */
    @Test
    void blankLineFailsNamingFileAndLine(@TempDir Path folder) throws IOException {
        Path manifest = writeManifest(folder, VALID_RECORD, "", VALID_RECORD);

        ManifestException failure = assertThrows(ManifestException.class,
                () -> new ManifestReader().read(manifest));

        assertAll(
                () -> assertTrue(failure.getMessage().contains("VESSEL_001_manifest.log"),
                        "names the file: " + failure.getMessage()),
                () -> assertTrue(failure.getMessage().contains("line 2"),
                        "names the line: " + failure.getMessage()),
                () -> assertTrue(failure.getMessage()
                                .endsWith("expected 4 comma-separated fields but found 1"),
                        "says what is wrong: " + failure.getMessage()));
    }

    private static Path writeManifest(Path folder, String... lines) throws IOException {
        Path manifest = folder.resolve("VESSEL_001_manifest.log");
        Files.writeString(manifest, String.join("\n", lines) + "\n");
        return manifest;
    }
}
