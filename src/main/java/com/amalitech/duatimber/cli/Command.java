package com.amalitech.duatimber.cli;

import com.amalitech.duatimber.tally.BatchTallier;
import com.amalitech.duatimber.tally.ManifestReader;
import com.amalitech.duatimber.tally.TallyReport;
import com.amalitech.duatimber.tools.DataGenerator;
import com.amalitech.duatimber.tools.StressHarness;
import java.io.IOException;
import java.nio.file.Path;

/**
 * The commands the program accepts. Each constant holds the word that selects it, the label put in
 * front of its failures, and what it does, so a new command cannot be added without all three.
 */
public enum Command {
    RUN("run", "Tally failed: ") {
        @Override
        public void execute(CommandLine commandLine, Path dataFolder)
                throws IOException, InterruptedException {
            BatchTallier tallier = new BatchTallier(new ManifestReader(), REPORT_THREADS);
            System.out.print(new TallyReport().format(tallier.tally(dataFolder)));
        }
    },
    STRESS("stress", "Stress test failed: ") {
        @Override
        public void execute(CommandLine commandLine, Path dataFolder)
                throws IOException, InterruptedException {
            new StressHarness(dataFolder)
                    .run(commandLine.stressRuns(), commandLine.stressThreads());
        }
    },
    GENERATE("generate", "Generate failed: ") {
        @Override
        public void execute(CommandLine commandLine, Path dataFolder) throws IOException {
            new DataGenerator(dataFolder).generate();
        }
    };

    private static final int REPORT_THREADS = 8;

    private final String word;
    private final String failureLabel;

    Command(String word, String failureLabel) {
        this.word = word;
        this.failureLabel = failureLabel;
    }

    /** Returns the command typed as {@code word}; the match is exact, so {@code RUN} is unknown. */
    static Command named(String word) throws UsageException {
        for (Command command : values()) {
            if (command.word.equals(word)) {
                return command;
            }
        }
        throw new UsageException("unknown command \"" + word + "\".", null);
    }

    public String failureLabel() {
        return failureLabel;
    }

    /** Does this command's work on the manifests in {@code dataFolder}. */
    public abstract void execute(CommandLine commandLine, Path dataFolder)
            throws IOException, InterruptedException;
}
