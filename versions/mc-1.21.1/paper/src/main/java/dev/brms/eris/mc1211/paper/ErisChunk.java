// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.ChunkCapture;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedChunk;
import org.bukkit.Chunk;
import org.bukkit.ChunkSnapshot;
import org.bukkit.World;
import org.bukkit.entity.Entity;

/**
 * A {@code Chunk} backed by a {@link ChunkBridge}: coordinates, world, loaded state, load and
 * entities, blocks and snapshots. A view, not an owner: it does not keep the chunk loaded. Public
 * and non-final only so the CraftBukkit facade can extend it.
 */
@SuppressWarnings({
    "unchecked",
    "rawtypes",
    "this-escape"
}) // erased stubs; subclasses are the facade
public class ErisChunk extends UnsupportedChunk {

    private final ErisServer server;
    private final ChunkBridge bridge;

    protected ErisChunk(ErisServer server, ChunkBridge bridge) {
        this.server = server;
        this.bridge = bridge;
    }

    /** The bridge chunk (facade use). */
    protected final ChunkBridge bridge() {
        return bridge;
    }

    @Override
    public int getX() {
        return bridge.coord().x();
    }

    @Override
    public int getZ() {
        return bridge.coord().z();
    }

    /** Paper's {@code CraftChunk#getBlock}: chunk-relative x and z in 0..15, y in the world. */
    @Override
    public org.bukkit.block.Block getBlock(int x, int y, int z) {
        if ((x | z) >>> 4 != 0) {
            throw new IllegalArgumentException(
                    "x and z must be in the range 0-15 (got " + x + ", " + z + ")");
        }
        World world = getWorld();
        return world == null ? null : world.getBlockAt((getX() << 4) | x, y, (getZ() << 4) | z);
    }

    /**
     * The block entities of the chunk as block states: signs, chests, a mod's machines. With {@code
     * useSnapshot} {@code false} the persistent data of a state is that of the block entity
     * (ADR-019 Amendment A); the rest of the state is a snapshot either way.
     */
    @Override
    public org.bukkit.block.BlockState[] getTileEntities() {
        return getTileEntities(true);
    }

    @Override
    public org.bukkit.block.BlockState[] getTileEntities(boolean useSnapshot) {
        java.util.Collection<org.bukkit.block.BlockState> states =
                getTileEntities(block -> true, useSnapshot);
        return states.toArray(new org.bukkit.block.BlockState[0]);
    }

    @Override
    public java.util.Collection getTileEntities(
            java.util.function.Predicate blockPredicate, boolean useSnapshot) {
        if (blockPredicate == null) {
            throw new IllegalArgumentException("blockPredicate may not be null");
        }
        World world = getWorld();
        java.util.List<org.bukkit.block.BlockState> states = new java.util.ArrayList<>();
        if (world == null) {
            return states;
        }
        for (dev.brms.eris.bridge.BlockCoord at : bridge.blockEntities()) {
            org.bukkit.block.Block block = world.getBlockAt(at.x(), at.y(), at.z());
            if (blockPredicate.test(block)) {
                states.add(block.getState(useSnapshot));
            }
        }
        return states;
    }

    @Override
    public ChunkSnapshot getChunkSnapshot() {
        return getChunkSnapshot(true, false, false);
    }

    @Override
    public ChunkSnapshot getChunkSnapshot(
            boolean includeMaxblocky, boolean includeBiome, boolean includeBiomeTemp) {
        return getChunkSnapshot(includeMaxblocky, includeBiome, includeBiomeTemp, true);
    }

    /**
     * A copy of the chunk (ADR-022 Amendment E). As Paper it may be asked from any thread and loads
     * the chunk; unlike Paper it never generates one.
     *
     * @throws IllegalStateException when the chunk was never generated or is still generating, or
     *     the world or the server is shutting down
     */
    @Override
    public ChunkSnapshot getChunkSnapshot(
            boolean includeMaxblocky,
            boolean includeBiome,
            boolean includeBiomeTemp,
            boolean includeLightData) {
        boolean biomes = includeBiome || includeBiomeTemp;
        ChunkCapture capture =
                bridge.capture(includeMaxblocky, biomes, includeLightData).orElse(null);
        World world = getWorld();
        if (capture == null || world == null) {
            throw new IllegalStateException(
                    "Cannot take a snapshot of chunk "
                            + getX()
                            + ", "
                            + getZ()
                            + " of "
                            + bridge.worldKey()
                            + ": it was never generated or is still generating, or the world or server is"
                            + " shutting down"
                            + " (Eris does not generate a chunk for a snapshot)");
        }
        return new ErisChunkSnapshot(
                server,
                capture,
                getX(),
                getZ(),
                world.getName(),
                includeMaxblocky,
                biomes,
                includeLightData);
    }

    @Override
    public World getWorld() {
        return server.objects().worldByKey(bridge.worldKey());
    }

    @Override
    public boolean isLoaded() {
        return bridge.isLoaded();
    }

    @Override
    public boolean load() {
        return load(true);
    }

    @Override
    public boolean load(boolean generate) {
        AsyncGuard.catchOp(server, AsyncGuard.CHUNK_LOAD);
        return server.objects()
                .worldBridge(bridge.worldKey())
                .map(world -> world.chunk(getX(), getZ(), generate).isPresent())
                .orElse(false);
    }

    @Override
    public boolean isEntitiesLoaded() {
        return bridge.isLoaded();
    }

    @Override
    public Entity[] getEntities() {
        AsyncGuard.racy(server, "Chunk#getEntities");
        java.util.List<EntityBridge> entities = bridge.entities();
        Entity[] result = new Entity[entities.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = server.objects().entity(entities.get(i));
        }
        return result;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Chunk chunk
                && chunk.getX() == getX()
                && chunk.getZ() == getZ()
                && java.util.Objects.equals(chunk.getWorld(), getWorld());
    }

    @Override
    public int hashCode() {
        int hash = 7;
        hash = 79 * hash + java.util.Objects.hashCode(bridge.worldKey());
        hash = 79 * hash + getX();
        hash = 79 * hash + getZ();
        return hash;
    }

    @Override
    public String toString() {
        return "CraftChunk{x=" + getX() + "z=" + getZ() + '}';
    }
}
