// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import java.util.stream.Stream;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;

/**
 * ADR-062 and ADR-044: what comes with a chunk. Target: the two methods that add a chunk's entities
 * while the chunk loads, both inside the chunk's FULL task. Reason: a plugin asked there that loads
 * a chunk (a teleport does) waits for itself and hangs the server, because the chunk queue is not
 * re-entrant. No mount or dismount is asked about while they run, and no spawn or lightning strike
 * either. The load is counted whatever the plugins listen to: each hook switches on its own.
 */
@Mixin(value = PersistentEntitySectionManager.class, priority = ProtectionMixinPriority.VALUE)
abstract class PersistentEntitySectionManagerRidingMixin {

    @WrapMethod(method = "addWorldGenChunkEntities(Ljava/util/stream/Stream;)V", require = 1)
    private void eris$worldGenEntities(Stream<?> entities, Operation<Void> original) {
        boolean counted = RidingMixinSupport.onServerThread();
        if (counted) {
            RidingMixinSupport.loadingChunk(1);
        }
        try {
            original.call(entities);
        } finally {
            if (counted) {
                RidingMixinSupport.loadingChunk(-1);
            }
        }
    }

    @WrapMethod(method = "addLegacyChunkEntities(Ljava/util/stream/Stream;)V", require = 1)
    private void eris$savedEntities(Stream<?> entities, Operation<Void> original) {
        boolean counted = RidingMixinSupport.onServerThread();
        if (counted) {
            RidingMixinSupport.loadingChunk(1);
        }
        try {
            original.call(entities);
        } finally {
            if (counted) {
                RidingMixinSupport.loadingChunk(-1);
            }
        }
    }
}
