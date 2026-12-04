package com.amalitech.duatimber.cli;

/**
 * The parsed command line: which command to run and, for {@code stress}, how many runs on how many
 * threads. Parsing happens before any work starts, so invalid arguments never run anything.
 *
 * @param command the command to run; {@code run} when none is given
 * @param stressRuns how many times {@code stress} tallies the data
 * @param stressThreads how many threads each stress run uses
 */
public record CommandLine(Command command, int stressRuns, int stressThreads) {

    private static final Argument STRESS_RUNS = new Argument(1, "runs", 200);
    private static final Argument STRESS_THREADS = new Argument(2, "threads", 16);

    /**
     * Parses the program's arguments. Only {@code stress} reads the numbers after the command;
     * the other commands ignore any further arguments, as the original program did.
     */
    public static CommandLine parse(String[] args) throws UsageException {
        Command command = args.length > 0 ? Command.named(args[0]) : Command.RUN;
        if (command != Command.STRESS) {
            return new CommandLine(command, STRESS_RUNS.defaultValue(),
                    STRESS_THREADS.defaultValue());
        }
        return new CommandLine(command, STRESS_RUNS.readFrom(args), STRESS_THREADS.readFrom(args));
    }

    /** A numeric argument: its position, its name in messages, and its default when absent. */
    private record Argument(int index, String name, int defaultValue) {

        int readFrom(String[] args) throws UsageException {
            if (args.length <= index) {
                return defaultValue;
            }
            String text = args[index];
            int value;
            try {
                value = Integer.parseInt(text);
            } catch (NumberFormatException notANumber) {
                throw new UsageException(mustBePositive(text), notANumber);
            }
            if (value < 1) {
                throw new UsageException(mustBePositive(text), null);
            }
            return value;
        }

        private String mustBePositive(String text) {
            return name + " must be a whole number of at least 1, but was \"" + text + "\".";
        }
    }
}
