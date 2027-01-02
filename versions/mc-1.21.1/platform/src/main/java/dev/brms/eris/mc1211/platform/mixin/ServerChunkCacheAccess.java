// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Target: the cache of the last chunks of {@code ServerChunkCache}. Reason: while plugins are told
 * that a beacon goes with its chunk (ADR-071 E6), reads of that chunk must answer the departing
 * object instead of loading it again. Server thread only, and cleared right after.
 */
@Mixin(value = ServerChunkCache.class, priority = ProtectionMixinPriority.VALUE)
public interface ServerChunkCacheAccess {

    @Invoker("storeInCache")
    void eris$cache(long pos, ChunkAccess chunk, ChunkStatus status);

    @Invoker("clearCache")
    void eris$clearCache();
}
