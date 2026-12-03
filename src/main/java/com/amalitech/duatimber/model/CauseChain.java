package com.amalitech.duatimber.model;

import java.io.PrintStream;

/**
 * Prints why something failed as one line per cause, without stack frames. Every cause's type and
 * message are kept, which is what an operator needs to find the file or line to fix.
 */
public final class CauseChain {

    private CauseChain() {
    }

    /** Prints {@code first} and every cause beneath it, one line each. */
    public static void print(Throwable first, PrintStream out) {
        for (Throwable cause = first; cause != null; cause = cause.getCause()) {
            out.println("  caused by " + cause.getClass().getSimpleName() + ": "
                    + cause.getMessage());
        }
    }
}
