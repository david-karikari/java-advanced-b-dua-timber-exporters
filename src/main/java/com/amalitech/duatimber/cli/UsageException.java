package com.amalitech.duatimber.cli;

/** The user typed invalid arguments: nothing to debug, so its stack trace is never printed. */
public final class UsageException extends Exception {

    UsageException(String message, Throwable cause) {
        super(message, cause);
    }
}
