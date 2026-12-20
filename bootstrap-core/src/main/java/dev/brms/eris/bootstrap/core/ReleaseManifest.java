// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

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
 * @param spark the bundled spark profiler (ADR-021), embedded in the jar; deliberately not part of
 *     {@link #components()} or {@link #fingerprint()}: it is not downloaded at run time and
 *     changing it must not invalidate an installed runtime
 * @param paperMappings the file inside a pinned Paper jar that the Spigot plugin remapper reads
 *     (ADR-017); like {@code spark} it is deliberately not part of {@link #components()} or {@link
 *     #fingerprint()}: {@code prepare} never downloads it (it is fetched on first need) and
 *     changing it must not invalidate an installed runtime
 */
public record ReleaseManifest(
        String minecraft,
        String neoForge,
        int javaMajor,
        PinnedComponent serverJar,
        PinnedComponent installer,
        List<String> trackedRoots,
        Optional<BundledMod> spark,
        Optional<PinnedEntry> paperMappings) {

    /** A release without Paper mappings. */
    public ReleaseManifest(
            String minecraft,
            String neoForge,
            int javaMajor,
            PinnedComponent serverJar,
            PinnedComponent installer,
            List<String> trackedRoots,
            Optional<BundledMod> spark) {
        this(
                minecraft,
                neoForge,
                javaMajor,
                serverJar,
                installer,
                trackedRoots,
                spark,
                Optional.empty());
    }

    /** A release without a bundled mod. */
    public ReleaseManifest(
            String minecraft,
            String neoForge,
            int javaMajor,
            PinnedComponent serverJar,
            PinnedComponent installer,
            List<String> trackedRoots) {
        this(
                minecraft,
                neoForge,
                javaMajor,
                serverJar,
                installer,
                trackedRoots,
                Optional.empty(),
                Optional.empty());
    }

    public ReleaseManifest {
        Objects.requireNonNull(minecraft, "minecraft");
        Objects.requireNonNull(neoForge, "neoForge");
        Objects.requireNonNull(serverJar, "serverJar");
        Objects.requireNonNull(installer, "installer");
        Objects.requireNonNull(spark, "spark");
        Objects.requireNonNull(paperMappings, "paperMappings");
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
