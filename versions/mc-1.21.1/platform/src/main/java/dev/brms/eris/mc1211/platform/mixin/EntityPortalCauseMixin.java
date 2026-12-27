// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PortalProcessor;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Entity#handlePortal}, where the game gets the place a portal leads to. Reason: the
 * cause of the {@code PlayerTeleportEvent} that follows (ADR-064, ADR-030).
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityPortalCauseMixin {

    @Shadow public PortalProcessor portalProcess;

    @ModifyExpressionValue(
            method = "handlePortal",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/PortalProcessor;getPortalDestination(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/level/portal/DimensionTransition;"),
            require = 1)
    private DimensionTransition eris$cause(DimensionTransition transition) {
        PortalMixinSupport.Causes hook = PortalMixinSupport.causes();
        if (hook != null && transition != null && portalProcess != null) {
            hook.leaving(
                    (Entity) (Object) this,
                    ((PortalProcessorAccess) portalProcess).eris$portal(),
                    transition);
        }
        return transition;
    }
}
