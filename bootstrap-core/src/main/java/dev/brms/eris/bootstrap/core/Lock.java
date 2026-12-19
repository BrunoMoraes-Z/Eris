// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The prepared state recorded in {@code .eris/lock.json}: which release was installed and the
 * SHA-256 of every file the installer produced (trust on first use, ARCHITECTURE section 7.2).
 *
 * @param release {@link ReleaseManifest#fingerprint()} of the release that was installed
 * @param preparedAt when the install finished
 * @param files the tracked files, sorted by path
 */
public record Lock(String release, Instant preparedAt, List<LockedFile> files) {

    /** Version of the lock file format. */
    public static final int SCHEMA = 1;

    public Lock {
        Objects.requireNonNull(release, "release");
        Objects.requireNonNull(preparedAt, "preparedAt");
        files = List.copyOf(files);
    }

    /**
     * One tracked file.
     *
     * @param path server-directory-relative path with {@code /}
     * @param size size in bytes when recorded
     * @param modifiedMillis last-modified time in epoch milliseconds when recorded
     * @param sha256 digest of the content when recorded
     */
    public record LockedFile(String path, long size, long modifiedMillis, Checksum sha256) {
        public LockedFile {
            path = RelativePaths.require("path", path);
            Objects.requireNonNull(sha256, "sha256");
            if (sha256.algorithm() != Checksum.Algorithm.SHA256) {
                throw new IllegalArgumentException("Lock entries use SHA-256: " + sha256);
            }
        }
    }
}
