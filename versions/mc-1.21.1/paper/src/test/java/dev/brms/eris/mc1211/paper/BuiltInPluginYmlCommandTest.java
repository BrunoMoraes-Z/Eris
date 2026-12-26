// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.CommandHandler;
import java.nio.file.Files;
import java.nio.file.Path;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A {@code plugin.yml} command that is named like a built-in, loaded before the built-ins. */
class BuiltInPluginYmlCommandTest {

    @Test
    void theBuiltInKeepsItsNameBeforeAndAfterThePluginIsDisabled(@TempDir Path root)
            throws Exception {
        Path plugins = Files.createDirectories(root.resolve("plugins"));
        Path jar = PaperBindingEndToEndTest.fixtureJar("labeltaker");
        Files.copy(jar, plugins.resolve(jar.getFileName()));
        FakeBridge bridge = new FakeBridge();
        bridge.serverInfo.pluginsFolder = plugins;
        PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        try {
            FakeBridge.FakePlayer player = bridge.connect("Visitor");
            assertThat(Bukkit.getPluginManager().isPluginEnabled("LabelTaker")).isTrue();

            for (String label : new String[] {"version", "about"}) {
                player.messages.clear();
                bridge.dispatch(player, label);
                assertThat(player.messages)
                        .as(label)
                        .singleElement()
                        .asString()
                        .contains("This server is running");
            }
            for (String label : new String[] {"labeltaker:version", "labelversion"}) {
                player.messages.clear();
                bridge.dispatch(player, label);
                assertThat(player.messages)
                        .as(label)
                        .containsExactly("labeltaker version as " + label);
            }
            player.messages.clear();
            bridge.dispatch(player, "pl");
            assertThat(player.messages).containsExactly("labeltaker pl");

            CommandHandler version = bridge.commands.get("version");
            Bukkit.getPluginManager()
                    .disablePlugin(Bukkit.getPluginManager().getPlugin("LabelTaker"));

            assertThat(bridge.commands.get("version")).isNotNull().isSameAs(version);
            assertThat(bridge.commands)
                    .doesNotContainKeys("labeltaker:version", "labelversion", "pl");
        } finally {
            binding.close();
        }
    }
}
