// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.RidingGuard;
import dev.brms.eris.mc1211.platform.RidingMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * ADR-062 section 3: a player teleported to another world gets off first, and no plugin may keep it
 * on a mount that stays behind. {@code Entity#teleportTo} does it with {@code unRide}; the player's
 * own methods call {@code stopRiding}.
 */
@Mixin(value = ServerPlayer.class, priority = ProtectionMixinPriority.VALUE)
abstract class ServerPlayerRidingMixin {

    /** Target: the {@code stopRiding} call of both {@code teleportTo} methods that take a level. */
    @WrapOperation(
            method = {
                "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FF)Z",
                "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDFF)V"
            },
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/server/level/ServerPlayer;stopRiding()V"),
            require = 2)
    private void eris$leaveForAnotherWorld(
            ServerPlayer player,
            Operation<Void> original,
            @Local(argsOnly = true) ServerLevel level) {
        if (RidingMixinSupport.dismount() == null || level == player.level()) {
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
