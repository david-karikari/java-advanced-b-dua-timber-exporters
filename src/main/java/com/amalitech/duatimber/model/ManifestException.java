package com.amalitech.duatimber.model;

/** A manifest could not be tallied. The message names the manifest; the cause says why. */
public final class ManifestException extends RuntimeException {

    public ManifestException(String message, Throwable cause) {
        super(message, cause);
    }
}
