// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.ItemMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-044: an entity that only changes dimension is no spawn. {@code EntityJoinLevelEvent} cannot
 * tell it from a new entity, and a plugin's cancel would destroy the traveller.
 */
@Mixin(value = ServerLevel.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerLevelTravelMixin {

    /**
     * Target: the head of {@code addDuringTeleport}, the way every entity that changes dimension
     * enters the new level. Reason: note it before the join event of the same call.
     */
    @Inject(
            method = "addDuringTeleport(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"),
            require = 1)
    private void eris$travel(Entity entity, CallbackInfo ci) {
        ItemMixinSupport.Travel handler = ItemMixinSupport.travel();
        if (handler != null) {
            handler.travelling(entity);
        }
    }
}
