// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PermissionDefault;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A {@code permissions.yml} loaded after the plugins cannot redefine Bukkit's nodes, as on Paper.
 */
class LatePermissionsFileTest {

    @Test
    void theDeclaredNodeWins(@TempDir Path root) throws Exception {
        Path plugins = Files.createDirectories(root.resolve("plugins"));
        Files.writeString(
                root.resolve("eris.toml"),
                "[permissions]\nload-before-plugins = false\n"
                        + "[permissions.nodes.\"bukkit.command.version\"]\ndefault = \"op\"\n");
        FakeBridge bridge = new FakeBridge();
        bridge.serverInfo.pluginsFolder = plugins;
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();

            assertThat(
                            bridge.permissions()
                                    .node("bukkit.command.version")
                                    .orElseThrow()
                                    .defaultValue())
                    .isEqualTo(PermissionDefault.TRUE);
        }
    }
}
