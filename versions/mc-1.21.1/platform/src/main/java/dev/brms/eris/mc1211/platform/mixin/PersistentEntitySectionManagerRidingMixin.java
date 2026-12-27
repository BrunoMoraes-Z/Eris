// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import java.util.stream.Stream;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;

/**
 * ADR-062: the rides that come with a chunk. Target: the two methods that add a chunk's entities
 * while the chunk loads. Reason: their stream is lazy, so a passenger is already in the world when
 * it boards, and a plugin asked there that loads a chunk (a teleport does) waits for itself and
 * hangs the server. No mount is asked about while they run.
 */
@Mixin(value = PersistentEntitySectionManager.class, priority = ProtectionMixinPriority.VALUE)
abstract class PersistentEntitySectionManagerRidingMixin {

    @WrapMethod(method = "addWorldGenChunkEntities(Ljava/util/stream/Stream;)V", require = 1)
    private void eris$worldGenEntities(Stream<?> entities, Operation<Void> original) {
        if (RidingMixinSupport.mount() == null && RidingMixinSupport.dismount() == null) {
            original.call(entities);
            return;
        }
        RidingMixinSupport.loadingChunk(1);
        try {
            original.call(entities);
        } finally {
            RidingMixinSupport.loadingChunk(-1);
        }
    }

    @WrapMethod(method = "addLegacyChunkEntities(Ljava/util/stream/Stream;)V", require = 1)
    private void eris$savedEntities(Stream<?> entities, Operation<Void> original) {
        if (RidingMixinSupport.mount() == null && RidingMixinSupport.dismount() == null) {
            original.call(entities);
            return;
        }
        RidingMixinSupport.loadingChunk(1);
        try {
            original.call(entities);
        } finally {
            RidingMixinSupport.loadingChunk(-1);
        }
    }
}
