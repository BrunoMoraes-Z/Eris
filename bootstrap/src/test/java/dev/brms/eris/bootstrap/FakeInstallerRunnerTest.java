// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

class FakeInstallerRunnerTest extends InstallerRunnerContract {

    private final FakeInstallerRunner fake = new FakeInstallerRunner();
    private boolean failing;

    @Override
    InstallerRunner runner() {
        // Adapt the fake so the contract's MARKER is produced next to its own tree.
        return new InstallerRunner() {
            @Override
            public void run(
                    Path installerJar,
                    Path serverDirectory,
                    boolean offline,
                    Consumer<String> output) {
                if (failing) {
                    fake.failNextRun();
                }
                fake.run(installerJar, serverDirectory, offline, output);
                try {
                    Files.createDirectories(serverDirectory.resolve("libraries"));
                    Files.writeString(serverDirectory.resolve(MARKER), "ok");
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
        };
    }

    @Override
    Path succeedingInstaller() {
        return tmp.resolve("installer.jar");
    }

    @Override
    Path failingInstaller() {
        failing = true;
        return tmp.resolve("installer.jar");
    }
}
