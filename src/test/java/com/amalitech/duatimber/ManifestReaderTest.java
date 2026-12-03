package com.amalitech.duatimber;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ManifestReaderTest {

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
}
