// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.Optional;
import java.util.Set;

/**
 * What the bootstrap observed on disk, as input to {@link PreparePlanner}. All paths are the lock's
 * server-directory-relative paths.
 *
 * @param lock the parsed lock, if {@code .eris/lock.json} exists
 * @param missingFiles lock entries whose file no longer exists
 * @param modifiedFiles lock entries whose file exists but does not match the lock
 * @param cachedComponents ids of components already in the cache with the pinned size
 * @param installerInputsCached every input of the installer is local, so {@code --offline} is safe
 */
public record PrepareState(
        Optional<Lock> lock,
        Set<String> missingFiles,
        Set<String> modifiedFiles,
        Set<String> cachedComponents,
        boolean installerInputsCached) {

    public PrepareState {
        missingFiles = Set.copyOf(missingFiles);
        modifiedFiles = Set.copyOf(modifiedFiles);
        cachedComponents = Set.copyOf(cachedComponents);
    }

    /** The state of a server directory that was never prepared. */
    public static PrepareState fresh() {
        return new PrepareState(Optional.empty(), Set.of(), Set.of(), Set.of(), false);
    }
}
