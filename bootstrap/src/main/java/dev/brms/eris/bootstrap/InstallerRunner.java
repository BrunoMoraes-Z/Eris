// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import java.nio.file.Path;
import java.util.function.Consumer;

/**
 * Port: runs the NeoForge installer for a server directory. The real implementation uses a
 * short-lived child process because the installer calls {@code System.exit} on failure (ADR-002).
 */
public interface InstallerRunner {

    /**
     * Installs NeoForge into {@code serverDirectory}.
     *
     * @param installerJar the installer jar
     * @param serverDirectory where to install (the working directory of the installer)
     * @param offline pass {@code --offline}
     * @param output receives each line the installer prints
     * @throws dev.brms.eris.bootstrap.core.ErisException.InstallerFailed if the installer does not
     *     finish successfully
     */
    void run(Path installerJar, Path serverDirectory, boolean offline, Consumer<String> output);
}
