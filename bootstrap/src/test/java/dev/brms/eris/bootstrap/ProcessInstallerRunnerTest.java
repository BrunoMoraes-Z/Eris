// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The real runner, driving a fake installer jar in a real child process. */
class ProcessInstallerRunnerTest extends InstallerRunnerContract {

    @Override
    InstallerRunner runner() {
        return new ProcessInstallerRunner();
    }

    @Override
    Path succeedingInstaller() throws IOException {
        return TestJars.fakeInstaller(tmp, 0);
    }

    @Override
    Path failingInstaller() throws IOException {
        return TestJars.fakeInstaller(tmp, 1);
    }

    @Test
    void usesTheInstallServerCommandLineAndAddsOfflineOnRequest() throws IOException {
        Path server = Files.createDirectories(tmp.resolve("server"));
        Path installer = TestJars.fakeInstaller(tmp, 0);
        List<String> lines = new ArrayList<>();

        runner().run(installer, server, true, lines::add);

        assertThat(lines).contains("args=--installServer . --offline");
    }
}
