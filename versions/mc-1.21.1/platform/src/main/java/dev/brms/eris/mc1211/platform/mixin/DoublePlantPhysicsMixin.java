// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.PhysicsMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoublePlantBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * ADR-071 H1: {@code BlockPhysicsEvent} before a player in creative takes the bottom half of a
 * double plant with the top one. Only reached from a player's break, so no hot path.
 */
@Mixin(value = DoublePlantBlock.class, priority = ProtectionMixinPriority.VALUE)
public abstract class DoublePlantPhysicsMixin {

    /** Target: the head of {@code preventDropFromBottomPart}, Paper's site. */
    @Inject(method = "preventDropFromBottomPart", at = @At("HEAD"), cancellable = true, require = 1)
    private static void eris$physics(
            Level level, BlockPos pos, BlockState state, Player player, CallbackInfo ci) {
        PhysicsMixinSupport.Handler handler = PhysicsMixinSupport.handler();
        if (handler != null && handler.refused(level, null, pos, pos, false)) {
            ci.cancel();
        }
    }
}
