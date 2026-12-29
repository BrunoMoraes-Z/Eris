// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.brms.eris.mc1211.platform.ChunkMixinSupport;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-070 track K. Target: {@code hasChunk}. Reason: a block entity that changes while plugins are
 * asked about the chunk's unload marks the chunk unsaved only if {@code hasChunkAt} says the chunk
 * exists; the dropped ticket level says no, and the change would not be saved.
 */
@Mixin(value = ServerChunkCache.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerChunkCacheOfferMixin {

    @Shadow @Final ServerLevel level;

    @ModifyReturnValue(method = "hasChunk(II)Z", at = @At("RETURN"), require = 1)
    private boolean eris$offered(boolean has, int x, int z) {
        return has || ChunkMixinSupport.offered(level, ChunkPos.asLong(x, z)) != null;
    }
}
