package com.amalitech.duatimber;

/** The user typed invalid arguments: nothing to debug, so its stack trace is never printed. */
final class UsageException extends Exception {

    UsageException(String message, Throwable cause) {
        super(message, cause);
    }
}
