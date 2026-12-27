// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.PortalProcessor;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Portal;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code Entity#handlePortal}, where the game gets the place a portal leads to, one site
 * for every portal that uses the game's {@code Portal} path. Reason: {@code PlayerPortalEvent} and
 * {@code EntityPortalEvent} of a mod's portal (ADR-064 section 4), and the cause of the {@code
 * PlayerTeleportEvent} that follows any portal (ADR-030).
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityPortalMixin {

    private static final String DESTINATION =
            "Lnet/minecraft/world/entity/PortalProcessor;getPortalDestination(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/world/level/portal/DimensionTransition;";

    @Shadow public PortalProcessor portalProcess;

    /** Target: just before the portal is asked. Reason: to see whether its own hook asks. */
    @Inject(method = "handlePortal", at = @At(value = "INVOKE", target = DESTINATION), require = 1)
    private void eris$asking(CallbackInfo ci) {
        if (PortalMixinSupport.portals() != null) {
            PortalMixinSupport.asked(false);
        }
    }

    @ModifyExpressionValue(
            method = "handlePortal",
            at = @At(value = "INVOKE", target = DESTINATION),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private DimensionTransition eris$leaving(DimensionTransition transition) {
        if (transition == null || portalProcess == null) {
            return transition;
        }
        Entity self = (Entity) (Object) this;
        PortalMixinSupport.Portals portals = PortalMixinSupport.portals();
        // The vanilla blocks have hooks of their own, and a player leaving the End fires none.
        if (portals != null
                && !PortalMixinSupport.asked()
                && self.level() instanceof ServerLevel level
                && !portalProcess.isSamePortal((Portal) Blocks.NETHER_PORTAL)
                && !portalProcess.isSamePortal((Portal) Blocks.END_PORTAL)
                && !portalProcess.isSamePortal((Portal) Blocks.END_GATEWAY)) {
            PortalMixinSupport.ModTravel travel = portals.mod(self, level, transition);
            // Asked: the teleport that follows has the same cause, the unknown one.
            if (travel != null) {
                return travel.transition();
            }
        }
        PortalMixinSupport.Causes causes = PortalMixinSupport.causes();
        if (causes != null) {
            causes.leaving(self, ((PortalProcessorAccess) portalProcess).eris$portal(), transition);
        }
        return transition;
    }
}
