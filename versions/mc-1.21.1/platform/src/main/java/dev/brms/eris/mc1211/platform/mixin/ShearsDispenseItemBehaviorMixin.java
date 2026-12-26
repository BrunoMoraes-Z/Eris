// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.llamalad7.mixinextras.sugar.Share;
import com.llamalad7.mixinextras.sugar.ref.LocalRef;
import dev.brms.eris.mc1211.platform.ShearFishMixinSupport;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.ShearsDispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code ShearsDispenseItemBehavior}. Reason (ADR-043 section 6): {@code
 * BlockShearEntityEvent} may refuse the shearing of each entity or set the drops. The first hook
 * only records which dispenser is shearing, because the static method that does it has no {@code
 * BlockSource}.
 */
@Mixin(value = ShearsDispenseItemBehavior.class, priority = ProtectionMixinPriority.VALUE)
abstract class ShearsDispenseItemBehaviorMixin {

    @WrapOperation(
            method = "execute",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/core/dispenser/ShearsDispenseItemBehavior;tryShearLivingEntity(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/item/ItemStack;)Z"),
            require = 1)
    private boolean eris$dispenser(
            ServerLevel level,
            BlockPos pos,
            ItemStack stack,
            Operation<Boolean> original,
            @Local(argsOnly = true) BlockSource source) {
        if (ShearFishMixinSupport.shears() == null) {
            return original.call(level, pos, stack);
        }
        BlockSource previous = ShearFishMixinSupport.dispenser(source);
        try {
            return original.call(level, pos, stack);
        } finally {
            ShearFishMixinSupport.dispenser(previous);
        }
    }

    @ModifyExpressionValue(
            method = "tryShearLivingEntity",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/IShearable;isShearable(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Z"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private static boolean eris$shear(
            boolean shearable,
            @Local(argsOnly = true) ItemStack stack,
            @Local LivingEntity entity,
            @Share("eris$drops") LocalRef<List<ItemStack>> drops) {
        ShearFishMixinSupport.Shears hook = ShearFishMixinSupport.shears();
        return hook == null || !shearable
                ? shearable
                : ShearFishMixinSupport.dispenserShears(hook, entity, stack, drops);
    }

    @ModifyExpressionValue(
            method = "tryShearLivingEntity",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/neoforged/neoforge/common/IShearable;onSheared(Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)Ljava/util/List;"),
            order = ProtectionMixinPriority.VALUE_ORDER,
            require = 1)
    private static List<ItemStack> eris$drops(
            List<ItemStack> game,
            @Local LivingEntity entity,
            @Share("eris$drops") LocalRef<List<ItemStack>> drops) {
        return ShearFishMixinSupport.drops(entity, game, drops);
    }
}
