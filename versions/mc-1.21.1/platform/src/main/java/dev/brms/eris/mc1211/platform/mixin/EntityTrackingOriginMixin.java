// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.EntityLifeSupport;
import dev.brms.eris.mc1211.platform.EntityOriginData;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code ServerLevel$EntityCallbacks#onTrackingStart}. Reason: Paper sets an entity's
 * origin when it starts being tracked, players included (ADR-051); NeoForge's {@code
 * EntityJoinLevelEvent} fires before that, also for a join a later listener cancels and not at the
 * same moment for loaded chunks. No Mixin of the test pack targets this class. It returns at once
 * without plugins.
 */
@Mixin(
        targets = "net.minecraft.server.level.ServerLevel$EntityCallbacks",
        priority = ProtectionMixinPriority.VALUE)
abstract class EntityTrackingOriginMixin {

    @Inject(
            method = "onTrackingStart(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("TAIL"),
            require = 1)
    private void eris$recordOrigin(Entity entity, CallbackInfo ci) {
        EntityOriginData.record(entity);
        // ADR-071: after the origin, which Paper sets before its EntityAddToWorldEvent.
        EntityLifeSupport.added(entity);
    }
}
