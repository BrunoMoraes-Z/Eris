// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ChunkCapture;
import java.util.HashMap;
import java.util.Map;

/**
 * A copy of a chunk of the fake world. Its refusals carry their own text, so a test can see that
 * the binding answers with Paper's messages and not with the bridge's.
 */
final class FakeCapture implements ChunkCapture {

    private final Map<String, String> blocks;
    private final Map<String, String> biomes;
    private final int originX;
    private final int originZ;
    private final boolean heightMap;
    private final boolean withBiomes;
    private final boolean light;

    FakeCapture(FakeWorlds.FakeChunk chunk, boolean heightMap, boolean withBiomes, boolean light) {
        this.blocks = new HashMap<>(chunk.world.blocks);
        this.biomes = new HashMap<>(chunk.world.biomes);
        this.originX = chunk.coord.x() << 4;
        this.originZ = chunk.coord.z() << 4;
        this.heightMap = heightMap;
        this.withBiomes = withBiomes;
        this.light = light;
    }

    private String key(int x, int y, int z) {
        if ((x & ~15) != 0 || (z & ~15) != 0 || y < minHeight() || y >= maxHeight()) {
            throw new IllegalArgumentException("bridge: out of range");
        }
        return FakeWorlds.FakeWorld.at(originX + x, y, originZ + z);
    }

    private static void require(boolean captured) {
        if (!captured) {
            throw new IllegalStateException("bridge: not captured");
        }
    }

    @Override
    public int minHeight() {
        return -64;
    }

    @Override
    public int maxHeight() {
        return 320;
    }

    @Override
    public long dayTimeTotal() {
        return 48_000L;
    }

    @Override
    public boolean sectionEmpty(int section) {
        int low = minHeight() + (section << 4);
        for (int y = low; y < low + 16; y++) {
            for (int x = 0; x < 16; x++) {
                for (int z = 0; z < 16; z++) {
                    if (!blockState(x, y, z).equals("minecraft:air")) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    @Override
    public String blockState(int x, int y, int z) {
        String state = blocks.get(key(x, y, z));
        if (state != null) {
            return state;
        }
        return y <= 62 ? "minecraft:stone" : "minecraft:air";
    }

    @Override
    public boolean containsState(String state) {
        return state.equals("minecraft:stone")
                || state.equals("minecraft:air")
                || blocks.containsValue(state);
    }

    @Override
    public int highestBlockY(int x, int z) {
        require(heightMap);
        for (int y = maxHeight() - 1; y >= minHeight(); y--) {
            if (!blockState(x, y, z).equals("minecraft:air")) {
                return y;
            }
        }
        return minHeight() - 1;
    }

    @Override
    public String biome(int x, int y, int z) {
        String key = key(x, y, z);
        require(withBiomes);
        return biomes.getOrDefault(key, "minecraft:plains");
    }

    @Override
    public boolean containsBiome(String biomeKey) {
        require(withBiomes);
        return biomeKey.equals("minecraft:plains") || biomes.containsValue(biomeKey);
    }

    @Override
    public double biomeTemperature(int x, int y, int z) {
        key(x, y, z);
        require(withBiomes);
        return 0.8;
    }

    @Override
    public int skyLight(int x, int y, int z) {
        key(x, y, z);
        require(light);
        return 15;
    }

    @Override
    public int blockLight(int x, int y, int z) {
        key(x, y, z);
        require(light);
        return 7;
    }
}
