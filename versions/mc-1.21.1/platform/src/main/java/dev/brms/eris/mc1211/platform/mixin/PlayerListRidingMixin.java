// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import dev.brms.eris.mc1211.platform.RidingGuard;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import java.util.function.Function;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-062 section 3, the two places of {@code PlayerList} where a plugin's refusal would destroy
 * the ride: the join, where the game discards a saved vehicle its player cannot board, and the
 * logout, where the game removes the vehicle with its player.
 */
@Mixin(value = PlayerList.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerListRidingMixin {

    /**
     * Target: the load of the saved {@code RootVehicle} in {@code placeNewPlayer}, which already
     * mounts the saved passengers. Reason: a refusal there separates the player from its ride as
     * well.
     */
    @WrapOperation(
            method = "placeNewPlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/entity/EntityType;loadEntityRecursive(Lnet/minecraft/nbt/CompoundTag;Lnet/minecraft/world/level/Level;Ljava/util/function/Function;)Lnet/minecraft/world/entity/Entity;"),
            require = 1)
    private Entity eris$loadRide(
            CompoundTag tag,
            Level level,
            Function<Entity, Entity> added,
            Operation<Entity> original) {
        // Also without a listener: what an earlier join left must not keep this one's ride.
        RidingMixinSupport.newSavedRide();
        if (!PlatformHooks.LOGIN.active()) {
            return original.call(tag, level, added);
        }
        RidingMixinSupport.loadingSavedRide(1);
        RidingMixinSupport.restoring(1);
        try {
            return original.call(tag, level, added);
        } finally {
            RidingMixinSupport.restoring(-1);
            RidingMixinSupport.loadingSavedRide(-1);
        }
    }

    /** Target: both {@code startRiding} calls of {@code placeNewPlayer}. */
    @WrapOperation(
            method = "placeNewPlayer",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerPlayer;startRiding(Lnet/minecraft/world/entity/Entity;Z)Z"),
            require = 2)
    private boolean eris$restoreRide(
            ServerPlayer player, Entity vehicle, boolean force, Operation<Boolean> original) {
        if (RidingMixinSupport.mount() == null) {
            return original.call(player, vehicle, force);
        }
        RidingMixinSupport.restoring(1);
        try {
            return original.call(player, vehicle, force);
        } finally {
            RidingMixinSupport.restoring(-1);
        }
    }

    /**
     * Target: the {@code discard} calls of {@code placeNewPlayer}. Reason: a ride a plugin took
     * apart while it was restored stays in the world, contents included.
     */
    @WrapWithCondition(
            method = "placeNewPlayer",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;discard()V"),
            require = 2)
    private boolean eris$keepRide(Entity entity) {
        // Not the listener: one that unregistered itself while it took the ride apart still did.
        return !RidingMixinSupport.keepSavedRide();
    }

    /** Target: {@code remove}, the logout. */
    @WrapMethod(method = "remove(Lnet/minecraft/server/level/ServerPlayer;)V", require = 1)
    private void eris$leave(ServerPlayer player, Operation<Void> original) {
        if (RidingMixinSupport.dismount() == null) {
            original.call(player);
            return;
        }
        RidingGuard guard = (RidingGuard) player;
        guard.eris$forcedExit(1);
        try {
            original.call(player);
        } finally {
            guard.eris$forcedExit(-1);
        }
    }
}
