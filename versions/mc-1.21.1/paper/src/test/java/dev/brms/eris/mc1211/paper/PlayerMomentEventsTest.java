// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.event.player.PlayerSetSpawnEvent;
import com.destroystokyo.paper.event.player.PlayerStartSpectatingEntityEvent;
import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import dev.brms.eris.bridge.BedFail;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerAttack;
import dev.brms.eris.bridge.SpawnPointSet;
import dev.brms.eris.bridge.Spectate;
import io.papermc.paper.event.player.PlayerBedFailEnterEvent;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerSpawnChangeEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The player state events of ADR-071 track B5 over a fake bridge. */
@SuppressWarnings({"deprecation", "removal"}) // PlayerSpawnChangeEvent
class PlayerMomentEventsTest {

    private final FakeBridge bridge = new FakeBridge();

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
    void momentsAreTranslatedAsOnPaper(@TempDir Path tmp) throws Exception {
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
            var player = bridge.connect("Mover");
            var overworld = bridge.worlds.world("minecraft:overworld");
            var at = new LocationRecord(overworld.key(), 3, 64, 3, 0, 0);
            var pig = new FakeWorlds.FakeEntity(bridge, "minecraft:pig", at);
            var hooks = bridge.blocks.adr071;
            assertThat(hooks.playerSpawnPoint.hasSubscribers()).isFalse();
            assertThat(hooks.playerDeepSleep.hasSubscribers()).isFalse();

            List<String> seen = new ArrayList<>();
            listen(
                    PlayerSpawnChangeEvent.class,
                    event -> {
                        seen.add("bukkit " + event.getCause() + " " + event.isForced());
                        event.setForced(true);
                        event.setCancelled(true);
                    });
            listen(
                    PlayerSetSpawnEvent.class,
                    event -> {
                        seen.add(
                                "paper "
                                        + event.getCause()
                                        + " "
                                        + event.isForced()
                                        + " "
                                        + event.isCancelled());
                        // Paper's event decides, also over Bukkit's cancel.
                        event.setCancelled(false);
                    });
            SpawnPointSet set =
                    new SpawnPointSet(
                            player,
                            SpawnPointSet.Cause.PLAYER_RESPAWN,
                            Optional.of(at),
                            false,
                            false,
                            Optional.empty());
            hooks.playerSpawnPoint.fire(set);
            assertThat(seen)
                    .containsExactly("bukkit RESET false", "paper PLAYER_RESPAWN true true");
            assertThat(set.cancelled()).isFalse();
            assertThat(set.forced()).isTrue();
            assertThat(set.location()).contains(at);

            // A place the game would not attack starts cancelled and stays so.
            listen(PrePlayerAttackEntityEvent.class, event -> event.setCancelled(false));
            PlayerAttack attack = new PlayerAttack(player, pig, false);
            hooks.playerAttack.fire(attack);
            assertThat(attack.cancelled()).isTrue();

            // Nothing watched: the current target is the player; watching oneself is the stop.
            seen.clear();
            listen(
                    PlayerStartSpectatingEntityEvent.class,
                    event -> {
                        seen.add(
                                "start "
                                        + (event.getCurrentSpectatorTarget() == event.getPlayer()));
                        event.setCancelled(true);
                    });
            listen(PlayerStopSpectatingEntityEvent.class, event -> seen.add("stop"));
            Spectate start = new Spectate(player, Optional.empty(), Optional.of(pig));
            hooks.playerSpectate.fire(start);
            Spectate stop = new Spectate(player, Optional.of(pig), Optional.empty());
            hooks.playerSpectate.fire(stop);
            assertThat(seen).containsExactly("start true", "stop");
            assertThat(start.cancelled()).isTrue();
            assertThat(stop.cancelled()).isFalse();

            listen(
                    PlayerBedFailEnterEvent.class,
                    event -> {
                        event.setWillExplode(true);
                        event.setMessage(Component.text("no"));
                    });
            BedFail fail =
                    new BedFail(
                            player,
                            BedFail.Reason.NOT_SAFE,
                            new BlockRef(overworld.key(), new BlockCoord(3, 63, 3)),
                            false,
                            Optional.empty());
            hooks.playerBedFail.fire(fail);
            assertThat(fail.explode()).isTrue();
            assertThat(fail.messageJson()).contains("\"no\"");
        }
    }
}
