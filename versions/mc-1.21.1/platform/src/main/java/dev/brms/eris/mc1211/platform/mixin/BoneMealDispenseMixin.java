// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.BoneMealSupport;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-064: the bone meal behaviour of the dispenser, which is not a player's bone meal. */
@Mixin(
        targets = "net.minecraft.core.dispenser.DispenseItemBehavior$9",
        priority = ProtectionMixinPriority.VALUE)
abstract class BoneMealDispenseMixin {

    /**
     * Target: the {@code BoneMealItem.growCrop} call of the behaviour. Reason: {@code
     * isFromBonemeal} is false for a dispenser.
     */
    @WrapOperation(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/BoneMealItem;growCrop(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"),
            require = 1)
    private boolean eris$crop(
            ItemStack stack, Level level, BlockPos pos, Operation<Boolean> original) {
        if (BoneMealSupport.trees() == null) {
            return original.call(stack, level, pos);
        }
        BoneMealSupport.dispensing();
        try {
            return original.call(stack, level, pos);
        } finally {
            BoneMealSupport.dispensed();
        }
    }

    /**
     * Target: the {@code BoneMealItem.growWaterPlant} call of the behaviour. Reason: it writes and
     * uses up the item itself, so the whole call is asked about.
     */
    @WrapOperation(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/BoneMealItem;growWaterPlant(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/Direction;)Z"),
            require = 1)
    private boolean eris$waterPlant(
            ItemStack stack,
            Level level,
            BlockPos pos,
            Direction side,
            Operation<Boolean> original) {
        BoneMealSupport.Trees trees = BoneMealSupport.trees();
        ServerLevel server = trees == null ? null : FireMixinSupport.serverLevel(level);
        if (server == null) {
            return original.call(stack, level, pos, side);
        }
        int count = stack.getCount();
        boolean[] grown = {false};
        if (BoneMealSupport.dispensedWaterPlant(
                trees, server, pos, () -> grown[0] = original.call(stack, level, pos, side))) {
            stack.setCount(count);
        }
        return grown[0];
    }
}
