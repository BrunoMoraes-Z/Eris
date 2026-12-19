// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import java.net.URI;
import java.nio.file.Path;

/**
 * Port: fetches one URL into a file. Knows nothing about hashes or caching; callers verify. The
 * real implementation uses {@code HttpClient}; tests use an in-memory fake. Both pass the same
 * contract suite.
 */
public interface ArtifactDownloader {

    /**
     * Writes the bytes served at {@code source} to {@code target}, replacing it. On failure no
     * partial file is left at {@code target}.
     *
     * @param maxBytes the most bytes to accept; a longer body aborts the download early (the caller
     *     passes the pinned size, so a wrong or hostile server cannot fill the disk)
     * @throws dev.brms.eris.bootstrap.core.ErisException.NetworkFailure if the source cannot be
     *     read completely (unreachable, non-success status, interrupted, longer than {@code
     *     maxBytes})
     */
    void download(URI source, Path target, long maxBytes);
}
