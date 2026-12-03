package com.amalitech.duatimber;

/** A manifest could not be tallied. The message names the manifest; the cause says why. */
final class ManifestException extends RuntimeException {

    ManifestException(String message, Throwable cause) {
        super(message, cause);
    }
}
