// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.objectweb.asm.Opcodes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the second read of {@code sleepCounter} in {@code Player#tick}, the cap of a sleeper's
 * counter. Reason (ADR-071 B5): {@code PlayerDeepSleepEvent}, once per sleep when the counter
 * reaches 100. A refusal puts the counter where Paper puts it, so it never counts. A value handler,
 * so nothing is allocated on a tick.
 */
@Mixin(value = Player.class, priority = ProtectionMixinPriority.VALUE)
abstract class DeepSleepMixin {

    @Shadow private int sleepCounter;

    @ModifyExpressionValue(
            method = "tick()V",
            at =
                    @At(
                            value = "FIELD",
                            target = "Lnet/minecraft/world/entity/player/Player;sleepCounter:I",
                            opcode = Opcodes.GETFIELD,
                            ordinal = 1),
            require = 1)
    private int eris$deepSleep(int counter) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (counter == 100
                && hook != null
                && PlayerMomentMixinSupport.real((Player) (Object) this)
                && hook.refuseDeepSleep((ServerPlayer) (Object) this)) {
            sleepCounter = Integer.MIN_VALUE;
        }
        return counter;
    }
}
