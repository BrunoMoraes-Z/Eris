// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Target: {@code Wrench#removeWithWrench} of Powah, right before the block is removed. Reason
 * (ADR-067): it runs on {@code RightClickBlock} before plugins are asked about the click, removes
 * the block and drops it without a {@code BreakEvent}. A refusal answers true: the click is used
 * up.
 */
@Pseudo
@Mixin(targets = "owmii.powah.util.Wrench", priority = ProtectionPriority.VALUE, remap = false)
abstract class PowahWrenchMixin {

    @Inject(
            method =
                    "removeWithWrench(Lnet/minecraft/world/entity/player/Player;"
                            + "Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/world/InteractionHand;"
                            + "Lnet/minecraft/world/phys/BlockHitResult;)Z",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/level/Level;setBlockAndUpdate("
                                            + "Lnet/minecraft/core/BlockPos;"
                                            + "Lnet/minecraft/world/level/block/state/BlockState;)Z"),
            cancellable = true,
            require = 0)
    private static void eris$modbreak(
            Player player,
            Level level,
            InteractionHand hand,
            BlockHitResult hit,
            CallbackInfoReturnable<Boolean> cir) {
        if (ModBreakSupport.refused(level, hit.getBlockPos(), player)) {
            cir.setReturnValue(true);
        }
    }
}
