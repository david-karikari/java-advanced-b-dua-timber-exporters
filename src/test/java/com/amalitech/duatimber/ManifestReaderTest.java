package com.amalitech.duatimber;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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

    private static Path writeManifest(Path folder, String... lines) throws IOException {
        Path manifest = folder.resolve("VESSEL_001_manifest.log");
        Files.writeString(manifest, String.join("\n", lines) + "\n");
        return manifest;
    }
}
