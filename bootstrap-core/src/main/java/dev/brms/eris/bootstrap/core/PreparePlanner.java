// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

/** Computes the {@link PreparePlan} for a release and the observed {@link PrepareState}. */
public final class PreparePlanner {

    private PreparePlanner() {}

    /**
     * Decides what to do:
     *
     * <ul>
     *   <li>no lock, or a lock of another release: install everything;
     *   <li>a lock entry whose file is gone: install again (repair);
     *   <li>a lock entry whose file changed: fail, never repair silently;
     *   <li>otherwise: nothing to do.
     * </ul>
     *
     * @throws ErisException.ChecksumMismatch if a locked file changed
     */
    public static PreparePlan plan(ReleaseManifest release, PrepareState state) {
        Optional<Lock> lock = state.lock();
        if (lock.isEmpty() || !lock.get().release().equals(release.fingerprint())) {
            return install(release, state);
        }
        if (!state.modifiedFiles().isEmpty()) {
            throw new ErisException.ChecksumMismatch(
                    "Locked files changed since they were prepared: "
                            + new TreeSet<>(state.modifiedFiles())
                            + ". Restore them or delete .eris/lock.json and libraries/ to"
                            + " reinstall.");
        }
        if (!state.missingFiles().isEmpty()) {
            return install(release, state);
        }
        return new PreparePlan(release, List.of());
    }

    private static PreparePlan install(ReleaseManifest release, PrepareState state) {
        List<PrepareStep> steps = new ArrayList<>();
        for (PinnedComponent component : release.components()) {
            if (!state.cachedComponents().contains(component.id())) {
                steps.add(new PrepareStep.Download(component));
            }
        }
        for (PinnedComponent component : release.components()) {
            steps.add(new PrepareStep.Place(component));
        }
        steps.add(new PrepareStep.RunInstaller(release.installer(), state.installerInputsCached()));
        steps.add(new PrepareStep.RecordLock(release.trackedRoots()));
        return new PreparePlan(release, steps);
    }
}
