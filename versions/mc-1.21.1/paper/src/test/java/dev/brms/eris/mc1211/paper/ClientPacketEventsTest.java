// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.destroystokyo.paper.event.server.AsyncTabCompleteEvent;
import dev.brms.eris.bridge.PlayerLocaleChange;
import dev.brms.eris.bridge.PlayerTabComplete;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLocaleChangeEvent;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** The locale and completion events and {@code Server#selectEntities}, over a fake bridge. */
@SuppressWarnings("deprecation") // the legacy getLocale forms, asserted on purpose
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ClientPacketEventsTest {

    private final FakeBridge bridge = new FakeBridge();
    private final FakeBridge.FakePlayer player = new FakeBridge.FakePlayer("Probe");
    private final List<String> seen = new ArrayList<>();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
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
        bridge.online.add(player);
        Plugin plugin = Bukkit.getPluginManager().getPlugin("Hello");
        Listener marker = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerLocaleChangeEvent.class,
                        marker,
                        EventPriority.NORMAL,
                        (listener, raw) -> {
                            PlayerLocaleChangeEvent event = (PlayerLocaleChangeEvent) raw;
                            seen.add(
                                    event.getPlayer().getName()
                                            + " "
                                            + event.getLocale()
                                            + " "
                                            + event.locale()
                                            + " "
                                            + event.getPlayer().getLocale());
                        },
                        plugin);
        Bukkit.getPluginManager()
                .registerEvent(
                        AsyncTabCompleteEvent.class,
                        marker,
                        EventPriority.NORMAL,
                        (listener, raw) -> answer((AsyncTabCompleteEvent) raw),
                        plugin);
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private static void answer(AsyncTabCompleteEvent event) {
        assertThat(event.isAsynchronous()).isTrue();
        assertThat(event.isCommand()).isTrue();
        assertThat(event.getLocation()).isNull();
        switch (event.getBuffer()) {
            case "/answer " -> {
                event.completions(
                        List.of(
                                AsyncTabCompleteEvent.Completion.completion("plain"),
                                AsyncTabCompleteEvent.Completion.completion(
                                        "tipped", Component.text("tip"))));
                event.setHandled(true);
            }
            case "/strings " -> {
                event.setCompletions(List.of("a", "b"));
                event.setHandled(true);
            }
            case "/cancel " -> {
                event.setCompletions(List.of("never"));
                event.setCancelled(true);
            }
            default -> {
                // Left to the game.
            }
        }
    }

    private PlayerTabComplete complete(String line) throws Exception {
        PlayerTabComplete request = new PlayerTabComplete(player, line);
        CompletableFuture.runAsync(() -> bridge.tabComplete.fire(request)).get();
        return request;
    }

    @Test
    void theOutcomeOfTheEventReachesThePlatform() throws Exception {
        PlayerTabComplete answered = complete("/answer ");
        assertThat(answered.handled()).isTrue();
        assertThat(answered.cancelled()).isFalse();
        assertThat(answered.completions())
                .extracting(PlayerTabComplete.Completion::text)
                .containsExactly("plain", "tipped");
        assertThat(answered.completions().get(0).tooltipJson()).isNull();
        assertThat(answered.completions().get(1).tooltipJson()).isEqualTo("\"tip\"");

        assertThat(complete("/strings ").completions())
                .extracting(PlayerTabComplete.Completion::text)
                .containsExactly("a", "b");

        PlayerTabComplete cancelled = complete("/cancel ");
        assertThat(cancelled.cancelled()).isTrue();
        // Paper's isHandled() is also true while the event holds completions.
        assertThat(cancelled.handled()).isTrue();
        assertThat(cancelled.completions()).isEmpty();

        PlayerTabComplete left = complete("/other ");
        assertThat(left.handled()).isFalse();
        assertThat(left.cancelled()).isFalse();
    }

    @Test
    void theLocaleEventCarriesTheNewLanguageWhileThePlayerStillReportsTheOld() {
        player.locale = "en_us";
        seen.clear();
        bridge.localeChange.fire(new PlayerLocaleChange(player, "pt_br"));
        assertThat(seen).containsExactly("Probe pt_br pt_BR en_us");
    }

    @Test
    void selectEntitiesWrapsWhatTheGameFindsAndRefusesNulls() {
        bridge.selected.add(player);
        var found = Bukkit.getServer().selectEntities(Bukkit.getConsoleSender(), "@a");
        assertThat(found).containsExactly(Bukkit.getPlayer(player.uuid()));
        assertThat(bridge.selections).last().satisfies(call -> assertThat(call[1]).isEqualTo("@a"));
        found.clear(); // Paper returns a list the caller owns
        assertThatThrownBy(() -> Bukkit.getServer().selectEntities(null, "@a"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("CommandSender sender cannot be null");
        assertThatThrownBy(() -> Bukkit.getServer().selectEntities(Bukkit.getConsoleSender(), null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("selector cannot be null");
    }
}
