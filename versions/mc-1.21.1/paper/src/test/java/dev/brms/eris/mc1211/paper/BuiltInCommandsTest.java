// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PermissionDefault;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@code /version} and {@code /plugins} on a started binding: in the game's dispatcher, usable by a
 * player who is no operator.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BuiltInCommandsTest {

    static final String[] LABELS = {
        "version", "ver", "about", "plugins", "pl",
        "bukkit:version", "bukkit:ver", "bukkit:about", "bukkit:plugins", "bukkit:pl"
    };

    private final FakeBridge bridge = new FakeBridge();
    private final List<String> problems = new CopyOnWriteArrayList<>();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path root) throws Exception {
        Path plugins = Files.createDirectories(root.resolve("plugins"));
        bridge.serverInfo.pluginsFolder = plugins;
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        Bukkit.getServer()
                .getLogger()
                .addHandler(
                        new Handler() {
                            @Override
                            public void publish(LogRecord record) {
                                if (record.getLevel().intValue() >= Level.WARNING.intValue()) {
                                    problems.add(record.getMessage());
                                }
                            }

                            @Override
                            public void flush() {}

                            @Override
                            public void close() {}
                        });
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void forget() {
        problems.clear();
    }

    @Test
    void versionAndPluginsReachTheDispatcherAndReloadDoesNot() {
        assertThat(bridge.commands).containsKeys(LABELS);
        assertThat(bridge.commands)
                .doesNotContainKeys(
                        "reload", "rl", "bukkit:reload", "bukkit:rl", "timings", "bukkit:timings");
    }

    @Test
    void theDefaultsArePapers() {
        assertThat(defaultOf("bukkit.command.help")).isEqualTo(PermissionDefault.TRUE);
        assertThat(defaultOf("bukkit.command.plugins")).isEqualTo(PermissionDefault.TRUE);
        assertThat(defaultOf("bukkit.command.version")).isEqualTo(PermissionDefault.TRUE);
        assertThat(defaultOf("bukkit.command.reload")).isEqualTo(PermissionDefault.OP);
    }

    private PermissionDefault defaultOf(String node) {
        return bridge.permissions().node(node).orElseThrow().defaultValue();
    }

    @Test
    void aPlayerWhoIsNoOperatorSeesAndRunsThem() {
        FakeBridge.FakePlayer player = bridge.connect("Guest");

        for (String label : LABELS) {
            assertThat(bridge.commands.get(label).testPermissionSilent(player))
                    .as(label)
                    .isTrue();
        }
        bridge.dispatch(player, "version");
        assertThat(player.messages)
                .singleElement()
                .asString()
                .contains("This server is running")
                .contains("Eris does not check for new versions.");
        player.messages.clear();
        bridge.dispatch(player, "plugins");
        assertThat(player.messages).singleElement().asString().startsWith("Plugins (");
        assertThat(problems).isEmpty();
    }

    @Test
    void icanhasbukkitWorksForAPlayerWhoIsNoOperator() {
        FakeBridge.FakePlayer player = bridge.connect("Visitor");

        assertThat(bridge.dispatch(player, "icanhasbukkit")).isTrue();

        assertThat(player.messages)
                .singleElement()
                .asString()
                .contains("This server is running");
        assertThat(problems).isEmpty();
    }
}
