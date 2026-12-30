// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.PortalMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.portal.DimensionTransition;
import net.neoforged.neoforge.common.CommonHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code Entity#changeDimension}, which every entity that is no player ends a portal in.
 * Reason: {@code EntityTeleportEndGatewayEvent} and {@code EntityPortalExitEvent} (ADR-071). Asked
 * after the travel event of NeoForge and before a passenger is taken off, so that a refusal changes
 * nothing; the game's own check of a removed entity follows.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityTransitMixin {

    @ModifyExpressionValue(
            method = "changeDimension",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/CommonHooks;onTravelToDimension(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/resources/ResourceKey;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$transit(
            boolean allowed, @Local(argsOnly = true) LocalRef<DimensionTransition> argument) {
        PortalMixinSupport.Transit gateway = PortalMixinSupport.gateway();
        PortalMixinSupport.Transit exit = PortalMixinSupport.exit();
        if (gateway == null && exit == null) {
            return allowed;
        }
        Entity self = (Entity) (Object) this;
        if (!allowed
                || self.isRemoved()
                || !(self.level() instanceof ServerLevel from)
                || !from.getServer().isSameThread()) {
            return allowed;
        }
        DimensionTransition original = argument.get();
        DimensionTransition next = original;
        if (gateway != null) {
            next = gateway.transit(self, next);
        }
        // A handler that removed the entity has nothing left to be asked about.
        if (exit != null && next != null && !self.isRemoved()) {
            next = exit.transit(self, next);
        }
        if (next == null) {
            return false;
        }
        if (next != original) {
            ServerLevel arrival = next.newLevel();
            // Another dimension than the one everyone agreed to is asked about again.
            if (arrival != original.newLevel()
                    && arrival != from
                    && (!from.getServer().isLevelEnabled(arrival)
                            || !self.canChangeDimensions(from, arrival)
                            || !CommonHooks.onTravelToDimension(self, arrival.dimension()))) {
                return false;
            }
            argument.set(next);
        }
        return true;
    }
}
