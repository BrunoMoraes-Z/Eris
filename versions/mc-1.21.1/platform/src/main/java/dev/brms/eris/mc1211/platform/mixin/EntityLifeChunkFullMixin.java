// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import java.util.function.Supplier;
import net.minecraft.world.level.chunk.status.ChunkStatusTasks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/**
 * ADR-071 track A3. Target: the task {@code ChunkStatusTasks#full} hands to the main thread.
 * Reason: it loads the block entities, posts NeoForge's {@code ChunkEvent.Load} and adds the
 * chunk's entities; a mod that adds, removes, strikes or mounts an entity there would have plugins
 * asked inside the chunk system, where a handler that loads a chunk hangs the server. This is the
 * guard of the whole promotion: entity life reports and tracking wait, and the spawn, lightning and
 * mount hooks ask nothing while it runs. The task's lambda has no stable name, so the supplier is
 * wrapped where it is handed over. One small object a promotion.
 */
@Mixin(value = ChunkStatusTasks.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityLifeChunkFullMixin {

    @ModifyArg(
            method = "full",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Ljava/util/concurrent/CompletableFuture;supplyAsync(Ljava/util/function/Supplier;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;"),
            index = 0,
            require = 1)
    private static Supplier<Object> eris$promotion(Supplier<Object> promotion) {
        return () -> {
            boolean counted = EntityLifeSupport.enterLoading();
            try {
                return promotion.get();
            } finally {
                if (counted) {
                    EntityLifeSupport.exitLoading();
                }
            }
        };
    }
}
