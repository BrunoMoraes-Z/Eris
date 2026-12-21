// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerQuit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-034 part B: the join and quit lines travel as JSON from the hook to the event and back. The
 * default is the platform's own line, a plugin's change is handed back, and nothing a plugin did not
 * change is rewritten.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JoinQuitMessageTest {

    private static final String PLATFORM_JOIN =
            "{\"translate\":\"multiplayer.player.joined.renamed\",\"color\":\"yellow\","
                    + "\"with\":[\"Alice\",\"Old\"]}";
    private static final String PLATFORM_QUIT =
            "{\"translate\":\"multiplayer.player.left\",\"color\":\"yellow\",\"with\":[\"Alice\"]}";

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private FakeBridge.FakePlayer player;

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
        player = new FakeBridge.FakePlayer("Alice");
        player.game = bridge;
        bridge.online.add(player);
        install();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    // The plugin manager has no per-test unregister: one delegate per event, swapped by each test.
    private Consumer<PlayerJoinEvent> onJoin = e -> {};
    private Consumer<PlayerQuitEvent> onQuit = e -> {};

    @AfterEach
    void reset() {
        onJoin = e -> {};
        onQuit = e -> {};
    }

    @SuppressWarnings("unchecked")
    private <E extends Event> void listen(Class<E> type, Consumer<E> action) {
        if (type == PlayerJoinEvent.class) {
            onJoin = (Consumer<PlayerJoinEvent>) action;
        } else {
            onQuit = (Consumer<PlayerQuitEvent>) action;
        }
    }

    private void install() {
        var plugin = Bukkit.getPluginManager().getPlugin("Hello");
        Listener marker = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerJoinEvent.class,
                        marker,
                        EventPriority.NORMAL,
                        (l, e) -> onJoin.accept((PlayerJoinEvent) e),
                        plugin);
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerQuitEvent.class,
                        marker,
                        EventPriority.NORMAL,
                        (l, e) -> onQuit.accept((PlayerQuitEvent) e),
                        plugin);
    }

    private PlayerJoin join() {
        PlayerJoin join = new PlayerJoin(player, PLATFORM_JOIN);
        bridge.join.fire(join);
        return join;
    }

    private PlayerQuit quit() {
        PlayerQuit quit = new PlayerQuit(player, PLATFORM_QUIT);
        bridge.quit.fire(quit);
        return quit;
    }

    @Test
    void theDefaultIsThePlatformLineAndIsLeftUntouched() {
        Component[] seen = new Component[2];
        listen(PlayerJoinEvent.class, e -> seen[0] = e.joinMessage());
        listen(PlayerQuitEvent.class, e -> seen[1] = e.quitMessage());

        assertThat(join().joinMessageJson()).isEqualTo(PLATFORM_JOIN);
        assertThat(quit().quitMessageJson()).isEqualTo(PLATFORM_QUIT);

        assertThat(seen[0]).isEqualTo(GsonComponentSerializer.gson().deserialize(PLATFORM_JOIN));
        assertThat(seen[1]).isEqualTo(GsonComponentSerializer.gson().deserialize(PLATFORM_QUIT));
    }

    @Test
    void aCustomMessageIsWrittenBack() {
        Component custom = Component.text("welcome Alice", NamedTextColor.GREEN);
        listen(PlayerJoinEvent.class, e -> e.joinMessage(custom));
        listen(PlayerQuitEvent.class, e -> e.quitMessage(custom));

        assertThat(GsonComponentSerializer.gson().deserialize(join().joinMessageJson()))
                .isEqualTo(custom);
        assertThat(GsonComponentSerializer.gson().deserialize(quit().quitMessageJson()))
                .isEqualTo(custom);
    }

    @Test
    void nullMeansNoMessage() {
        listen(PlayerJoinEvent.class, e -> e.joinMessage(null));
        listen(PlayerQuitEvent.class, e -> e.quitMessage(null));

        assertThat(join().joinMessageJson()).isNull();
        assertThat(quit().quitMessageJson()).isNull();
    }

    @Test
    @SuppressWarnings("deprecation")
    void anEmptyLegacyStringMeansNoMessageToo() {
        // Paper sends nothing for null and for Component.empty(), which is what "" deserializes to.
        listen(PlayerJoinEvent.class, e -> e.setJoinMessage(""));
        listen(PlayerQuitEvent.class, e -> e.setQuitMessage(""));

        assertThat(join().joinMessageJson()).isNull();
        assertThat(quit().quitMessageJson()).isNull();
    }

    @Test
    @SuppressWarnings("deprecation")
    void theLegacyStringSetterAndGetterWork() {
        String[] legacyDefault = new String[1];
        listen(
                PlayerJoinEvent.class,
                e -> {
                    legacyDefault[0] = e.getJoinMessage();
                    e.setJoinMessage("\u00a7ahello \u00a7lAlice");
                });
        listen(PlayerQuitEvent.class, e -> e.setQuitMessage(null));

        PlayerJoin join = join();
        assertThat(legacyDefault[0]).isNotBlank();
        assertThat(GsonComponentSerializer.gson().deserialize(join.joinMessageJson()))
                .isEqualTo(
                        net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                                .legacySection()
                                .deserialize("\u00a7ahello \u00a7lAlice"));
        assertThat(quit().quitMessageJson()).isNull();
    }

    @Test
    void aBridgeWithoutADefaultGetsPapersTranslatable() {
        Component[] seen = new Component[1];
        listen(PlayerJoinEvent.class, e -> seen[0] = e.joinMessage());

        PlayerJoin join = new PlayerJoin(player);
        bridge.join.fire(join);

        assertThat(seen[0])
                .isEqualTo(
                        Component.translatable(
                                        "multiplayer.player.joined", Component.text("Alice"))
                                .color(NamedTextColor.YELLOW));
        assertThat(join.joinMessageJson()).isNull();
    }
}
