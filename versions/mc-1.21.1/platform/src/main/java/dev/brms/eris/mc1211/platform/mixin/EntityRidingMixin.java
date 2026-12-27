// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.RidingGuard;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * ADR-062 section 3: mounting and dismounting ({@code VehicleEnterEvent}, {@code EntityMountEvent},
 * {@code VehicleExitEvent}, {@code EntityDismountEvent}). NeoForge's {@code EntityMountEvent} is
 * posted before the game's own conditions, so a listener would report rides that never start: these
 * hooks take the result of the call that posts it, after every mod had its say.
 */
@Mixin(value = Entity.class, priority = ProtectionMixinPriority.VALUE)
abstract class EntityRidingMixin implements RidingGuard {

    @Shadow private Entity vehicle;

    @Shadow
    protected abstract boolean canRide(Entity vehicle);

    @Shadow
    protected abstract boolean canAddPassenger(Entity passenger);

    @Unique private int eris$forced;
    @Unique private boolean eris$dismounting;
    // The tick of the last honoured refusal, plus one so that 0 means none, the player packet it
    // came after, and how many that tick and packet had.
    @Unique private int eris$refusedTick;
    @Unique private int eris$refusedPacket;
    @Unique private int eris$refusals;

    @Override
    public void eris$forcedExit(int delta) {
        eris$forced += delta;
    }

    @Override
    public boolean eris$exitForced() {
        return eris$forced > 0;
    }

    @Override
    public void eris$dismounting(boolean value) {
        eris$dismounting = value;
    }

    @Override
    public boolean eris$dismounting() {
        return eris$dismounting;
    }

    @Override
    public void eris$refused(int tick, int packet) {
        if (eris$refusedTick != tick + 1 || eris$refusedPacket != packet) {
            eris$refusedTick = tick + 1;
            eris$refusedPacket = packet;
            eris$refusals = 0;
        }
        eris$refusals++;
    }

    @Override
    public int eris$refusals(int tick, int packet) {
        return eris$refusedTick == tick + 1 && eris$refusedPacket == packet ? eris$refusals : 0;
    }

    @Override
    public boolean eris$refusedIn(int tick) {
        return eris$refusedTick == tick + 1;
    }

    /**
     * Target: the {@code canMountEntity} call of {@code startRiding}. Reason: answering false is
     * the game's own way to not start a ride, before the rider leaves what it rides. The game's
     * other conditions are tested first, so plugins hear only of rides that would start.
     */
    @ModifyExpressionValue(
            method = "startRiding(Lnet/minecraft/world/entity/Entity;Z)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/event/EventHooks;canMountEntity(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Z)Z"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private boolean eris$mount(
            boolean allowed,
            @Local(argsOnly = true) Entity target,
            @Local(argsOnly = true) boolean force) {
        // A rider whose dismount handlers run may mount nothing: it would ride twice. Nor may
        // what carries it board it: that would be a loop.
        if (!allowed
                || eris$dismounting
                || RidingMixinSupport.boardsOwnPassenger((Entity) (Object) this, target)) {
            return false;
        }
        RidingMixinSupport.Mount handler = RidingMixinSupport.mount();
        if (handler == null) {
            return true;
        }
        Entity self = (Entity) (Object) this;
        if (!RidingMixinSupport.asks(self)
                || !(force
                        || canRide(target)
                                && ((EntityRidingMixin) (Object) target).canAddPassenger(self))) {
            return true;
        }
        return !RidingMixinSupport.mountRefused(handler, self, target)
                && (force || ((EntityRidingMixin) (Object) target).canAddPassenger(self));
    }

    /**
     * Target: the {@code stopRiding} call of {@code startRiding}. Reason: a rider changing mounts
     * cannot keep the old one, the game does not look at the result there.
     */
    @WrapOperation(
            method = "startRiding(Lnet/minecraft/world/entity/Entity;Z)Z",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;stopRiding()V"),
            require = 1)
    private void eris$switchMounts(Entity rider, Operation<Void> original) {
        if (RidingMixinSupport.dismount() == null) {
            original.call(rider);
            return;
        }
        eris$forced++;
        try {
            original.call(rider);
        } finally {
            eris$forced--;
        }
    }

    /**
     * Target: right after the {@code stopRiding} call of {@code startRiding}. Reason: the dismount
     * handlers may have removed one side or sent it to another world, put the target on the rider
     * or taken its free seat; the game would go on and mount across worlds, in a loop or over a
     * full vehicle. An {@code @Inject}, since a wrapper of the call cannot return from {@code
     * startRiding}.
     */
    @Inject(
            method = "startRiding(Lnet/minecraft/world/entity/Entity;Z)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/entity/Entity;stopRiding()V",
                            shift = At.Shift.AFTER),
            cancellable = true,
            require = 1)
    private void eris$switched(
            Entity target, boolean force, CallbackInfoReturnable<Boolean> result) {
        if (RidingMixinSupport.dismount() == null) {
            return;
        }
        Entity self = (Entity) (Object) this;
        if (self.isRemoved()
                || target.isRemoved()
                || self.level() != target.level()
                || RidingMixinSupport.isVehicleOf(self, target)
                || !force && !((EntityRidingMixin) (Object) target).canAddPassenger(self)) {
            result.setReturnValue(false);
        }
    }

    /**
     * Target: {@code unRide}. Reason: the game calls it before a dimension change, the end credits
     * and at logout; neither the entity's passengers nor its own ride may refuse there.
     */
    @WrapMethod(method = "unRide()V", require = 1)
    private void eris$unRide(Operation<Void> original) {
        if (RidingMixinSupport.dismount() == null) {
            original.call();
            return;
        }
        eris$forced++;
        try {
            original.call();
        } finally {
            eris$forced--;
        }
    }

    /**
     * Target: the {@code removePassenger} call of {@code removeVehicle}, after every mod allowed
     * the dismount. Reason: skipping it, with the {@code vehicle} field put back, keeps the ride.
     */
    @WrapWithCondition(
            method = "removeVehicle()V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/Entity;removePassenger(Lnet/minecraft/world/entity/Entity;)V"),
            require = 1)
    private boolean eris$dismount(Entity mountEntity, Entity rider) {
        RidingMixinSupport.Dismount handler = RidingMixinSupport.dismount();
        if (handler == null
                || !RidingMixinSupport.asks(rider)
                || !RidingMixinSupport.dismountRefused(handler, rider, mountEntity)) {
            return true;
        }
        vehicle = mountEntity;
        return false;
    }
}
