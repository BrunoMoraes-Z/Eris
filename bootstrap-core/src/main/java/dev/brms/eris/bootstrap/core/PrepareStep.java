// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.List;
import java.util.Objects;

/** One action of a {@link PreparePlan}. The bootstrap executes steps in order. */
public sealed interface PrepareStep {

    /** Fetches a component into the content-addressed cache and verifies it. */
    record Download(PinnedComponent component) implements PrepareStep {
        public Download {
            Objects.requireNonNull(component, "component");
        }
    }

    /** Copies a cached component to its {@link PinnedComponent#relativePath()}. */
    record Place(PinnedComponent component) implements PrepareStep {
        public Place {
            Objects.requireNonNull(component, "component");
        }
    }

    /**
     * Runs the NeoForge installer in a short-lived child process.
     *
     * @param offline pass {@code --offline}: every input is already local
     */
    record RunInstaller(PinnedComponent installer, boolean offline) implements PrepareStep {
        public RunInstaller {
            Objects.requireNonNull(installer, "installer");
        }
    }

    /** Hashes everything under {@code roots} and writes the lock. */
    record RecordLock(List<String> roots) implements PrepareStep {
        public RecordLock {
            roots = List.copyOf(roots);
        }
    }
}
