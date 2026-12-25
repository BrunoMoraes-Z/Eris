// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ChunkCapture;
import dev.brms.eris.mc1211.paper.generated.UnsupportedChunkSnapshot;
import org.bukkit.Material;
import org.bukkit.block.Biome;
import org.bukkit.block.data.BlockData;

/**
 * Bukkit's {@code ChunkSnapshot} over a {@link ChunkCapture} (ADR-022 Amendment E). It holds copies
 * only, so it is read from any thread. Coordinate checks, missing-data checks and their messages
 * are those of Paper 1.21.1 build 133 ({@code CraftChunkSnapshot}, read with {@code javap}),
 * including what Paper does not check: {@code y == maxHeight} and an unknown section fail on the
 * array index.
 *
 * <p>Reading a type or a biome allocates nothing. {@code getBlockData} answers a new object per
 * call, as Paper does, because a {@code BlockData} is mutable.
 *
 * <p>Known differences from Paper: the legacy {@code getData} is unsupported; a modded block is the
 * placeholder material (its key stays on the block data); a modded biome has its own constant
 * (ADR-057).
 */
@SuppressWarnings({"removal", "deprecation"})
final class ErisChunkSnapshot extends UnsupportedChunkSnapshot {

    private static final String NO_LIGHT =
            "ChunkSnapshot created without light data. Please call getSnapshot with"
                    + " includeLightData=true";
    private static final String NO_HEIGHT_MAP =
            "ChunkSnapshot created without height map. Please call getSnapshot with"
                    + " includeMaxblocky=true";
    private static final String NO_BIOMES =
            "ChunkSnapshot created without biome. Please call getSnapshot with includeBiome=true";

    private final ErisServer server;
    private final ChunkCapture capture;
    private final int chunkX;
    private final int chunkZ;
    private final String worldName;
    private final int minHeight;
    private final int maxHeight;
    private final boolean heightMap;
    private final boolean biomes;
    private final boolean light;

    ErisChunkSnapshot(
            ErisServer server,
            ChunkCapture capture,
            int chunkX,
            int chunkZ,
            String worldName,
            boolean heightMap,
            boolean biomes,
            boolean light) {
        this.server = server;
        this.capture = capture;
        this.chunkX = chunkX;
        this.chunkZ = chunkZ;
        this.worldName = worldName;
        this.minHeight = capture.minHeight();
        this.maxHeight = capture.maxHeight();
        this.heightMap = heightMap;
        this.biomes = biomes;
        this.light = light;
    }

    @Override
    public int getX() {
        return chunkX;
    }

    @Override
    public int getZ() {
        return chunkZ;
    }

    @Override
    public String getWorldName() {
        return worldName;
    }

    @Override
    public Material getBlockType(int x, int y, int z) {
        validate(x, y, z);
        return server.blocks().material(capture.blockState(x, y, z));
    }

    @Override
    public BlockData getBlockData(int x, int y, int z) {
        validate(x, y, z);
        return server.blocks().data(capture.blockState(x, y, z));
    }

    @Override
    public int getBlockSkyLight(int x, int y, int z) {
        state(light, NO_LIGHT);
        validate(x, y, z);
        return capture.skyLight(x, y, z);
    }

    @Override
    public int getBlockEmittedLight(int x, int y, int z) {
        state(light, NO_LIGHT);
        validate(x, y, z);
        return capture.blockLight(x, y, z);
    }

    @Override
    public int getHighestBlockYAt(int x, int z) {
        state(heightMap, NO_HEIGHT_MAP);
        // Paper validates with y = 0.
        validate(x, 0, z);
        return capture.highestBlockY(x, z);
    }

    @Override
    public Biome getBiome(int x, int z) {
        return getBiome(x, 0, z);
    }

    @Override
    public Biome getBiome(int x, int y, int z) {
        state(biomes, NO_BIOMES);
        validate(x, y, z);
        return Blocks.biomeOf(capture.biome(x, y, z));
    }

    @Override
    public double getRawBiomeTemperature(int x, int z) {
        return getRawBiomeTemperature(x, 0, z);
    }

    @Override
    public double getRawBiomeTemperature(int x, int y, int z) {
        state(biomes, NO_BIOMES);
        validate(x, y, z);
        return capture.biomeTemperature(x, y, z);
    }

    @Override
    public long getCaptureFullTime() {
        return capture.dayTimeTotal();
    }

    @Override
    public boolean isSectionEmpty(int section) {
        if (section < 0 || section >= (maxHeight - minHeight) >> 4) {
            throw new ArrayIndexOutOfBoundsException(section);
        }
        return capture.sectionEmpty(section);
    }

    @Override
    public boolean contains(BlockData block) {
        argument(block != null, "Block cannot be null");
        return capture.containsState(ErisBlockData.asErisData(block).state());
    }

    @Override
    public boolean contains(Biome biome) {
        argument(biome != null, "Biome cannot be null");
        if (!biomes) {
            // Paper has no check here and fails on the missing array.
            throw new NullPointerException(NO_BIOMES);
        }
        // Paper converts CUSTOM to no biome at all, which nothing matches.
        return biome != Biome.CUSTOM && capture.containsBiome(biome.getKey().toString());
    }

    private static void state(boolean captured, String message) {
        if (!captured) {
            throw new IllegalStateException(message);
        }
    }

    private static void argument(boolean valid, String message) {
        if (!valid) {
            throw new IllegalArgumentException(message);
        }
    }

    /** Paper's {@code CraftChunk#validateChunkCoordinates}. */
    private void validate(int x, int y, int z) {
        if (x < 0 || x > 15) {
            throw new IllegalArgumentException("x out of range (expected 0-15, got " + x + ")");
        }
        if (y < minHeight || y > maxHeight) {
            throw new IllegalArgumentException(
                    "y out of range (expected " + minHeight + "-" + maxHeight + ", got " + y + ")");
        }
        if (z < 0 || z > 15) {
            throw new IllegalArgumentException("z out of range (expected 0-15, got " + z + ")");
        }
        if (y == maxHeight) {
            // Passes Paper's check and fails on the section index.
            throw new ArrayIndexOutOfBoundsException((maxHeight - minHeight) >> 4);
        }
    }
}
