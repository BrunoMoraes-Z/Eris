// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.CraftRemainderSupport;
import dev.brms.eris.mc1211.platform.PlatformHooks;
import net.minecraft.core.NonNullList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ResultSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** ADR-070 track F0: a plugin's result over a grid with no recipe must not duplicate the grid. */
@Mixin(value = ResultSlot.class, priority = ProtectionMixinPriority.VALUE)
abstract class ResultSlotRemainderMixin {

    /**
     * Target: the {@code getRemainingItemsFor} call of {@code onTake}. Reason: with no matching
     * recipe it returns the grid's own stacks, which the loop below it then doubles. The priority
     * and order put this after the changes mods make to the same value.
     */
    @ModifyExpressionValue(
            method =
                    "onTake(Lnet/minecraft/world/entity/player/Player;"
                            + "Lnet/minecraft/world/item/ItemStack;)V",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/crafting/RecipeManager;"
                                            + "getRemainingItemsFor("
                                            + "Lnet/minecraft/world/item/crafting/RecipeType;"
                                            + "Lnet/minecraft/world/item/crafting/RecipeInput;"
                                            + "Lnet/minecraft/world/level/Level;)"
                                            + "Lnet/minecraft/core/NonNullList;"),
            require = 1,
            order = ProtectionMixinPriority.VALUE_ORDER)
    private NonNullList<ItemStack> eris$keepGridStacks(
            NonNullList<ItemStack> remaining,
            @Local(argsOnly = true) Player player,
            @Local CraftingInput input) {
        if (!PlatformHooks.CRAFT_REMAINDER.active()) {
            return remaining;
        }
        return CraftRemainderSupport.withoutGridStacks(remaining, input, player.level());
    }
}
