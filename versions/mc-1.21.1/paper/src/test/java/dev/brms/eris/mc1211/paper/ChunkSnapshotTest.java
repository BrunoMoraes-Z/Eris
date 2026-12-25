// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.ChunkCoord;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.ChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Barrel;
import org.bukkit.block.Biome;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.TileState;
import org.bukkit.loot.LootTable;
import org.bukkit.loot.Lootable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-022 Amendment E against a fake bridge: chunk snapshots with Paper's flags, checks and
 * messages, stored biomes, and the pending loot of container states.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class ChunkSnapshotTest {

    private static final String NO_LIGHT =
            "ChunkSnapshot created without light data. Please call getSnapshot with"
                    + " includeLightData=true";
    private static final String NO_HEIGHT_MAP =
            "ChunkSnapshot created without height map. Please call getSnapshot with"
                    + " includeMaxblocky=true";
    private static final String NO_BIOMES =
            "ChunkSnapshot created without biome. Please call getSnapshot with includeBiome=true";

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private FakeWorlds.FakeWorld fake;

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
        fake = bridge.worlds.world("minecraft:overworld");
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    @BeforeEach
    void clean() {
        fake.blocks.clear();
        fake.blockEntities.clear();
        fake.biomes.clear();
        fake.loot.clear();
        fake.lootReads.clear();
        fake.captures.clear();
    }

    private World world() {
        return Bukkit.getWorld("world");
    }

    private void set(int x, int y, int z, String state) {
        fake.blocks.put(FakeWorlds.FakeWorld.at(x, y, z), state);
    }

    @Test
    void theOverloadsAskForWhatPaperAsks() {
        var chunk = world().getChunkAt(0, 0);
        chunk.getChunkSnapshot();
        chunk.getChunkSnapshot(false, true, false);
        chunk.getChunkSnapshot(false, false, true);
        chunk.getChunkSnapshot(false, false, false);
        assertThat(fake.captures)
                .containsExactly(
                        "true,false,true",
                        "false,true,true",
                        "false,true,true",
                        "false,false,true");
    }

    @Test
    void aSnapshotKeepsTheChunkAsItWas() {
        set(17, 70, 34, "minecraft:oak_log[axis=x]");
        fake.biomes.put(FakeWorlds.FakeWorld.at(17, 70, 34), "minecraft:desert");
        ChunkSnapshot snapshot = world().getChunkAt(1, 2).getChunkSnapshot(true, true, false);
        set(17, 70, 34, "minecraft:dirt");

        assertThat(snapshot.getX()).isEqualTo(1);
        assertThat(snapshot.getZ()).isEqualTo(2);
        assertThat(snapshot.getWorldName()).isEqualTo("world");
        assertThat(snapshot.getCaptureFullTime()).isEqualTo(48_000L);
        assertThat(snapshot.getBlockType(1, 70, 2)).isEqualTo(Material.OAK_LOG);
        assertThat(snapshot.getBlockData(1, 70, 2).getAsString())
                .isEqualTo("minecraft:oak_log[axis=x]");
        // A block data is mutable: every call answers its own.
        assertThat(snapshot.getBlockData(1, 70, 2))
                .isNotSameAs(snapshot.getBlockData(1, 70, 2))
                .isEqualTo(snapshot.getBlockData(1, 70, 2));
        assertThat(snapshot.getBiome(1, 70, 2)).isEqualTo(Biome.DESERT);
        assertThat(snapshot.getBiome(1, 2)).isEqualTo(Biome.PLAINS);
        assertThat(snapshot.getRawBiomeTemperature(1, 70, 2)).isEqualTo(0.8);
        assertThat(snapshot.getHighestBlockYAt(1, 2)).isEqualTo(70);
        assertThat(snapshot.getBlockSkyLight(1, 70, 2)).isEqualTo(15);
        assertThat(snapshot.getBlockEmittedLight(1, 70, 2)).isEqualTo(7);
        assertThat(snapshot.isSectionEmpty(0)).isFalse();
        assertThat(snapshot.isSectionEmpty(23)).isTrue();
        assertThat(snapshot.contains(Bukkit.createBlockData("minecraft:oak_log[axis=x]"))).isTrue();
        assertThat(snapshot.contains(Bukkit.createBlockData("minecraft:oak_log[axis=z]")))
                .isFalse();
        assertThat(snapshot.contains(Biome.DESERT)).isTrue();
        assertThat(snapshot.contains(Biome.TAIGA)).isFalse();
        assertThat(snapshot.contains(Biome.CUSTOM)).isFalse();
        assertThatThrownBy(() -> snapshot.getData(1, 70, 2))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("ChunkSnapshot#getData");
    }

    @Test
    void moddedContentIsCustomAndAPlaceholderThatIsInNoTag() {
        set(0, 70, 0, "examplemod:maple_planks");
        fake.biomes.put(FakeWorlds.FakeWorld.at(0, 70, 0), "examplemod:glow");
        ChunkSnapshot snapshot = world().getChunkAt(0, 0).getChunkSnapshot(false, true, false);

        assertThat(snapshot.getBlockType(0, 70, 0)).isEqualTo(Material.STRUCTURE_VOID);
        assertThat(snapshot.getBlockData(0, 70, 0).getAsString())
                .isEqualTo("examplemod:maple_planks");
        assertThat(snapshot.getBiome(0, 70, 0)).isEqualTo(Biome.CUSTOM);
        Tag<Material> planks =
                Bukkit.getTag(
                        Tag.REGISTRY_BLOCKS, NamespacedKey.minecraft("planks"), Material.class);
        assertThat(planks.getValues()).containsExactly(Material.OAK_PLANKS);
        assertThat(planks.isTagged(snapshot.getBlockType(0, 70, 0))).isFalse();
    }

    @Test
    void dataThatWasNotCapturedIsRefusedWithPapersMessages() {
        ChunkSnapshot bare = world().getChunkAt(0, 0).getChunkSnapshot(false, false, false);
        assertThatThrownBy(() -> bare.getHighestBlockYAt(0, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(NO_HEIGHT_MAP);
        assertThatThrownBy(() -> bare.getBiome(0, 0, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(NO_BIOMES);
        assertThatThrownBy(() -> bare.getRawBiomeTemperature(0, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(NO_BIOMES);
        assertThatThrownBy(() -> bare.contains(Biome.PLAINS))
                .isInstanceOf(NullPointerException.class);
        // The missing data is reported before the coordinates.
        assertThatThrownBy(() -> bare.getBiome(99, 0, 0)).hasMessage(NO_BIOMES);

        // The shorter overloads always ask for light; the four-argument one can skip it.
        ChunkSnapshot dark = world().getChunkAt(0, 0).getChunkSnapshot(false, false, false, false);
        assertThatThrownBy(() -> dark.getBlockSkyLight(0, 0, 0)).hasMessage(NO_LIGHT);
        assertThatThrownBy(() -> dark.getBlockEmittedLight(0, 0, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(NO_LIGHT);
    }

    @Test
    void coordinatesAreCheckedAsPaperChecksThem() {
        ChunkSnapshot snapshot = world().getChunkAt(0, 0).getChunkSnapshot(true, true, false);
        assertThatThrownBy(() -> snapshot.getBlockType(16, 0, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("x out of range (expected 0-15, got 16)");
        assertThatThrownBy(() -> snapshot.getBlockData(0, -65, 0))
                .hasMessage("y out of range (expected -64-320, got -65)");
        assertThatThrownBy(() -> snapshot.getBiome(0, 321, 0))
                .hasMessage("y out of range (expected -64-320, got 321)");
        assertThatThrownBy(() -> snapshot.getHighestBlockYAt(0, -1))
                .hasMessage("z out of range (expected 0-15, got -1)");
        assertThatThrownBy(() -> snapshot.getBlockType(0, 320, 0))
                .isInstanceOf(ArrayIndexOutOfBoundsException.class);
        assertThatThrownBy(() -> snapshot.isSectionEmpty(24))
                .isInstanceOf(ArrayIndexOutOfBoundsException.class);
        assertThatThrownBy(() -> snapshot.contains((org.bukkit.block.data.BlockData) null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Block cannot be null");
        assertThatThrownBy(() -> snapshot.contains((Biome) null))
                .hasMessage("Biome cannot be null");
    }

    @Test
    void aChunkThatWasNeverGeneratedThrows() {
        var chunk = world().getChunkAt(40, 41);
        FakeWorlds.FakeChunk game = fake.chunks.get(new ChunkCoord(40, 41));
        game.neverGenerated = true;
        assertThatThrownBy(chunk::getChunkSnapshot)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("chunk 40, 41 of minecraft:overworld")
                .hasMessageContaining("never generated");
        game.neverGenerated = false;
    }

    @Test
    void aSnapshotIsTakenAndReadFromAnotherThread() throws Exception {
        set(2, 70, 3, "minecraft:dirt");
        var chunk = world().getChunkAt(0, 0);
        var future =
                java.util.concurrent.CompletableFuture.supplyAsync(
                        () -> chunk.getChunkSnapshot().getBlockType(2, 70, 3));
        assertThat(future.get(10, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(Material.DIRT);
    }

    @Test
    void worldAndBlockBiomesComeFromTheStoredCell() {
        fake.biomes.put(FakeWorlds.FakeWorld.at(8, 70, 8), "minecraft:taiga");
        fake.biomes.put(FakeWorlds.FakeWorld.at(8, 0, 8), "examplemod:glow");

        assertThat(world().getBiome(8, 70, 8)).isEqualTo(Biome.TAIGA);
        assertThat(world().getBiome(new org.bukkit.Location(world(), 8.5, 70.2, 8.9)))
                .isEqualTo(Biome.TAIGA);
        assertThat(world().getBlockAt(8, 70, 8).getBiome()).isEqualTo(Biome.TAIGA);
        assertThat(world().getBiome(8, 8)).isEqualTo(Biome.CUSTOM);
    }

    @Test
    void aChestAnswersThePendingLootOfTheMomentItsStateWasMade() {
        set(1, 70, 1, "minecraft:chest[facing=north,type=single,waterlogged=false]");
        fake.blockEntities.add("1,70,1");
        fake.loot.put("1,70,1", new BlockLoot("minecraft:chests/simple_dungeon", 42L));
        BlockState state = world().getBlockAt(1, 70, 1).getState();
        fake.loot.put("1,70,1", new BlockLoot(null, 0));
        BlockState copy = state.copy();

        assertThat(state).isInstanceOf(Chest.class).isInstanceOf(Lootable.class);
        for (BlockState each : new BlockState[] {state, copy}) {
            Lootable lootable = (Lootable) each;
            assertThat(lootable.hasLootTable()).isTrue();
            assertThat(lootable.getSeed()).isEqualTo(42L);
            LootTable table = lootable.getLootTable();
            assertThat(table.getKey()).isEqualTo(NamespacedKey.minecraft("chests/simple_dungeon"));
            assertThatThrownBy(() -> table.populateLoot(new Random(), null))
                    .isInstanceOf(UnsupportedOperationException.class);
        }
        // Read once: a copy carries the value.
        assertThat(fake.lootReads).containsExactly("1,70,1");
    }

    @Test
    void updateWritesTheLootOnlyWhenThePluginSetIt() {
        set(4, 70, 4, "minecraft:chest[facing=north,type=single,waterlogged=false]");
        fake.blockEntities.add("4,70,4");
        fake.loot.put("4,70,4", new BlockLoot("minecraft:chests/simple_dungeon", 42L));
        BlockState untouched = world().getBlockAt(4, 70, 4).getState();
        BlockState edited = world().getBlockAt(4, 70, 4).getState();
        fake.loot.put("4,70,4", new BlockLoot(null, 0));

        assertThat(untouched.update()).isTrue();
        assertThat(fake.loot.get("4,70,4")).isEqualTo(new BlockLoot(null, 0));

        ((Lootable) edited).setSeed(9);
        assertThat(fake.loot.get("4,70,4")).isEqualTo(new BlockLoot(null, 0));
        assertThat(edited.copy().update()).isTrue();
        assertThat(fake.loot.get("4,70,4"))
                .isEqualTo(new BlockLoot("minecraft:chests/simple_dungeon", 9L));
        ((Lootable) edited).clearLootTable();
        assertThat(((Lootable) edited).getSeed()).isEqualTo(9);
        assertThat(edited.update()).isTrue();
        assertThat(fake.loot.get("4,70,4")).isEqualTo(new BlockLoot(null, 0));
    }

    @Test
    void aContainerWithItemsRefusesATableAtUpdate() {
        set(5, 70, 5, "minecraft:barrel");
        fake.blockEntities.add("5,70,5");
        fake.loot.put("5,70,5", new BlockLoot(null, 0));
        fake.filled.add("5,70,5");
        BlockState barrel = world().getBlockAt(5, 70, 5).getState();
        ((Lootable) barrel).setLootTable(((Lootable) barrel).getLootTable(), 3);
        assertThat(barrel.update()).isTrue();

        ((Lootable) barrel)
                .setLootTable(new ErisLootTable(NamespacedKey.minecraft("chests/igloo_chest")));

        assertThatThrownBy(barrel::update).isInstanceOf(UnsupportedOperationException.class);
        assertThat(fake.loot.get("5,70,5")).isEqualTo(new BlockLoot(null, 0));
    }

    @Test
    void anotherContainerIsLootableAndNothingMore() {
        set(2, 70, 2, "minecraft:barrel");
        fake.blockEntities.add("2,70,2");
        fake.loot.put("2,70,2", new BlockLoot(null, 0));
        BlockState barrel = world().getBlockAt(2, 70, 2).getState();

        assertThat(barrel)
                .isInstanceOf(Lootable.class)
                .isNotInstanceOf(Barrel.class)
                .isNotInstanceOf(TileState.class);
        assertThat(((Lootable) barrel).getLootTable()).isNull();
        assertThat(((Lootable) barrel).hasLootTable()).isFalse();
        assertThat(((Lootable) barrel).getSeed()).isZero();
        assertThat(barrel.copy()).isInstanceOf(Lootable.class);
    }

    @Test
    void aBlockWithoutLootIsNotLootableAndOneWithoutABlockEntityIsNotAsked() {
        set(3, 70, 3, "minecraft:furnace");
        fake.blockEntities.add("3,70,3");
        assertThat(world().getBlockAt(3, 70, 3).getState()).isNotInstanceOf(Lootable.class);
        assertThat(fake.lootReads).containsExactly("3,70,3");

        assertThat(world().getBlockAt(3, 62, 3).getState()).isNotInstanceOf(Lootable.class);
        assertThat(fake.lootReads).containsExactly("3,70,3");
    }

    /** What GriefPrevention does before it takes the snapshot (ADR-022 Amendment E, fact 8). */
    @Test
    void theTileEntitiesOfAChunkAnswerTheirLootTable() {
        set(1, 40, 1, "minecraft:chest[facing=north,type=single,waterlogged=false]");
        set(2, 30, 2, "minecraft:barrel");
        for (String at : new String[] {"1,40,1", "2,30,2"}) {
            fake.blockEntities.add(at);
            fake.loot.put(at, new BlockLoot(null, 0));
        }
        var states = world().getChunkAt(0, 0).getTileEntities();
        assertThat(states)
                .hasSize(2)
                .allSatisfy(state -> assertThat(((Lootable) state).getLootTable()).isNull());
    }
}
