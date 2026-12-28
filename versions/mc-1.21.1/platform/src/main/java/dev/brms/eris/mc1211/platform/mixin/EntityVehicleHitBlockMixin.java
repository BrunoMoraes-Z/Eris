// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.VehicleMixinSupport;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * ADR-070: a vehicle stopped by a block ({@code VehicleBlockCollisionEvent}). Every entity passes
 * {@code Entity#move}; without a listener each of the two hooks is one field read.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityVehicleHitBlockMixin {

    /** The movement asked of the vehicle, between the two hooks of one {@code move}. */
    @Unique private Vec3 eris$asked;

    /**
     * Target: the {@code movement} argument at the head of {@code move}. Reason: the event reports
     * the movement as it was asked for, before pistons, cobwebs and ledges change it.
     */
    @ModifyVariable(
            method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
            at = @At("HEAD"),
            argsOnly = true,
            require = 1)
    private Vec3 eris$movement(Vec3 movement) {
        if (VehicleMixinSupport.hitBlock() != null && (Object) this instanceof VehicleEntity) {
            eris$asked = movement;
        }
        return movement;
    }

    /**
     * Target: the {@code getMovementEmission} call of {@code move}, after the block below reacted
     * to the movement. Reason: the first call every vehicle that moved passes once, past the point
     * where Paper fires the event.
     */
    @ModifyExpressionValue(
            method = "move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;getMovementEmission()Lnet/minecraft/world/entity/Entity$MovementEmission;"),
            require = 1)
    private Entity.MovementEmission eris$hitBlock(
            Entity.MovementEmission emission,
            @Local(argsOnly = true) Vec3 wanted,
            @Local(ordinal = 1) Vec3 collided) {
        Entity entity = (Entity) (Object) this;
        VehicleMixinSupport.HitBlock handler = VehicleMixinSupport.hitBlock();
        if (handler != null && entity.horizontalCollision && entity instanceof VehicleEntity) {
            Vec3 asked = eris$asked;
            VehicleMixinSupport.hitBlock(
                    handler, entity, asked == null ? wanted : asked, wanted, collided);
        }
        return emission;
    }
}
