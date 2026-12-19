// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.net.URI;
import java.util.Objects;

/**
 * A third-party file the release depends on, pinned by URL, size and hash.
 *
 * @param id stable identifier, for example {@code minecraft-server}
 * @param source where to download it from (must be {@code https}, or {@code http} for tests)
 * @param size exact size in bytes
 * @param checksum expected digest of the whole file
 * @param relativePath where it must end up, relative to the server directory, with {@code /}
 */
public record PinnedComponent(
        String id, URI source, long size, Checksum checksum, String relativePath) {

    public PinnedComponent {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(checksum, "checksum");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (size < 0) {
            throw new IllegalArgumentException("size must not be negative: " + size);
        }
        if (source.getHost() == null) {
            throw new IllegalArgumentException("source must be an absolute URL: " + source);
        }
        relativePath = RelativePaths.require("relativePath", relativePath);
    }
}
