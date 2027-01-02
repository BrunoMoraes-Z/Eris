// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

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
     * any other thread takes the hop of ADR-022, because the block entity map cannot be copied
     * safely while the game changes it.
     */
    @AnyThread
    List<BlockCoord> blockEntities();

    /**
     * Copies the chunk for reading away from the server thread (ADR-022 Amendment E). A loaded
     * chunk is copied; one that is not loaded but saved fully generated is loaded first; a chunk
     * that was never generated is <em>not</em> generated and the answer is empty, as it is when the
     * world is unloaded or the server stops.
     *
     * <p>The copy itself is always made on the server thread, so it is consistent. On that thread
     * the call loads synchronously, as {@link WorldBridge#chunk} does. Any other thread waits for
     * the server thread without a time limit (ADR-022 Amendment F) and a missing chunk is loaded
     * without blocking the tick.
     *
     * @param heightMap copy the {@code MOTION_BLOCKING} height map
     * @param biomes copy the biomes (needed for the temperature too)
     * @param light copy sky and block light, about as much memory as the blocks of a plain chunk
     */
    @AnyThread
    Optional<ChunkCapture> capture(boolean heightMap, boolean biomes, boolean light);

    /**
     * The live {@code LevelChunk}; {@code null} when not loaded. CraftBukkit layer and platform
     * only.
     */
    @MainThread
    Object nativeHandle();

    // --- ADR-072: silent defaults, so that a call without an implementation does no harm ---------

    /** How long players have been in the chunk, in ticks; 0 when it is not loaded. */
    @MainThread
    default long inhabitedTime() {
        return 0;
    }

    /** Sets {@link #inhabitedTime()}; does nothing when the chunk is not loaded. */
    @MainThread
    default void setInhabitedTime(long ticks) {}

    /**
     * The data plugins stored on the chunk, in the form of {@link EntityBridge#persistentData}. It
     * is saved in the chunk as Paper does, under the key {@code ChunkBukkitValues}, also by a
     * server that has no plugins at the time. Empty when the chunk is not loaded; the binding loads
     * it.
     */
    @MainThread
    default byte[] persistentData() {
        return new byte[0];
    }

    /**
     * Replaces {@link #persistentData()} and marks the chunk to be saved.
     *
     * @return {@code false} when the chunk is not loaded and nothing was written
     * @throws IllegalArgumentException when the bytes are null or not one valid compound
     */
    @MainThread
    default boolean setPersistentData(byte[] nbt) {
        return false;
    }

    /**
     * How much of the chunk ticks, the enum name of the game's {@code FullChunkStatus}: {@code
     * INACCESSIBLE} (also when it is not loaded), {@code FULL}, {@code BLOCK_TICKING} or {@code
     * ENTITY_TICKING}.
     */
    @MainThread
    default String status() {
        return "INACCESSIBLE";
    }

    /** Whether the palettes of the chunk may hold the state; {@code false} when not loaded. */
    @MainThread
    default boolean mayContainState(String state) {
        return false;
    }

    /** Whether the chunk holds the biome somewhere; {@code false} when not loaded. */
    @MainThread
    default boolean mayContainBiome(String biomeKey) {
        return false;
    }
}
