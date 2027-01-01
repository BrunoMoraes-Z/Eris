// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.CookingMixinSupport;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.block.CrafterBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code CrafterBlock#dispenseFrom}. Reason: {@code CrafterCraftEvent} (ADR-071 I7).
 * NeoForge has no event here. Priority: the protection one.
 */
@Mixin(value = CrafterBlock.class, priority = ProtectionMixinPriority.VALUE)
abstract class CrafterBlockMixin {

    /**
     * Target: the value of {@code assemble}. Reason: nothing has left the crafter yet; an empty
     * result is the game's own "nothing is crafted".
     */
    @ModifyExpressionValue(
            method = "dispenseFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/crafting/CraftingRecipe;assemble(Lnet/minecraft/world/item/crafting/RecipeInput;Lnet/minecraft/core/HolderLookup$Provider;)Lnet/minecraft/world/item/ItemStack;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private ItemStack eris$craft(
            ItemStack result,
            @Local(argsOnly = true) ServerLevel level,
            @Local(argsOnly = true) BlockPos pos,
            @Local RecipeHolder<?> recipe) {
        return CookingMixinSupport.craft(level, pos, recipe, result);
    }

    /**
     * Target: the second {@code levelEvent} of {@code dispenseFrom}, the failure sound of an empty
     * result. Reason: a refused craft is silent, as on Paper.
     */
    @WrapWithCondition(
            method = "dispenseFrom",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/server/level/ServerLevel;levelEvent(ILnet/minecraft/core/BlockPos;I)V",
                            ordinal = 1),
            require = 1)
    private boolean eris$failure(ServerLevel level, int event, BlockPos pos, int data) {
        return CookingMixinSupport.craftFails();
    }
}
