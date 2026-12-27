// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.chat.ComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.LightningStrike;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The {@code spigot()} members against a fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class SpigotApiTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @Test
    void broadcastReachesEveryOnlinePlayerAndNotTheConsole() {
        FakeBridge.FakePlayer one = bridge.connect("SpigotOne");
        FakeBridge.FakePlayer two = bridge.connect("SpigotTwo");
        one.messages.clear();
        two.messages.clear();
        bridge.console.messages.clear();
        BaseComponent text = new TextComponent("all");
        Bukkit.spigot().broadcast(text);
        Bukkit.getServer().spigot().broadcast(new BaseComponent[] {text, text});
        String single = "json:" + ComponentSerializer.toString(text);
        String both = "json:" + ComponentSerializer.toString(text, text);
        assertThat(one.messages).containsExactly(single, both);
        assertThat(two.messages).containsExactly(single, both);
        assertThat(bridge.console.messages).isEmpty();
    }

    @Test
    void hiddenPlayersAreTheOnlineOnesNotSeen() {
        Player viewer = Bukkit.getPlayer(bridge.connect("SpigotViewer").uuid());
        Player other = Bukkit.getPlayer(bridge.connect("SpigotHidden").uuid());
        assertThat(viewer.spigot().getHiddenPlayers()).isEmpty();
        var plugin = Bukkit.getPluginManager().getPlugin("Hello");
        viewer.hidePlayer(plugin, other);
        var hidden = viewer.spigot().getHiddenPlayers();
        assertThat(hidden).containsExactly(other);
        assertThatThrownBy(hidden::clear).isInstanceOf(UnsupportedOperationException.class);
        viewer.showPlayer(plugin, other);
        assertThat(viewer.spigot().getHiddenPlayers()).isEmpty();
    }

    @Test
    void worldStrikesIgnoreIsSilentAndBoltsAreNeverSilent() {
        World world = Bukkit.getWorlds().get(0);
        Location at = new Location(world, 2, 70, 2);
        for (boolean silent : new boolean[] {true, false}) {
            LightningStrike real = world.spigot().strikeLightning(at, silent);
            LightningStrike effect = world.spigot().strikeLightningEffect(at, silent);
            assertThat(real.isEffect()).isFalse();
            assertThat(effect.isEffect()).isTrue();
            assertThat(real.spigot().isSilent()).isFalse();
            assertThat(effect.spigot().isSilent()).isFalse();
            assertThatThrownBy(() -> real.spigot().sendMessage(new TextComponent("x")))
                    .isInstanceOf(UnsupportedOperationException.class);
        }
    }

    @Test
    void customTimingsHandlerOfTheApiJarRuns() {
        var handler = new org.spigotmc.CustomTimingsHandler("eris");
        handler.startTiming();
        handler.stopTiming();
    }
}
