// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * A chunk of a world, identified by world key and coordinates. It is a view, not an owner: it does
 * not keep the chunk loaded, and {@link #isLoaded()} says whether the chunk is in memory now.
 * {@link #nativeHandle()} is the live {@code LevelChunk} (opaque), {@code null} when unloaded, and
 * must not be cached.
 */
public interface ChunkBridge {

    /** The dimension key of the chunk's world. */
    @AnyThread
    String worldKey();

    /** The chunk coordinates. */
    @AnyThread
    ChunkCoord coord();

    /** Whether the chunk is loaded (fully, and ticking or not); racy snapshot. */
    @AnyThread
    boolean isLoaded();

    /** The entities currently in the chunk; empty when it is not loaded. Racy snapshot. */
    @AnyThread
    List<EntityBridge> entities();

    /**
     * The positions of the block entities of the chunk (signs, chests, a mod's machines); empty
     * when the chunk is not loaded (Paper loads it; known difference, ADR-022). Paper reads {@code
     * Chunk#getTileEntities} from any thread; here the server thread reads the chunk directly and
     * any other thread takes the bounded hop of ADR-022, because the block entity map cannot be
     * copied safely while the game changes it.
     */
    @AnyThread
    List<BlockCoord> blockEntities();

    /**
     * The live {@code LevelChunk}; {@code null} when not loaded. CraftBukkit layer and platform
     * only.
     */
    @MainThread
    Object nativeHandle();
}
