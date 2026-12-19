// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.List;
import java.util.Objects;

/**
 * What one Eris release pins: the game version, the loader version, the Java it needs and every
 * third-party component with its hash.
 *
 * @param minecraft Minecraft version, for example {@code 1.21.1}
 * @param neoForge exact NeoForge version, for example {@code 21.1.268}
 * @param javaMajor minimum Java feature release
 * @param serverJar Mojang's server jar; the installer expects it at its {@code relativePath}
 * @param installer the NeoForge installer
 * @param trackedRoots server-directory-relative files or directories whose content the installer
 *     produces and the lock covers (for example {@code libraries})
 */
public record ReleaseManifest(
        String minecraft,
        String neoForge,
        int javaMajor,
        PinnedComponent serverJar,
        PinnedComponent installer,
        List<String> trackedRoots) {

    public ReleaseManifest {
        Objects.requireNonNull(minecraft, "minecraft");
        Objects.requireNonNull(neoForge, "neoForge");
        Objects.requireNonNull(serverJar, "serverJar");
        Objects.requireNonNull(installer, "installer");
        if (javaMajor < 8) {
            throw new IllegalArgumentException("javaMajor is implausible: " + javaMajor);
        }
        trackedRoots = List.copyOf(trackedRoots);
        if (trackedRoots.isEmpty()) {
            throw new IllegalArgumentException("trackedRoots must not be empty");
        }
        trackedRoots.forEach(root -> RelativePaths.require("trackedRoots entry", root));
    }

    /** Every component the release downloads, in download order. */
    public List<PinnedComponent> components() {
        return List.of(serverJar, installer);
    }

    /**
     * A string that changes whenever anything this release pins changes. The lock stores it, so a
     * different release is recognised without comparing files.
     */
    public String fingerprint() {
        StringBuilder out = new StringBuilder();
        out.append(minecraft).append('|').append(neoForge).append('|').append(javaMajor);
        for (PinnedComponent component : components()) {
            out.append('|')
                    .append(component.id())
                    .append('=')
                    .append(component.checksum().hex())
                    .append('@')
                    .append(component.relativePath());
        }
        return out.toString();
    }
}
