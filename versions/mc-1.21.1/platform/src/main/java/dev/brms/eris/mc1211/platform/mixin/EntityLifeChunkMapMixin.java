// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import net.minecraft.server.level.ChunkMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071 track A3. Targets: the walks of {@code ChunkMap} over its trackers and players ({@code
 * tick}, {@code move}, {@code addEntity}, {@code removeEntity}). Reason: a tracking handler that
 * spawns, removes or moves an entity would change the maps being iterated, so the questions and the
 * reports are delivered after the walk. Each injection counts one integer.
 */
@Mixin(value = ChunkMap.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityLifeChunkMapMixin {

    @Inject(
            method = {
                "tick()V",
                "move(Lnet/minecraft/server/level/ServerPlayer;)V",
                "addEntity(Lnet/minecraft/world/entity/Entity;)V",
                "removeEntity(Lnet/minecraft/world/entity/Entity;)V"
            },
            at = @At("HEAD"),
            require = 4)
    private void eris$start(CallbackInfo ci) {
        EntityLifeSupport.enter();
    }

    @Inject(
            method = {
                "tick()V",
                "move(Lnet/minecraft/server/level/ServerPlayer;)V",
                "addEntity(Lnet/minecraft/world/entity/Entity;)V",
                "removeEntity(Lnet/minecraft/world/entity/Entity;)V"
            },
            at = @At("RETURN"),
            require = 4)
    private void eris$end(CallbackInfo ci) {
        EntityLifeSupport.exit();
    }
}
