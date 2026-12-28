// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.ChunkMixinSupport;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-070 track K. Targets: in the lambda of {@code scheduleUnload}, the {@code
 * pendingUnloads.remove} that decides the unload, and {@code getVisibleChunkIfPresent}. Reason:
 * {@code ChunkUnloadEvent} must be asked while the holder can still be taken back. NeoForge's
 * {@code ChunkEvent.Unload} comes after the holder left and before the save, so a plugin loading
 * the chunk there would read the old file (lost or copied items). While asked, the holder stays
 * findable.
 */
@Mixin(value = ChunkMap.class, priority = ProtectionMixinPriority.VALUE)
abstract class ChunkMapUnloadMixin {

    @Shadow @Final ServerLevel level;

    @WrapOperation(
            method = "lambda$scheduleUnload$12(Lnet/minecraft/server/level/ChunkHolder;J)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lit/unimi/dsi/fastutil/longs/Long2ObjectLinkedOpenHashMap;remove(JLjava/lang/Object;)Z"),
            require = 1)
    private boolean eris$unload(
            Long2ObjectLinkedOpenHashMap<ChunkHolder> pending,
            long pos,
            Object holder,
            Operation<Boolean> original) {
        ChunkMixinSupport.Handler handler = ChunkMixinSupport.handler();
        if (handler == null || pending.get(pos) != holder) {
            return original.call(pending, pos, holder);
        }
        boolean asked = handler.unloading(level, pos, (ChunkHolder) holder);
        boolean removed = original.call(pending, pos, holder);
        handler.unloadDone(level, pos, (ChunkHolder) holder, removed, asked);
        return removed;
    }

    @ModifyReturnValue(
            method = "getVisibleChunkIfPresent(J)Lnet/minecraft/server/level/ChunkHolder;",
            at = @At("RETURN"),
            require = 1)
    private ChunkHolder eris$offered(ChunkHolder found, long pos) {
        return found != null ? found : ChunkMixinSupport.offered(level, pos);
    }
}
