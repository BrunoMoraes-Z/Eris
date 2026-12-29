// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.RaidWave;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.bukkit.Bukkit;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Raider;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.raid.RaidSpawnWaveEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The raid events of ADR-070 over a fake bridge: what a raid holds is a {@code Raider}. */
class RaidEventsTest {

    private static final LocationRecord AT =
            new LocationRecord("minecraft:overworld", 3, 70, 4, 0, 0);

    @Test
    void aModsRaiderAndAVanillaOneAreRaidersInTheWave(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        FakeBridge bridge = new FakeBridge();
        try (PaperBinding binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"))) {
            binding.start();
            List<RaidSpawnWaveEvent> seen = new ArrayList<>();
            Bukkit.getPluginManager()
                    .registerEvent(
                            RaidSpawnWaveEvent.class,
                            new Listener() {},
                            EventPriority.NORMAL,
                            (listener, event) -> seen.add((RaidSpawnWaveEvent) event),
                            Bukkit.getPluginManager().getPlugin("Hello"));
            var modded = new FakeWorlds.FakeLiving(bridge, "erismod:marauder", AT);
            var vanilla = new FakeWorlds.FakeLiving(bridge, "minecraft:pillager", AT);
            modded.raider = new FakeWorlds.FakeRaider(bridge);

            bridge.raidsHooks.wave.fire(
                    new RaidWave(
                            new FakeEventContracts.FakeRaid(),
                            Optional.of(modded),
                            List.of(modded, vanilla)));

            assertThat(seen).hasSize(1);
            assertThat(seen.get(0).getPatrolLeader()).isNotNull();
            assertThat(seen.get(0).getRaiders())
                    .extracting(Entity::getUniqueId)
                    .containsExactly(modded.uuid(), vanilla.uuid());
            // Outside a raid the API type of the vanilla one stays a raider.
            Object wrapped = ((ErisServer) Bukkit.getServer()).objects().entity(vanilla);
            assertThat(wrapped).isInstanceOf(Raider.class);
        }
    }
}
