// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntityUnleash;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerCommand;
import dev.brms.eris.bridge.SignOpen;
import io.papermc.paper.event.player.PlayerOpenSignEvent;
import io.papermc.paper.event.player.PlayerSignCommandPreprocessEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityUnleashEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerSignOpenEvent;
import org.bukkit.event.player.PlayerUnleashEntityEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The sign and leash events of ADR-071 track B1 over a fake bridge. */
@SuppressWarnings("removal") // PlayerSignOpenEvent
class SignLeashEventsTest {

    private final FakeBridge bridge = new FakeBridge();
    private FakeBridge.FakePlayer player;

    private <E extends Event> void listen(Class<E> type, Consumer<E> handler) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (ignored, event) -> {
                            if (type.isInstance(event)) {
                                handler.accept(type.cast(event));
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
    }

    @Test
    void signsAndLeashesFireAsOnPaper(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            player = bridge.connect("Signer");
            var overworld = bridge.worlds.world("minecraft:overworld");
            overworld.setBlockState(9, 64, 9, "minecraft:oak_sign", false);
            var at = new BlockRef(overworld.key(), new BlockCoord(9, 64, 9));
            var hooks = bridge.blocks.adr071;
            assertThat(hooks.blockSignOpen.hasSubscribers()).isFalse();
            assertThat(hooks.entityUnleash.hasSubscribers()).isFalse();

            List<String> seen = new ArrayList<>();
            listen(
                    PlayerOpenSignEvent.class,
                    event -> {
                        seen.add("paper " + event.getCause() + " " + event.getSide());
                        event.setCancelled(event.getCause() == PlayerOpenSignEvent.Cause.PLACE);
                    });
            listen(
                    PlayerSignOpenEvent.class,
                    event -> {
                        seen.add("bukkit " + event.getCause());
                        event.setCancelled(true);
                    });

            SignOpen placed = new SignOpen(player, at, false, SignOpen.Cause.PLACE);
            hooks.blockSignOpen.fire(placed);
            SignOpen clicked = new SignOpen(player, at, true, SignOpen.Cause.INTERACT);
            hooks.blockSignOpen.fire(clicked);
            assertThat(placed.cancelled()).isTrue();
            assertThat(clicked.cancelled()).isTrue();
            // A refusal of Paper's event keeps Bukkit's from firing.
            assertThat(seen)
                    .containsExactly("paper PLACE BACK", "paper INTERACT FRONT", "bukkit INTERACT");

            // A listener of the parent event hears a sign's command; the subclass says which sign.
            listen(
                    PlayerCommandPreprocessEvent.class,
                    event -> {
                        seen.add(event.getClass().getSimpleName() + " " + event.getMessage());
                        event.setMessage("/say edited");
                    });
            listen(
                    PlayerSignCommandPreprocessEvent.class,
                    event -> seen.add("side " + event.getSide()));
            seen.clear();
            PlayerCommand command = new PlayerCommand(player, "/list", at, false);
            bridge.command.fire(command);
            assertThat(command.message()).isEqualTo("/say edited");
            assertThat(seen).containsExactly("PlayerSignCommandPreprocessEvent /list", "side BACK");

            // Without a sign at the block the command is still asked about.
            seen.clear();
            var bare = new BlockRef(overworld.key(), new BlockCoord(30, 64, 30));
            PlayerCommand orphan = new PlayerCommand(player, "/list", bare, true);
            bridge.command.fire(orphan);
            assertThat(orphan.message()).isEqualTo("/say edited");
            assertThat(seen).containsExactly("PlayerCommandPreprocessEvent /list");

            // One list: a player's unleash reaches the parent's listeners.
            listen(
                    EntityUnleashEvent.class,
                    event -> {
                        seen.add(event.getClass().getSimpleName() + " " + event.getReason());
                        event.setDropLeash(false);
                        event.setCancelled(true);
                    });
            listen(PlayerUnleashEntityEvent.class, event -> seen.add("hand " + event.getHand()));
            seen.clear();
            var cow =
                    new FakeWorlds.FakeLiving(
                            bridge,
                            "minecraft:cow",
                            new LocationRecord(overworld.key(), 1, 65, 1, 0, 0));
            EntityUnleash byPlayer =
                    new EntityUnleash(
                            cow,
                            EntityUnleash.Reason.PLAYER_UNLEASH,
                            Optional.of(player),
                            true,
                            true);
            hooks.entityUnleash.fire(byPlayer);
            assertThat(byPlayer.cancelled()).isTrue();
            assertThat(byPlayer.dropLeash()).isFalse();
            EntityUnleash gone =
                    new EntityUnleash(
                            cow, EntityUnleash.Reason.HOLDER_GONE, Optional.empty(), false, true);
            hooks.entityUnleash.fire(gone);
            assertThat(gone.cancelled()).isFalse();
            assertThat(seen)
                    .containsExactly(
                            "PlayerUnleashEntityEvent PLAYER_UNLEASH",
                            "hand OFF_HAND",
                            "EntityUnleashEvent HOLDER_GONE");
        }
    }
}
