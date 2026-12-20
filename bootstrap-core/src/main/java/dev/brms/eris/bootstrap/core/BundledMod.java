// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.net.URI;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A third-party mod jar that the distribution embeds unmodified and that the bootstrap offers to
 * FML next to the Eris platform (ADR-021). It is not a download of the running server and not part
 * of the lock: the build fetched it once, checked it against {@link #sha256()} and packed it.
 *
 * @param modId the mod id the jar declares, for example {@code spark}
 * @param version the pinned mod version, for example {@code 1.10.124}
 * @param mavenGroup group of the synthetic Maven coordinate FML is given
 * @param mavenArtifact artifact of that coordinate
 * @param source where the build downloaded the jar from
 * @param size jar size in bytes
 * @param sha256 hash of the jar bytes
 * @param sourceCommit upstream commit the binary was built from (the corresponding source)
 */
public record BundledMod(
        String modId,
        String version,
        String mavenGroup,
        String mavenArtifact,
        URI source,
        long size,
        Checksum sha256,
        String sourceCommit) {

    private static final Pattern SAFE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]*");

    public BundledMod {
        Objects.requireNonNull(modId, "modId");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(mavenGroup, "mavenGroup");
        Objects.requireNonNull(mavenArtifact, "mavenArtifact");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(sha256, "sha256");
        Objects.requireNonNull(sourceCommit, "sourceCommit");
        if (sha256.algorithm() != Checksum.Algorithm.SHA256) {
            throw new IllegalArgumentException("The bundled mod hash must be SHA-256");
        }
        if (size <= 0) {
            throw new IllegalArgumentException("size must be positive: " + size);
        }
        for (String part : new String[] {modId, version, mavenArtifact}) {
            if (!SAFE.matcher(part).matches()) {
                throw new IllegalArgumentException("Unsafe component in a bundled mod: " + part);
            }
        }
        if (!SAFE.matcher(mavenGroup.replace('.', 'x')).matches()) {
            throw new IllegalArgumentException("Unsafe Maven group: " + mavenGroup);
        }
    }

    /** The coordinate FML takes in {@code --fml.mods}. */
    public String coordinate() {
        return mavenGroup + ":" + mavenArtifact + ":" + version;
    }

    /** Path of the jar relative to a Maven root. */
    public String relativePath() {
        return mavenGroup.replace('.', '/')
                + "/"
                + mavenArtifact
                + "/"
                + version
                + "/"
                + mavenArtifact
                + "-"
                + version
                + ".jar";
    }
}
