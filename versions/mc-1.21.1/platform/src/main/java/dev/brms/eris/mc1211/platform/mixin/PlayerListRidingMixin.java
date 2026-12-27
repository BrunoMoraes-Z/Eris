// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.RidingGuard;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-062 section 3, the two places of {@code PlayerList} where a plugin's refusal would destroy
 * the ride: the join, where the game discards a saved vehicle its player cannot board, and the
 * logout, where the game removes the vehicle with its player.
 */
@Mixin(value = PlayerList.class, priority = ProtectionMixinPriority.VALUE)
abstract class PlayerListRidingMixin {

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
        RidingGuard guard = (RidingGuard) player;
        guard.eris$restoring(true);
        try {
            return original.call(player, vehicle, force);
        } finally {
            guard.eris$restoring(false);
        }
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
