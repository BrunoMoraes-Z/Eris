// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.BeaconMixinSupport;
import dev.brms.eris.mc1211.platform.ChunkMixinSupport;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import java.util.List;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-070 track K. Targets: in the lambda of {@code scheduleUnload}, the {@code
 * pendingUnloads.remove} that decides the unload, and {@code getVisibleChunkIfPresent}. Reason:
 * {@code ChunkUnloadEvent} must be asked while the holder can still be taken back. NeoForge's
 * {@code ChunkEvent.Unload} comes after the holder left and before the save, so a plugin loading
 * the chunk there would read the old file (lost or copied items). While asked, the holder stays
 * findable.
 *
 * <p>The beacons of the chunk are told off at the same point (ADR-071 E6), after the chunk
 * listeners and with the chunk offered, so what their handler changes is saved, and a ticket it
 * adds takes the holder back instead of loading the old file.
 *
 * <p>Also the lambda's call of {@code scheduleUnload}, which queues it again while the holder is
 * not ready. A handler that reads a neighbour revives a holder whose unload is queued, a generation
 * task claims it, and the full save, which drains the queue until it is empty, would queue it
 * forever. A holder that left {@code pendingUnloads} is not queued again: its lambda could remove
 * nothing, and the next drop queues a new one. A beacon listener counts as a chunk listener here.
 */
@Mixin(value = ChunkMap.class, priority = ProtectionMixinPriority.VALUE)
abstract class ChunkMapUnloadMixin {

    @Shadow @Final ServerLevel level;
    @Shadow @Final private Long2ObjectLinkedOpenHashMap<ChunkHolder> pendingUnloads;

    /**
     * Set once a chunk listener was seen, and kept: a handler may close its own subscription after
     * it revived a chunk. Never set without plugins, so the queue behaves as the game's.
     */
    @Unique private boolean eris$listened;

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
        BeaconMixinSupport.Toggle beacons = BeaconMixinSupport.toggle();
        if (handler == null && beacons == null || pending.get(pos) != holder) {
            return original.call(pending, pos, holder);
        }
        eris$listened = true;
        boolean asked = handler != null && handler.unloading(level, pos, (ChunkHolder) holder);
        // Not when a chunk listener took the holder back: its beacons stay.
        List<BeaconMixinSupport.Leaving> told =
                beacons != null && pending.get(pos) == holder
                        ? beacons.unloading(level, (ChunkHolder) holder)
                        : List.of();
        boolean removed = original.call(pending, pos, holder);
        if (!removed) {
            told.forEach(BeaconMixinSupport.Leaving::eris$kept);
        }
        if (handler != null) {
            handler.unloadDone(level, pos, (ChunkHolder) holder, removed, asked);
        }
        return removed;
    }

    @WrapWithCondition(
            method = "lambda$scheduleUnload$12(Lnet/minecraft/server/level/ChunkHolder;J)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ChunkMap;scheduleUnload(JLnet/minecraft/server/level/ChunkHolder;)V"),
            require = 1)
    private boolean eris$queueAgain(ChunkMap map, long pos, ChunkHolder holder) {
        if (ChunkMixinSupport.handler() != null || BeaconMixinSupport.toggle() != null) {
            eris$listened = true;
        }
        return !eris$listened || pendingUnloads.get(pos) == holder;
    }

    @ModifyReturnValue(
            method = "getVisibleChunkIfPresent(J)Lnet/minecraft/server/level/ChunkHolder;",
            at = @At("RETURN"),
            require = 1)
    private ChunkHolder eris$offered(ChunkHolder found, long pos) {
        return found != null ? found : ChunkMixinSupport.offered(level, pos);
    }
}
