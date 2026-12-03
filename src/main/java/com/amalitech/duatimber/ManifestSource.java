package com.amalitech.duatimber;

import java.nio.file.Path;

/**
 * Turns one manifest into its tally. Implementations must return the complete tally of the
 * manifest or throw; they never return a partial result.
 */
interface ManifestSource {

    ManifestTally read(Path manifest);
}
