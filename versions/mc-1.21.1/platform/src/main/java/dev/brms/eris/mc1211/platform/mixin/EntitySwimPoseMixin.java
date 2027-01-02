// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import dev.brms.eris.mc1211.platform.MobMovementMixinSupport;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-071 E2: {@code EntityToggleSwimEvent} and {@code EntityPoseChangeEvent}. Both sites run for
 * every entity every tick: they only wrap the write and leave at once without a listener or a
 * change.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntitySwimPoseMixin {

    @Shadow
    public abstract boolean isSwimming();

    @Shadow
    public abstract Pose getPose();

    /** Target: the flag write of {@code Entity#setSwimming}. Reason: swimming starts or stops. */
    @WrapWithCondition(
            method = "setSwimming",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;setSharedFlag(IZ)V"),
            require = 1)
    private boolean eris$swim(Entity self, int flag, boolean on) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.swim();
        return handler == null
                || !(self instanceof LivingEntity living)
                || isSwimming() == on
                || handler.swim(living, on);
    }

    /**
     * Target: the data write of {@code Entity#setPose}. Reason: the pose changes. The event cannot
     * be refused: the condition always holds.
     */
    @WrapWithCondition(
            method = "setPose",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/network/syncher/SynchedEntityData;set(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V"),
            require = 1)
    private boolean eris$pose(
            SynchedEntityData data, EntityDataAccessor<Object> key, Object value) {
        MobMovementMixinSupport.Handler handler = MobMovementMixinSupport.pose();
        if (handler != null && value != getPose()) {
            handler.pose((Entity) (Object) this, (Pose) value);
        }
        return true;
    }
}
