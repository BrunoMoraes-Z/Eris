// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.PluginState;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Commands register when a plugin loads (as Bukkit does), so a plugin that fails afterwards must
 * give them back: no command of a failed plugin stays live with a closed class loader.
 */
class GhostCommandsTest {

    @Test
    void aPluginThatFailsInOnLoadOrOnItsDependencyLeavesNoCommand(@TempDir Path tmp)
            throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        for (String fixture : List.of("hello", "failing", "ghostload", "ghostdep")) {
            Files.copy(
                    PaperBindingEndToEndTest.fixtureJar(fixture),
                    plugins.resolve(fixture + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();

            assertThat(
                            binding.runtime().plugins().stream()
                                    .filter(p -> p.name().equals("GhostLoad"))
                                    .findFirst()
                                    .orElseThrow()
                                    .state())
                    .isEqualTo(PluginState.FAILED);
            assertThat(
                            binding.runtime().plugins().stream()
                                    .filter(p -> p.name().equals("GhostDep"))
                                    .findFirst()
                                    .orElseThrow()
                                    .state())
                    .isEqualTo(PluginState.FAILED);
            assertThat(bridge.commands).doesNotContainKeys("ghostload", "ghostdep");
            assertThat(Bukkit.getCommandMap().getCommand("ghostload")).isNull();
            assertThat(Bukkit.getCommandMap().getCommand("ghostdep")).isNull();
            assertThat(bridge.commands).containsKey("hello");
        }
    }
}
