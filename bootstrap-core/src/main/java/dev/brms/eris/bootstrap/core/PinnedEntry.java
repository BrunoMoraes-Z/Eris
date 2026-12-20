// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.Objects;

/**
 * One file inside a pinned archive: the archive is downloaded and verified as a whole, then the
 * entry is extracted and verified on its own (ADR-017).
 *
 * @param archive the pinned archive (URL, size, hash, where it is placed while it is read)
 * @param entry the zip entry name, with {@code /}, validated like a server-relative path
 * @param entryChecksum expected digest of the extracted entry
 */
public record PinnedEntry(PinnedComponent archive, String entry, Checksum entryChecksum) {

    public PinnedEntry {
        Objects.requireNonNull(archive, "archive");
        Objects.requireNonNull(entryChecksum, "entryChecksum");
        entry = RelativePaths.require("entry", entry);
    }
}
