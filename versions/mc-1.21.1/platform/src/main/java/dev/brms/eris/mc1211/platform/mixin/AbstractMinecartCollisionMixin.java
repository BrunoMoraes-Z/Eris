// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.VehicleMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-070: a minecart meeting an entity ({@code VehicleEntityCollisionEvent}), at the places Paper
 * asks: {@code AbstractMinecart#push} after its own tests, and in the cart's tick before it takes
 * an entity on or is pushed by one. While a mod registers NeoForge's collision handler, which is
 * one for all carts, the direct push is not asked about; the tick still is.
 */
@Mixin(value = AbstractMinecart.class, priority = ProtectionMixinPriority.VALUE)
abstract class AbstractMinecartCollisionMixin {

    /**
     * Target: the {@code hasPassenger} test of {@code push}, the last one before the two move each
     * other. Reason: answering "a passenger" is the game's own way to leave both alone.
     */
    @ModifyExpressionValue(
            method = "push(Lnet/minecraft/world/entity/Entity;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/vehicle/AbstractMinecart;hasPassenger(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$push(boolean passenger, @Local(argsOnly = true) Entity other) {
        VehicleMixinSupport.HitEntity handler = VehicleMixinSupport.hitEntity();
        if (handler == null || passenger) {
            return passenger;
        }
        return VehicleMixinSupport.collisionRefused(
                handler, (AbstractMinecart) (Object) this, other);
    }

    /**
     * Target: the {@code startRiding} of {@code tick}, a moving cart taking an entity on. Reason:
     * Paper asks first, and a refused entity neither boards nor is pushed.
     */
    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;startRiding(Lnet/minecraft/world/entity/Entity;)Z"),
            require = 1)
    private boolean eris$board(Entity other, Entity cart, Operation<Boolean> original) {
        VehicleMixinSupport.HitEntity handler = VehicleMixinSupport.hitEntity();
        if (handler != null && VehicleMixinSupport.collisionRefused(handler, cart, other)) {
            return false;
        }
        return original.call(other, cart);
    }

    /**
     * Target: the two {@code push(this)} calls of {@code tick}, where the other entity pushes the
     * cart. Reason: the question of the cart's tick. It covers the push that follows, so that cart
     * against cart is asked about once.
     */
    @WrapOperation(
            method = "tick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;push(Lnet/minecraft/world/entity/Entity;)V"),
            require = 2)
    private void eris$pushedBy(Entity other, Entity cart, Operation<Void> original) {
        VehicleMixinSupport.HitEntity handler = VehicleMixinSupport.hitEntity();
        if (handler == null || !(cart.level() instanceof net.minecraft.server.level.ServerLevel)) {
            original.call(other, cart);
            return;
        }
        if (!cart.isPassengerOfSameVehicle(other)
                && VehicleMixinSupport.collisionRefused(handler, cart, other)) {
            return;
        }
        VehicleMixinSupport.beginAsked();
        try {
            original.call(other, cart);
        } finally {
            VehicleMixinSupport.endAsked();
        }
    }
}
