// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.Checksum;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * The Eris platform mod jar packed into the distribution jar, with the SHA-256 the build computed
 * for it.
 *
 * @param version the platform version; part of its Maven coordinate and file name
 * @param sha256 hash of the jar bytes, recorded at build time
 * @param content opens a fresh stream over the jar bytes
 */
public record EmbeddedPlatform(String version, Checksum sha256, Content content) {

    /** Class path resource of the jar. */
    public static final String JAR_RESOURCE = "eris-platform.jar";

    /** Class path resource with {@code version} and {@code sha256}. */
    public static final String PROPERTIES_RESOURCE = "eris-platform.properties";

    /** Maven group and artifact of the platform; FML finds it as {@code group:artifact:version}. */
    public static final String GROUP = "dev.brms.eris";

    public static final String ARTIFACT = "eris-platform";

    private static final Pattern SAFE_VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._+-]*");

    /** Source of the jar bytes. */
    @FunctionalInterface
    public interface Content {
        InputStream open() throws IOException;
    }

    public EmbeddedPlatform {
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(sha256, "sha256");
        Objects.requireNonNull(content, "content");
        if (!SAFE_VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("Invalid platform version: '" + version + "'");
        }
        if (sha256.algorithm() != Checksum.Algorithm.SHA256) {
            throw new IllegalArgumentException("The platform hash must be SHA-256");
        }
    }

    /** The coordinate FML takes in {@code --fml.mods}. */
    public String coordinate() {
        return GROUP + ":" + ARTIFACT + ":" + version;
    }

    /** Path of the jar relative to the Maven root. */
    String relativePath() {
        return GROUP.replace('.', '/')
                + "/"
                + ARTIFACT
                + "/"
                + version
                + "/"
                + ARTIFACT
                + "-"
                + version
                + ".jar";
    }
}
