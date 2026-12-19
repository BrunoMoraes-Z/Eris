// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bootstrap.core.ErisException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Behaviour every {@link InstallerRunner} must have; run against the fake and the real one. */
abstract class InstallerRunnerContract {

    /** Marker file the successful installer writes into the server directory. */
    static final String MARKER = "libraries/installed.marker";

    @TempDir Path tmp;

    abstract InstallerRunner runner();

    /** An installer jar that installs successfully (writes {@link #MARKER}, prints a line). */
    abstract Path succeedingInstaller() throws IOException;

    /** An installer jar that fails the way the real one does. */
    abstract Path failingInstaller() throws IOException;

    @Test
    void successfulInstallProducesFilesAndReportsOutput() throws IOException {
        Path server = Files.createDirectories(tmp.resolve("server"));
        List<String> lines = new ArrayList<>();

        runner().run(succeedingInstaller(), server, false, lines::add);

        assertThat(server.resolve(MARKER)).exists();
        assertThat(lines).isNotEmpty();
    }

    @Test
    void failedInstallIsReportedWithItsOwnExitCode() throws IOException {
        Path server = Files.createDirectories(tmp.resolve("server"));
        Path installer = failingInstaller();

        assertThatThrownBy(() -> runner().run(installer, server, false, line -> {}))
                .isInstanceOf(ErisException.InstallerFailed.class)
                .extracting(e -> ((ErisException) e).exitCode())
                .isEqualTo(30);
    }
}
