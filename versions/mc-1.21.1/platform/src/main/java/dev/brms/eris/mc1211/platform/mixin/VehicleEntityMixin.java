// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.VehicleMixinSupport;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * ADR-062: a boat, a minecart or a mod's vehicle taking damage and breaking ({@code
 * VehicleDamageEvent}, {@code VehicleDestroyEvent}). The sites are in {@code VehicleEntity#hurt},
 * which the game's and the mods' vehicles reach through {@code super.hurt}; their own {@code
 * destroy} overrides (chest boats, container carts, TNT carts) are behind the refused call.
 */
@Mixin(value = VehicleEntity.class, priority = ProtectionMixinPriority.VALUE)
abstract class VehicleEntityMixin {

    /** The amount a plugin chose, between the two hooks of one {@code hurt}; no allocation. */
    @Unique private float eris$amount;

    @Unique private boolean eris$amountPending;

    /**
     * Target: the invulnerability test of {@code hurt}. Reason: answering "invulnerable" is the
     * game's own way to leave the vehicle untouched, after every mod's say (NeoForge's
     * invulnerability event included).
     */
    @ModifyExpressionValue(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/vehicle/VehicleEntity;isInvulnerableTo(Lnet/minecraft/world/damagesource/DamageSource;)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$vehicleDamage(
            boolean invulnerable,
            @Local(argsOnly = true) DamageSource source,
            @Local(argsOnly = true) float amount) {
        VehicleMixinSupport.Damage handler = VehicleMixinSupport.damage();
        if (handler == null || invulnerable) {
            return invulnerable;
        }
        float chosen =
                VehicleMixinSupport.damage(handler, (VehicleEntity) (Object) this, source, amount);
        if (Float.isNaN(chosen)) {
            return true;
        }
        // Always written, so that a hit another mod cut short leaves nothing for the next one.
        eris$amount = chosen;
        eris$amountPending = chosen != amount;
        return false;
    }

    /**
     * Target: the {@code amount} argument before the first write of {@code hurt}. Reason: applies
     * the damage a plugin edited.
     */
    @ModifyVariable(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/vehicle/VehicleEntity;setHurtDir(I)V"),
            argsOnly = true,
            require = 1)
    private float eris$vehicleAmount(float amount) {
        if (!eris$amountPending) {
            return amount;
        }
        eris$amountPending = false;
        return eris$amount;
    }

    /** Target: the creative {@code discard} of {@code hurt}. Reason: keeps a refused vehicle. */
    @WrapWithCondition(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/vehicle/VehicleEntity;discard()V"),
            require = 1)
    private boolean eris$vehicleDiscard(
            VehicleEntity vehicle, @Local(argsOnly = true) DamageSource source) {
        return eris$vehicleBreaks(vehicle, source);
    }

    /**
     * Target: the {@code destroy} call of {@code hurt}. Reason: keeps a refused vehicle before
     * anything drops, a subclass's contents included.
     */
    @WrapWithCondition(
            method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/vehicle/VehicleEntity;destroy(Lnet/minecraft/world/damagesource/DamageSource;)V"),
            require = 1)
    private boolean eris$vehicleDestroy(VehicleEntity vehicle, DamageSource source) {
        return eris$vehicleBreaks(vehicle, source);
    }

    @Unique
    private static boolean eris$vehicleBreaks(VehicleEntity vehicle, DamageSource source) {
        VehicleMixinSupport.Destroy handler = VehicleMixinSupport.destroy();
        if (handler == null
                || !VehicleMixinSupport.destroyRefused(handler, vehicle, source.getEntity())) {
            return true;
        }
        if (!vehicle.isRemoved()) {
            // As Paper: just below the point where it breaks.
            vehicle.setDamage(40.0F);
        }
        return false;
    }
}
