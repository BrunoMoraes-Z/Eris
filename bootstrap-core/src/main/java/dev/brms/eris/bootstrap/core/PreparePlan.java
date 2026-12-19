// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.List;
import java.util.Objects;

/**
 * The ordered steps that bring a server directory to the state a release pins.
 *
 * @param release the release being prepared
 * @param steps what to do; empty when the runtime is already prepared
 */
public record PreparePlan(ReleaseManifest release, List<PrepareStep> steps) {

    public PreparePlan {
        Objects.requireNonNull(release, "release");
        steps = List.copyOf(steps);
    }

    /** True when nothing needs to be done. */
    public boolean upToDate() {
        return steps.isEmpty();
    }
}
