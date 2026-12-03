package com.amalitech.duatimber.tally;

import com.amalitech.duatimber.model.ManifestTally;
import java.nio.file.Path;

/**
 * Turns one manifest into its tally. Implementations must return the complete tally of the
 * manifest or throw; they never return a partial result.
 */
public interface ManifestSource {

    ManifestTally read(Path manifest);
}
