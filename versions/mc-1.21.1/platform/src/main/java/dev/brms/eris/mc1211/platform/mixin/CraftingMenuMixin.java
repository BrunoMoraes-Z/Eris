// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.CraftingContainer;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the end of {@code CraftingMenu#slotChangedCraftingGrid}, which the crafting table and the
 * player's own menu share. Reason: {@code PrepareItemCraftEvent} (ADR-070 track X). After the
 * game's result and its packet, so that the plugin's answer is the last one sent. With no handler
 * it returns at once.
 */
@Mixin(value = CraftingMenu.class, priority = 1000)
abstract class CraftingMenuMixin {

    @Inject(method = "slotChangedCraftingGrid", at = @At("TAIL"), require = 1)
    private static void eris$prepare(
            AbstractContainerMenu menu,
            Level level,
            Player player,
            CraftingContainer grid,
            ResultContainer result,
            RecipeHolder<CraftingRecipe> used,
            CallbackInfo ci) {
        if (MenuMixinSupport.handler() != null) {
            MenuMixinSupport.changed(menu);
        }
    }
}
