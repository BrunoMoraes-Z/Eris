// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerTrack;
import dev.brms.eris.bridge.SpawnSource;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.SpawnerSpawnEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-071 track A3: the spawn reason, the order with the spawner event and the tracking cancel. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SpawnEventsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private final List<String> seen = new ArrayList<>();
    private volatile boolean cancelSpawner;
    private volatile boolean cancelTrack;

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
        listen(
                SpawnerSpawnEvent.class,
                event -> {
                    seen.add("spawner");
                    ((SpawnerSpawnEvent) event).setCancelled(cancelSpawner);
                });
        listen(
                CreatureSpawnEvent.class,
                event -> {
                    if (event instanceof CreatureSpawnEvent spawn) {
                        seen.add("creature " + spawn.getSpawnReason());
                    }
                });
        listen(
                PlayerTrackEntityEvent.class,
                event -> ((PlayerTrackEntityEvent) event).setCancelled(cancelTrack));
    }

    private void listen(Class<? extends Event> type, java.util.function.Consumer<Event> action) {
        Bukkit.getPluginManager()
                .registerEvent(
                        type,
                        new Listener() {},
                        EventPriority.NORMAL,
                        (listener, event) -> {
                            if (type.isInstance(event)) {
                                action.accept(event);
                            }
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
        binding.reconcileHooks();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void clear() {
        seen.clear();
        cancelSpawner = false;
        cancelTrack = false;
    }

    private FakeWorlds.FakeLiving pig() {
        return new FakeWorlds.FakeLiving(
                bridge, "minecraft:pig", new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0));
    }

    private EntitySpawn spawn(String reason, boolean fromSpawner) {
        Optional<BlockRef> block =
                fromSpawner
                        ? Optional.of(new BlockRef("minecraft:overworld", new BlockCoord(1, 64, 1)))
                        : Optional.empty();
        EntitySpawn payload =
                new EntitySpawn(pig(), false, false, false, new SpawnSource(reason, block));
        bridge.entitySpawn.fire(payload);
        return payload;
    }

    @Test
    void theReasonFollowsTheSpawnTypeAndAnUnknownOneIsDefault() {
        spawn("natural", false);
        spawn("chunk_generation", false);
        spawn("spawn_egg", false);
        spawn("mob_summoned", false);

        assertThat(seen)
                .containsExactly(
                        "creature NATURAL",
                        "creature CHUNK_GEN",
                        "creature SPAWNER_EGG",
                        "creature DEFAULT");
    }

    @Test
    void theSpawnerEventComesFirstAndItsCancelEndsTheSpawn() {
        assertThat(spawn("spawner", true).cancelled()).isFalse();
        // A rider of the spawned mob has the reason and no block.
        spawn("spawner", false);
        cancelSpawner = true;
        assertThat(spawn("spawner", true).cancelled()).isTrue();

        assertThat(seen)
                .containsExactly("spawner", "creature SPAWNER", "creature SPAWNER", "spawner");
    }

    @Test
    void aRefusedTrackingIsWrittenBack() {
        var player = new FakeBridge.FakePlayer("Watcher");
        PlayerTrack allowed = new PlayerTrack(player, pig());
        bridge.blocks.adr071.playerTrack.fire(allowed);
        cancelTrack = true;
        PlayerTrack refused = new PlayerTrack(player, pig());
        bridge.blocks.adr071.playerTrack.fire(refused);

        assertThat(allowed.cancelled()).isFalse();
        assertThat(refused.cancelled()).isTrue();
    }
}
