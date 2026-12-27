// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code WrenchHook#onPlayerUseBlock} of Applied Energistics 2, the permission test before
 * a disassembly (the first of two; the second is a rotation). Reason (ADR-067): the hook runs on
 * {@code RightClickBlock} before plugins are asked about the click, hands out the drops and removes
 * the block without a {@code BreakEvent}. A refusal takes the path of a missing permission.
 */
@Pseudo
@Mixin(targets = "appeng.hooks.WrenchHook", priority = ProtectionPriority.VALUE, remap = false)
abstract class Ae2WrenchMixin {

    @ModifyExpressionValue(
            method =
                    "onPlayerUseBlock(Lnet/minecraft/world/entity/player/Player;"
                            + "Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/world/InteractionHand;"
                            + "Lnet/minecraft/world/phys/BlockHitResult;)"
                            + "Lnet/minecraft/world/InteractionResult;",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lappeng/util/Platform;hasPermissions("
                                            + "Lappeng/api/util/DimensionalBlockPos;"
                                            + "Lnet/minecraft/world/entity/player/Player;)Z",
                            ordinal = 0),
            require = 0)
    private static boolean eris$modbreak(
            boolean allowed, Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        return allowed && !ModBreakSupport.refused(level, hit.getBlockPos(), player);
    }

    @WrapMethod(
            method =
                    "onPlayerUseBlock(Lnet/minecraft/world/entity/player/Player;"
                            + "Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/world/InteractionHand;"
                            + "Lnet/minecraft/world/phys/BlockHitResult;)"
                            + "Lnet/minecraft/world/InteractionResult;",
            require = 0)
    private static InteractionResult eris$wrench(
            Player player,
            Level level,
            InteractionHand hand,
            BlockHitResult hit,
            Operation<InteractionResult> original) {
        ModBreakSupport.wrenching(player);
        try {
            return original.call(player, level, hand, hit);
        } finally {
            ModBreakSupport.wrenching(null);
        }
    }
}
