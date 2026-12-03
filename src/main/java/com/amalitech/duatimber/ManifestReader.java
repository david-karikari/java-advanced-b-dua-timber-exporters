package com.amalitech.duatimber;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Reads manifest files from disk. Safe to share between threads: each call reads into its own
 * local state, and the reader counters are atomic.
 */
final class ManifestReader implements ManifestSource {

    private final AtomicInteger readersOpened = new AtomicInteger();
    private final AtomicInteger readersClosed = new AtomicInteger();

    @Override
    public ManifestTally read(Path manifest) {
        try (BufferedReader reader = open(manifest)) {
            return tallyLines(reader);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read manifest " + manifest, e);
        }
    }

    int readersOpened() {
        return readersOpened.get();
    }

    int readersClosed() {
        return readersClosed.get();
    }

    private ManifestTally tallyLines(BufferedReader reader) throws IOException {
        Map<String, Long> vesselTotals = new LinkedHashMap<>();
        long overweight = 0;
        List<String> flags = new ArrayList<>();
        String line;
        while ((line = reader.readLine()) != null) {
            String[] fields = line.split(",");
            String vessel = fields[0];
            String container = fields[1];
            String type = fields[2];
            long weightKg = Long.parseLong(fields[3]);
            if (type.equals("DOMESTIC")) {
                vesselTotals.merge(vessel, weightKg, Long::sum);
                if (weightKg > 28000) {
                    overweight++;
                    flags.add("Overweight: " + container + " on " + vessel + ", " + weightKg
                            + " kg (domestic limit 28000)");
                }
            } else if (type.equals("EXPORT")) {
                vesselTotals.merge(vessel, weightKg, Long::sum);
                if (weightKg > 26000) {
                    overweight++;
                    flags.add("Overweight: " + container + " on " + vessel + ", " + weightKg
                            + " kg (export limit 26000)");
                }
            }
        }
        return new ManifestTally(vesselTotals, overweight, flags);
    }

    private BufferedReader open(Path manifest) throws IOException {
        BufferedReader reader = new BufferedReader(new FileReader(manifest.toFile())) {
            @Override
            public void close() throws IOException {
                readersClosed.incrementAndGet();
                super.close();
            }
        };
        readersOpened.incrementAndGet();
        return reader;
    }
}
