// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The spawn reason a plugin's {@code World#spawnEntity} reaches {@code CreatureSpawnEvent} with,
 * what a cancel leaves behind, and {@code Server#getSpawnRadius} (WorldGuard needs all three).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SpawnReasonTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Path plugins;
    private final List<SpawnReason> reasons = new ArrayList<>();
    private volatile boolean cancel;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        plugins = tmp.resolve("plugins");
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
        var plugin = Bukkit.getPluginManager().getPlugin("Hello");
        Bukkit.getPluginManager()
                .registerEvent(
                        CreatureSpawnEvent.class,
                        new Listener() {},
                        EventPriority.HIGH,
                        (l, event) -> {
                            CreatureSpawnEvent spawn = (CreatureSpawnEvent) event;
                            reasons.add(spawn.getSpawnReason());
                            spawn.setCancelled(cancel);
                        },
                        plugin);
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private Location where() {
        return new Location(Bukkit.getWorlds().get(0), 1, 65, 1);
    }

    @Test
    void aPluginSpawnIsCustomAndTheGivenReasonIsKept() {
        reasons.clear();
        cancel = false;

        Entity plain = Bukkit.getWorlds().get(0).spawnEntity(where(), EntityType.ZOMBIE);
        Entity given =
                Bukkit.getWorlds()
                        .get(0)
                        .spawnEntity(where(), EntityType.ZOMBIE, SpawnReason.COMMAND);

        assertThat(reasons).containsExactly(SpawnReason.CUSTOM, SpawnReason.COMMAND);
        assertThat(plain.isValid()).isTrue();
        assertThat(given.isValid()).isTrue();
    }

    @Test
    void aCancelledSpawnComesBackInvalid() {
        reasons.clear();
        cancel = true;
        try {
            Entity refused = Bukkit.getWorlds().get(0).spawnEntity(where(), EntityType.ZOMBIE);

            assertThat(refused).isNotNull();
            assertThat(refused.isValid()).isFalse();
            assertThat(refused.isInWorld()).isFalse();
        } finally {
            cancel = false;
        }
    }

    @Test
    void aSpawnTheGameStartsKeepsDefault() {
        reasons.clear();
        cancel = false;
        var at = new LocationRecord("minecraft:overworld", 1, 65, 1, 0, 0);
        var zombie = new FakeWorlds.FakeLiving(bridge, "minecraft:zombie", at);

        bridge.entitySpawn.fire(new EntitySpawn(zombie, false));

        assertThat(reasons).containsExactly(SpawnReason.DEFAULT);
    }

    @Test
    void theSpawnRadiusComesFromServerProperties() throws IOException {
        bridge.serverInfo.pluginsFolder = plugins;
        Path properties = plugins.toAbsolutePath().getParent().resolve("server.properties");
        try {
            Files.deleteIfExists(properties);
            assertThat(new ErisServer(bridge).getSpawnRadius()).isEqualTo(16);

            Files.writeString(properties, "spawn-protection=5\n");
            assertThat(new ErisServer(bridge).getSpawnRadius()).isEqualTo(5);

            Files.writeString(properties, "spawn-protection=many\n");
            assertThat(new ErisServer(bridge).getSpawnRadius()).isEqualTo(16);

            ErisServer set = new ErisServer(bridge);
            set.setSpawnRadius(0);
            assertThat(set.getSpawnRadius()).isZero();
        } finally {
            Files.deleteIfExists(properties);
        }
    }
}
