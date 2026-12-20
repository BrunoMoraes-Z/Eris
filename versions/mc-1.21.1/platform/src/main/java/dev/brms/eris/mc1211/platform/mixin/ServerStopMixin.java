// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import java.util.function.BooleanSupplier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code ServerChunkCache#tick(BooleanSupplier, boolean)} call in the "Saving worlds"
 * loop of {@code MinecraftServer#stopServer}. Reason: that loop never finishes when a chunk request
 * (generation) is still running at stop, for two reasons that are both in vanilla:
 *
 * <ol>
 *   <li>The loop passes {@code () -> true} as the time budget, so {@code ChunkMap#processUnloads}
 *       drains {@code unloadQueue} without a bound. {@code ChunkMap#scheduleUnload} puts its own
 *       task back on that queue while its holder is not ready for saving, so one holder that still
 *       has a generation reference makes the drain spin forever.
 *   <li>The tasks that would release that reference (the chunk system's main-thread mailbox, the
 *       light engine) are polled by {@code MinecraftServer#pollTask} only while {@code haveTime()}
 *       holds, i.e. for 1 ms after the loop set {@code nextTickTimeNanos}, before the {@code tick}
 *       call. Once {@code tick} took longer, {@code waitUntilNextTick} runs none of them, so the
 *       reference is never released even if the drain were bounded.
 * </ol>
 *
 * The handler gives the call a time budget (50 ms of vanilla's "always has time"), then runs the
 * chunk system's own queued tasks through the public {@code ServerChunkCache#pollTask} for at most
 * the same time. Work that fits in the budget behaves as in vanilla, so a normal stop is unchanged;
 * the hook is on the stop path only and never runs per tick. It does not depend on plugins, because
 * the state it guards against is a property of the chunk system (it was found by a plugin test that
 * stops the server right after chunk requests).
 */
@Mixin(value = MinecraftServer.class, priority = 1000)
abstract class ServerStopMixin {

    /** How long one call of the stop loop may drain unloads before the server runs its tasks. */
    private static final long SLICE_MILLIS = 50;

    @WrapOperation(
            method = "stopServer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerChunkCache;tick(Ljava/util/function/BooleanSupplier;Z)V"),
            require = 1)
    private void eris$boundedUnloadDrain(
            ServerChunkCache cache,
            BooleanSupplier haveTime,
            boolean tickChunks,
            Operation<Void> original) {
        long deadline = System.nanoTime() + SLICE_MILLIS * 1_000_000L;
        original.call(
                cache,
                (BooleanSupplier) () -> haveTime.getAsBoolean() && System.nanoTime() - deadline < 0,
                tickChunks);
        long pollDeadline = System.nanoTime() + SLICE_MILLIS * 1_000_000L;
        while (System.nanoTime() - pollDeadline < 0 && cache.pollTask()) {
            // Runs the chunk system's queued tasks, which pollTask of the server skips here.
        }
    }
}
