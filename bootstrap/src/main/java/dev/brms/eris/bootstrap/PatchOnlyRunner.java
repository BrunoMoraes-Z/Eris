// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Port: runs a Paperclip launcher in patch-only mode ({@code -Dpaperclip.patchonly=true}), which
 * builds {@code versions/<v>/paper-<v>.jar} under the working directory and then exits (ADR-017
 * Amendment E). The real implementation is a short-lived child process because Paperclip calls
 * {@code System.exit} (ADR-002).
 */
interface PatchOnlyRunner {

    /**
     * Runs the launcher with {@code workDir} as its working directory and its output in {@code
     * log}.
     *
     * @throws IOException when it cannot be started, exits non-zero or does not finish in time; the
     *     message carries the tail of the log
     */
    void run(Path launcherJar, Path workDir, Path log) throws IOException;
}
