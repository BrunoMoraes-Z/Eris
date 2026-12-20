// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.Objects;
import java.util.Optional;

/**
 * One file inside a pinned archive: the archive is downloaded and verified as a whole, then the
 * entry is extracted and verified on its own (ADR-017).
 *
 * @param archive the pinned archive (URL, size, hash, where it is placed while it is read)
 * @param entry the zip entry name, with {@code /}, validated like a server-relative path
 * @param entryChecksum expected digest of the extracted entry
 * @param launcher optional second source (ADR-017 Amendment E, revision 1): the Paperclip launcher
 *     used when the archive cannot be obtained; the same entry is then produced by running it
 */
public record PinnedEntry(
        PinnedComponent archive,
        String entry,
        Checksum entryChecksum,
        Optional<PinnedComponent> launcher) {

    public PinnedEntry(PinnedComponent archive, String entry, Checksum entryChecksum) {
        this(archive, entry, entryChecksum, Optional.empty());
    }

    public PinnedEntry {
        Objects.requireNonNull(archive, "archive");
        Objects.requireNonNull(launcher, "launcher");
        Objects.requireNonNull(entryChecksum, "entryChecksum");
        entry = RelativePaths.require("entry", entry);
    }
}
