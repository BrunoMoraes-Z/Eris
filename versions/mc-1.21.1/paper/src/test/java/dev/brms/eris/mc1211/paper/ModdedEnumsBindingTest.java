// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.EntityCategory;
import dev.brms.eris.bridge.LocationRecord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Biome;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Monster;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-057 decision 3: the binding with added constants, over the fake bridge. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ModdedEnumsBindingTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        bridge.moddedEntityTypes.add("somemod:boar");
        bridge.items.registries.put("minecraft:entity_type", () -> List.of("somemod:boar"));
        bridge.items.registries.put("minecraft:worldgen/biome", () -> List.of("somemod:forest"));
        Path plugins = Files.createDirectories(tmp.resolve("plugins"));
        ModdedEnums.publish(
                bridge.items()::keys, bridge.items()::entityType, System.getLogger("eris-test"));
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
    void aModsMonsterKeepsItsInterfacesAndHasItsType() {
        var at = new LocationRecord("minecraft:overworld", 6, 70, 6, 0, 0);
        var boar = new FakeWorlds.FakeLiving(bridge, "somemod:boar", at);
        boar.categoryOverride = EntityCategory.MONSTER;

        Entity entity = Bukkit.getWorld("world").getEntity(boar.uuid());

        assertThat(entity).isInstanceOf(Monster.class);
        assertThat(entity.getType()).isSameAs(EntityType.valueOf("SOMEMOD_BOAR"));
        assertThat(entity.getType().getKey()).hasToString("somemod:boar");
    }

    @Test
    void aModsTypeSpawnsByConstantAndNeverStandsForAClass() {
        World world = Bukkit.getWorld("world");
        Location at = new Location(world, 1, 70, 1);
        EntityType boar = EntityType.valueOf("SOMEMOD_BOAR");

        assertThat(world.spawnEntity(at, boar).getType()).isSameAs(boar);
        assertThatThrownBy(() -> world.spawn(at, Entity.class))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aModsBiomeSurvivesBeingReplacedAndWrittenBack() {
        World world = Bukkit.getWorld("world");
        FakeWorlds.FakeWorld fake = bridge.worlds.world("minecraft:overworld");
        fake.biomes.put(FakeWorlds.FakeWorld.at(2, 70, 2), "somemod:forest");

        Biome before = world.getBiome(2, 70, 2);
        assertThat(before.getKey()).hasToString("somemod:forest");
        world.setBiome(2, 70, 2, Biome.DESERT);
        assertThat(world.getBiome(2, 70, 2)).isSameAs(Biome.DESERT);
        world.setBiome(2, 70, 2, before);

        assertThat(fake.biome(2, 70, 2)).isEqualTo("somemod:forest");
    }
}
