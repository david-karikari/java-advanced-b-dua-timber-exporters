package com.amalitech.duatimber.tally;

import com.amalitech.duatimber.model.ManifestException;
import com.amalitech.duatimber.model.ManifestRecord;
import com.amalitech.duatimber.model.ManifestTally;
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
public final class ManifestReader implements ManifestSource {

    private final AtomicInteger readersOpened = new AtomicInteger();
    private final AtomicInteger readersClosed = new AtomicInteger();

    @Override
    public ManifestTally read(Path manifest) {
        try (BufferedReader reader = open(manifest)) {
            return tallyLines(manifest, reader);
        } catch (IOException failure) {
            throw new UncheckedIOException("Could not read manifest " + manifest, failure);
        }
    }

    public int readersOpened() {
        return readersOpened.get();
    }

    public int readersClosed() {
        return readersClosed.get();
    }

    private static ManifestTally tallyLines(Path manifest, BufferedReader reader)
            throws IOException {
        Map<String, Long> vesselTotals = new LinkedHashMap<>();
        long overweight = 0;
        List<String> flags = new ArrayList<>();
        int lineNumber = 0;
        String line;
        while ((line = reader.readLine()) != null) {
            lineNumber++;
            ManifestRecord record = parse(manifest, line, lineNumber);
            vesselTotals.merge(record.vessel(), record.weightKg(), Long::sum);
            if (record.isOverweight()) {
                overweight++;
                flags.add(record.overweightFlag());
            }
        }
        return new ManifestTally(vesselTotals, overweight, flags);
    }

    private static ManifestRecord parse(Path manifest, String line, int lineNumber) {
        try {
            return ManifestRecord.parse(line);
        } catch (IllegalArgumentException invalid) {
            throw new ManifestException("Invalid record at line " + lineNumber + " of "
                    + manifest + ": " + invalid.getMessage(), invalid);
        }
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
