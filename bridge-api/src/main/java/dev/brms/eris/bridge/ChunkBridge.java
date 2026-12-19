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
     * The live {@code LevelChunk}; {@code null} when not loaded. CraftBukkit layer and platform
     * only.
     */
    @MainThread
    Object nativeHandle();
}
