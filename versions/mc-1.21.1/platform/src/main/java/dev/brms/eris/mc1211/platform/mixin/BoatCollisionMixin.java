// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.VehicleMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-070: a boat meeting an entity ({@code VehicleEntityCollisionEvent}). */
@Mixin(value = Boat.class, priority = ProtectionMixinPriority.VALUE)
abstract class BoatCollisionMixin {

    /**
     * Target: the two {@code super.push} calls of {@code Boat#push}, after its height tests.
     * Reason: asked where Paper asks, only for a real contact; a refusal moves neither.
     */
    @WrapWithCondition(
            method = "push(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/vehicle/VehicleEntity;push(Lnet/minecraft/world/entity/Entity;)V"),
            require = 2)
    private boolean eris$push(VehicleEntity boat, Entity other) {
        VehicleMixinSupport.HitEntity handler = VehicleMixinSupport.hitEntity();
        return handler == null
                || boat.isPassengerOfSameVehicle(other)
                || !VehicleMixinSupport.collisionRefused(handler, boat, other);
    }
}
