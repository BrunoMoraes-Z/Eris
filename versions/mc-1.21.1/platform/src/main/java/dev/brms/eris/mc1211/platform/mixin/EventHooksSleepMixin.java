// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.datafixers.util.Either;
import dev.brms.eris.mc1211.platform.PlayerActionMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code EventHooks#canPlayerStartSleeping}, after {@code CanPlayerSleepEvent}. Reason
 * (ADR-043 section 5): {@code PlayerBedEnterEvent} sees the answer the mods agreed on and may
 * refuse it, or allow what the game refused.
 */
@Mixin(value = EventHooks.class, priority = ProtectionMixinPriority.VALUE)
abstract class EventHooksSleepMixin {

    @ModifyReturnValue(method = "canPlayerStartSleeping", at = @At("RETURN"), require = 1)
    private static Either<Player.BedSleepingProblem, Unit> eris$bedEnter(
            Either<Player.BedSleepingProblem, Unit> result,
            @Local(argsOnly = true) ServerPlayer player,
            @Local(argsOnly = true) BlockPos bed,
            @Local(argsOnly = true) Either<Player.BedSleepingProblem, Unit> vanilla) {
        PlayerActionMixinSupport.Beds hook = PlayerActionMixinSupport.beds();
        return hook == null
                ? result
                : PlayerActionMixinSupport.bedEnter(hook, player, bed, result, vanilla);
    }
}
