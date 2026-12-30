// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalBooleanRef;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.DimensionTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Targets: {@code Entity#changeDimension} and the cross-level branch of {@code
 * Entity#teleportTo(ServerLevel, ...)}. Reason: both check the entity, then take riders off (and
 * {@code changeDimension} sends them on) and only then copy the entity. Plugin handlers run in
 * between; one that removes the entity or moves it elsewhere would leave it, with its contents,
 * twice. Only while plugins run: without them both methods are untouched.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityTravelCopyMixin {

    /**
     * Target: right before the profiler section that copies or moves the entity. An
     * {@code @Inject}, not a wrap of {@code EntityType#create}: a move inside one level creates
     * nothing, and it too must leave a removed entity alone. Riders that already left stay where
     * they arrived.
     */
    @Inject(
            method = "changeDimension",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/util/profiling/ProfilerFiller;push(Ljava/lang/String;)V"),
            cancellable = true,
            require = 1)
    private void eris$stillHere(
            DimensionTransition transition,
            CallbackInfoReturnable<Entity> result,
            @Local(ordinal = 0) ServerLevel from) {
        if (!PlatformHooks.TRAVEL.active()) {
            return;
        }
        Entity self = (Entity) (Object) this;
        if (self.isRemoved() || self.level() != from) {
            result.setReturnValue(null);
        }
    }

    /**
     * Target: the remount of the riders in {@code changeDimension}. Reason: an exit or teleport
     * handler can send a rider to another level than the mount; a ride across levels leaves the
     * rider frozen.
     */
    @WrapOperation(
            method = "changeDimension",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;startRiding(Lnet/minecraft/world/entity/Entity;Z)Z"),
            require = 1)
    private boolean eris$remount(
            Entity rider, Entity mount, boolean force, Operation<Boolean> original) {
        if (PlatformHooks.TRAVEL.active()
                && (rider.isRemoved() || mount.isRemoved() || rider.level() != mount.level())) {
            return false;
        }
        return original.call(rider, mount, force);
    }

    /**
     * Target: the {@code unRide} in {@code teleportTo}. Reason: remember whether the entity was
     * already removed, so only a removal made by a handler during the dismount counts.
     */
    @WrapOperation(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;unRide()V"),
            require = 1)
    private void eris$beforeDismount(
            Entity self,
            Operation<Void> original,
            @Share("eris$removed") LocalBooleanRef removedBefore) {
        if (!PlatformHooks.TRAVEL.active()) {
            original.call(self);
            return;
        }
        removedBefore.set(self.isRemoved());
        original.call(self);
    }

    /**
     * Target: the copy in {@code teleportTo}, after {@code unRide}. Reason: as above; with no copy
     * the game answers {@code false}.
     */
    @WrapOperation(
            method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/EntityType;create(Lnet/minecraft/world/level/Level;)Lnet/minecraft/world/entity/Entity;"),
            require = 1)
    private Entity eris$copyOnce(
            EntityType<?> type,
            Level to,
            Operation<Entity> original,
            @Share("eris$removed") LocalBooleanRef removedBefore) {
        if (PlatformHooks.TRAVEL.active()
                && !removedBefore.get()
                && ((Entity) (Object) this).isRemoved()) {
            return null;
        }
        return original.call(type, to);
    }
}
