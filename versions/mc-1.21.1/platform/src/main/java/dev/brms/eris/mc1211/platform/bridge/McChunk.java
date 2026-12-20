// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.ChunkCoord;
import dev.brms.eris.bridge.EntityBridge;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/** A view of a chunk by world and coordinates; it does not keep the chunk loaded. */
final class McChunk implements ChunkBridge {

    private final ErisGameBridge bridge;
    private final McWorld world;
    private final int x;
    private final int z;

    McChunk(ErisGameBridge bridge, McWorld world, int x, int z) {
        this.bridge = bridge;
        this.world = world;
        this.x = x;
        this.z = z;
    }

    @Override
    public String worldKey() {
        return world.key();
    }

    @Override
    public ChunkCoord coord() {
        return new ChunkCoord(x, z);
    }

    @Override
    public boolean isLoaded() {
        return world.isChunkLoaded(x, z);
    }

    @Override
    public List<EntityBridge> entities() {
        return world.entitiesIn(x, z);
    }

    @Override
    public List<dev.brms.eris.bridge.BlockCoord> blockEntities() {
        return world.blockEntityPositions(x, z);
    }

    @Override
    public Object nativeHandle() {
        ServerLevel level = world.levelOrNull();
        if (level == null) {
            return null;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
        if (chunk == null && isLoaded()) {
            // Reached FULL this tick; the visible map catches up at the next one.
            chunk =
                    level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false)
                                    instanceof LevelChunk c
                            ? c
                            : null;
        }
        return chunk;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof McChunk chunk
                && chunk.x == x
                && chunk.z == z
                && chunk.world.key().equals(world.key());
    }

    @Override
    public int hashCode() {
        return 31 * (31 * world.key().hashCode() + x) + z;
    }
}
