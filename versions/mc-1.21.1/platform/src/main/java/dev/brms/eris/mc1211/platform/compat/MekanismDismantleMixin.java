// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.compat;

import dev.brms.eris.mc1211.platform.ModBreakSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: {@code WorldUtils#dismantleBlock} of Mekanism, the overload that does the work. Reason
 * (ADR-067): a sneak click with a wrench gives the player the block and removes it without a {@code
 * BreakEvent}.
 */
@Pseudo
@Mixin(
        targets = "mekanism.common.util.WorldUtils",
        priority = ProtectionPriority.VALUE,
        remap = false)
abstract class MekanismDismantleMixin {

    @Inject(
            method =
                    "dismantleBlock(Lnet/minecraft/world/level/block/state/BlockState;"
                            + "Lnet/minecraft/world/level/Level;"
                            + "Lnet/minecraft/core/BlockPos;"
                            + "Lnet/minecraft/world/level/block/entity/BlockEntity;"
                            + "Lnet/minecraft/world/entity/Entity;"
                            + "Lnet/minecraft/world/item/ItemStack;)V",
            at = @At("HEAD"),
            cancellable = true,
            require = 0)
    private static void eris$modbreak(
            BlockState state,
            Level level,
            BlockPos pos,
            BlockEntity blockEntity,
            Entity entity,
            ItemStack tool,
            CallbackInfo ci) {
        if (ModBreakSupport.refused(level, pos, entity)) {
            ci.cancel();
        }
    }
}
