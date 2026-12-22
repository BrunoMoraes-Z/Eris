// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ChunkCapture;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.DataLayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * The copy behind {@link ChunkCapture} (ADR-022 Amendment E), made on the server thread by {@link
 * #of}. It keeps no chunk, level or bridge. Nothing writes it after construction and all fields are
 * final, so any thread may read it.
 */
final class McChunkCapture implements ChunkCapture {

    private static final BlockState AIR = Blocks.AIR.defaultBlockState();
    private static final Predicate<BlockState> NOT_PLAIN_AIR = state -> state != AIR;

    /** Missing light layers, as CraftChunk#getChunkSnapshot fills them (Paper 1.21.1-133). */
    private static final DataLayer FULL_LIGHT = new DataLayer(15);

    private static final DataLayer NO_LIGHT = new DataLayer(0);

    private final int originX;
    private final int originZ;
    private final int minHeight;
    private final int maxHeight;
    private final long dayTimeTotal;
    private final boolean[] empty;

    /** Per section; {@code null} for a section that holds nothing but plain air. */
    private final PalettedContainer<BlockState>[] states;

    /** 256 entries indexed {@code z << 4 | x}; {@code null} when not captured. */
    private final int[] heights;

    /**
     * Per section, 64 cells indexed {@code y << 4 | z << 2 | x}; {@code null} when not captured.
     */
    private final String[][] biomeKeys;

    private final Holder<Biome>[][] biomes;

    /** Per section; {@code null} when not captured. */
    private final DataLayer[] sky;

    private final DataLayer[] block;

    private McChunkCapture(
            ErisGameBridge bridge,
            ServerLevel level,
            LevelChunk chunk,
            boolean withHeightMap,
            boolean withBiomes,
            boolean withLight) {
        originX = chunk.getPos().getMinBlockX();
        originZ = chunk.getPos().getMinBlockZ();
        minHeight = chunk.getMinBuildHeight();
        maxHeight = chunk.getMaxBuildHeight();
        dayTimeTotal = level.getDayTime();
        LevelChunkSection[] sections = chunk.getSections();
        empty = new boolean[sections.length];
        states = containers(sections.length);
        for (int i = 0; i < sections.length; i++) {
            empty[i] = sections[i].hasOnlyAir();
            // "Only air" also covers cave air and void air; those sections are copied too.
            if (!empty[i] || sections[i].getStates().maybeHas(NOT_PLAIN_AIR)) {
                states[i] = sections[i].getStates().copy();
            }
        }
        heights = withHeightMap ? heights(chunk) : null;
        if (withBiomes) {
            biomeKeys = new String[sections.length][64];
            biomes = holders(sections.length);
            for (int i = 0; i < sections.length; i++) {
                var source = sections[i].getBiomes();
                for (int cell = 0; cell < 64; cell++) {
                    Holder<Biome> biome = source.get(cell & 3, cell >> 4, (cell >> 2) & 3);
                    biomes[i][cell] = biome;
                    biomeKeys[i][cell] = bridge.biomeKey(biome);
                }
            }
        } else {
            biomeKeys = null;
            biomes = null;
        }
        if (withLight) {
            DataLayer missingSky = level.dimensionType().hasSkyLight() ? FULL_LIGHT : NO_LIGHT;
            sky = light(level, chunk, LightLayer.SKY, missingSky);
            block = light(level, chunk, LightLayer.BLOCK, NO_LIGHT);
        } else {
            sky = null;
            block = null;
        }
    }

    /** Server thread only. */
    static McChunkCapture of(
            ErisGameBridge bridge,
            ServerLevel level,
            LevelChunk chunk,
            boolean heightMap,
            boolean biomes,
            boolean light) {
        return new McChunkCapture(bridge, level, chunk, heightMap, biomes, light);
    }

    @SuppressWarnings("unchecked")
    private static PalettedContainer<BlockState>[] containers(int length) {
        return (PalettedContainer<BlockState>[]) new PalettedContainer<?>[length];
    }

    @SuppressWarnings("unchecked")
    private static Holder<Biome>[][] holders(int length) {
        return (Holder<Biome>[][]) new Holder<?>[length][64];
    }

    private static int[] heights(LevelChunk chunk) {
        int[] heights = new int[256];
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                heights[z << 4 | x] = chunk.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            }
        }
        return heights;
    }

    /** {@code DataLayer#copy}, never {@code getData}: that allocates into the live layer. */
    private static DataLayer[] light(
            ServerLevel level, LevelChunk chunk, LightLayer kind, DataLayer missing) {
        var listener = level.getLightEngine().getLayerListener(kind);
        DataLayer[] layers = new DataLayer[chunk.getSectionsCount()];
        for (int i = 0; i < layers.length; i++) {
            DataLayer live =
                    listener.getDataLayerData(
                            SectionPos.of(chunk.getPos(), chunk.getSectionYFromSectionIndex(i)));
            layers[i] = live == null ? missing : live.copy();
        }
        return layers;
    }

    @Override
    public int minHeight() {
        return minHeight;
    }

    @Override
    public int maxHeight() {
        return maxHeight;
    }

    @Override
    public long dayTimeTotal() {
        return dayTimeTotal;
    }

    @Override
    public boolean sectionEmpty(int section) {
        if (section < 0 || section >= empty.length) {
            throw new IllegalArgumentException("Section out of range: " + section);
        }
        return empty[section];
    }

    @Override
    public String blockState(int x, int y, int z) {
        int section = section(x, y, z);
        PalettedContainer<BlockState> container = states[section];
        // McBlocks#format answers one instance per state.
        return McBlocks.format(container == null ? AIR : container.get(x, y & 15, z));
    }

    @Override
    public boolean containsState(String state) {
        BlockState wanted = McBlocks.parse(state).orElse(null);
        if (wanted == null || !McBlocks.format(wanted).equals(state)) {
            return false;
        }
        Predicate<BlockState> same = candidate -> candidate == wanted;
        for (PalettedContainer<BlockState> container : states) {
            if (container == null ? wanted == AIR : container.maybeHas(same)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public int highestBlockY(int x, int z) {
        column(x, z);
        require(heights, "height map");
        return heights[z << 4 | x];
    }

    @Override
    public String biome(int x, int y, int z) {
        int section = section(x, y, z);
        require(biomeKeys, "biomes");
        return biomeKeys[section][cell(x, y, z)];
    }

    @Override
    public boolean containsBiome(String biomeKey) {
        require(biomeKeys, "biomes");
        for (String[] section : biomeKeys) {
            for (String key : section) {
                if (key.equals(biomeKey)) {
                    return true;
                }
            }
        }
        return false;
    }

    @Override
    @SuppressWarnings("deprecation") // Biome#getTemperature: what Paper reads
    public double biomeTemperature(int x, int y, int z) {
        int section = section(x, y, z);
        require(biomes, "biomes");
        return biomes[section][cell(x, y, z)]
                .value()
                .getTemperature(new BlockPos(originX + x, y, originZ + z));
    }

    @Override
    public int skyLight(int x, int y, int z) {
        int section = section(x, y, z);
        require(sky, "light");
        return sky[section].get(x, y & 15, z);
    }

    @Override
    public int blockLight(int x, int y, int z) {
        int section = section(x, y, z);
        require(block, "light");
        return block[section].get(x, y & 15, z);
    }

    private static int cell(int x, int y, int z) {
        return ((y & 15) >> 2) << 4 | (z >> 2) << 2 | x >> 2;
    }

    private static void column(int x, int z) {
        if ((x & ~15) != 0 || (z & ~15) != 0) {
            throw new IllegalArgumentException(
                    "Coordinates are chunk-relative (0 to 15): x=" + x + ", z=" + z);
        }
    }

    /** Checks the coordinates and answers the index of the section that holds them. */
    private int section(int x, int y, int z) {
        column(x, z);
        if (y < minHeight || y >= maxHeight) {
            throw new IllegalArgumentException(
                    "y out of range " + minHeight + " to " + (maxHeight - 1) + ": " + y);
        }
        return (y - minHeight) >> 4;
    }

    private static void require(Object data, String what) {
        if (data == null) {
            throw new IllegalStateException("The capture was made without the " + what);
        }
    }
}
