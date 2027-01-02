// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.BeaconMixinSupport;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071 E6. Target: {@code storeInCache} and {@code clearCache}, the two writers of the cache of
 * the last chunks. Reason: while plugins are told that a beacon goes with its chunk, every read of
 * that chunk must answer the departing object instead of loading it again, whatever else the
 * handler reads or loads. The pinned chunk takes the last entry again after each write. Without a
 * pin, one field read on a cache miss or clear. Server thread only, as the cache itself.
 */
@Mixin(value = ServerChunkCache.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerChunkCachePinMixin implements BeaconMixinSupport.Pinning {

    @Shadow @Final private long[] lastChunkPos;
    @Shadow @Final private ChunkStatus[] lastChunkStatus;
    @Shadow @Final private ChunkAccess[] lastChunk;

    @Unique private ChunkAccess eris$pinned;

    @Shadow
    private void clearCache() {}

    @Override
    public ChunkAccess eris$pin(ChunkAccess chunk) {
        ChunkAccess previous = this.eris$pinned;
        this.eris$pinned = chunk;
        // Without a chunk the entry goes, so that nothing answers it afterwards.
        this.clearCache();
        return previous;
    }

    @Inject(method = "storeInCache", at = @At("TAIL"), require = 1)
    private void eris$stored(CallbackInfo info) {
        this.eris$keep();
    }

    @Inject(method = "clearCache", at = @At("TAIL"), require = 1)
    private void eris$cleared(CallbackInfo info) {
        this.eris$keep();
    }

    @Unique
    private void eris$keep() {
        ChunkAccess pinned = this.eris$pinned;
        if (pinned != null) {
            int last = this.lastChunk.length - 1;
            this.lastChunkPos[last] = pinned.getPos().toLong();
            this.lastChunkStatus[last] = ChunkStatus.FULL;
            this.lastChunk[last] = pinned;
        }
    }
}
