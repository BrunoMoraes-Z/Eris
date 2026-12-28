// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Hook points of chunks, the entities of chunks and chunk packets (ADR-070), reached through {@link
 * WorldHooks#chunks()}. All fire on the main thread.
 */
public interface ChunkHooks {

    /** A chunk was loaded; delivered later than the load itself. */
    @AnyThread
    default HookPoint<ChunkLoaded> load() {
        return HookPoint.none();
    }

    /** A chunk is about to be unloaded. */
    @AnyThread
    default HookPoint<ChunkUnloading> unload() {
        return HookPoint.none();
    }

    /** The entities of a chunk were loaded. */
    @AnyThread
    default HookPoint<ChunkEntities> entitiesLoad() {
        return HookPoint.none();
    }

    /** The entities of a chunk are about to be unloaded. */
    @AnyThread
    default HookPoint<ChunkEntities> entitiesUnload() {
        return HookPoint.none();
    }

    /** A chunk was sent to a player, or dropped from his client. */
    @AnyThread
    default HookPoint<PlayerChunk> playerChunk() {
        return HookPoint.none();
    }

    /** The instance without any event. */
    @AnyThread
    static ChunkHooks none() {
        return new ChunkHooks() {};
    }
}
