// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit.regen;

import java.util.List;
import java.util.concurrent.Executor;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.world.RandomSequences;
import net.minecraft.world.level.CustomSpawner;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.storage.PrimaryLevelData;
import org.bukkit.World;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;

/**
 * The throw-away level WorldEdit generates chunks in for {@code //regen} (ADR-059 decision 6). It
 * has the key and the generator of the live dimension and WorldEdit's temporary storage; it is
 * never registered in {@code MinecraftServer.levels}, ticked or saved.
 */
public class RegenLevel extends ServerLevel {

    /**
     * The constructor WorldEdit calls on Paper. The three Bukkit arguments are ignored, because
     * Eris gives no world a plugin generator. {@code sequences} is dropped, so the level makes new
     * ones in the temporary storage instead of advancing the live ones.
     */
    public RegenLevel(
            MinecraftServer server,
            Executor executor,
            LevelStorageSource.LevelStorageAccess access,
            PrimaryLevelData data,
            ResourceKey<Level> dimension,
            LevelStem stem,
            ChunkProgressListener listener,
            boolean debug,
            long biomeZoomSeed,
            List<CustomSpawner> spawners,
            boolean tickTime,
            RandomSequences sequences,
            World.Environment environment,
            ChunkGenerator generator,
            BiomeProvider biomes) {
        super(
                server,
                executor,
                access,
                data,
                dimension,
                stem,
                listener,
                debug,
                biomeZoomSeed,
                spawners,
                tickTime,
                null);
    }

    /**
     * The seed of this level's own data, not the server's. It must not read a field of this class:
     * the chunk map calls it while the superclass constructor runs.
     */
    @Override
    public long getSeed() {
        return ((PrimaryLevelData) getLevelData()).worldGenOptions().seed();
    }

    /**
     * Vanilla queues a point of interest update on the server here. It would run after this level
     * is closed and wait for a read that never answers.
     */
    @Override
    public void onBlockStateChange(BlockPos position, BlockState from, BlockState to) {}
}
