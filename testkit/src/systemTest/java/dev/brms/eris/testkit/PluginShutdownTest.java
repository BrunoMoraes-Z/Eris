// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.Boots.Boot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * A plugin that leaves a non-daemon thread behind (a metrics timer) must not keep the JVM alive
 * after {@code /stop}: Paper exits with {@code System.exit}, so Eris must too. Without the shutdown
 * watchdog the process lingers until {@link Boots#STOP_TIMEOUT} and the harness fails.
 */
class PluginShutdownTest {

    @Test
    void aLingeringPluginThreadDoesNotKeepTheJvmAliveAfterStop() throws Exception {
        Path directory = Boots.prepared("shutdown-lingering", LaunchMode.ERIS, false);
        Path plugins = Files.createDirectories(directory.resolve("plugins"));
        Files.copy(TestEnvironment.lingeringPlugin(), plugins.resolve("lingering.jar"));

        Boot boot = Boots.boot(directory, LaunchMode.ERIS, "lingering", List.of(), List.of());

        assertThat(boot.exitCode()).as("exit code").isZero();
        assertThat(boot.lines())
                .as("the platform says why it ended the JVM")
                .anyMatch(line -> line.contains("Eris is ending the JVM"))
                .anyMatch(line -> line.contains("lingering-fixture-timer"));
    }
}
