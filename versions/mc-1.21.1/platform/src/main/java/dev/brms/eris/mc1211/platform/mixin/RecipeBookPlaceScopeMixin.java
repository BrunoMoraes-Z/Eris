// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.RecipeBookMenu;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;

/**
 * Target: {@code RecipeBookMenu#handlePlacement}. Reason: a recipe book placement moves items one
 * stack at a time; {@code PrepareItemCraftEvent} (ADR-070 track X) is asked once, when the game is
 * done with them, as for a click. A handler that closed the window in the middle would leave the
 * placement writing into it. With no handler, or for any other menu, it returns at once.
 */
@Mixin(value = RecipeBookMenu.class, priority = 1000)
abstract class RecipeBookPlaceScopeMixin {

    @WrapMethod(method = "handlePlacement")
    private void eris$scope(
            boolean placeAll,
            RecipeHolder<?> recipe,
            ServerPlayer player,
            Operation<Void> original) {
        AbstractContainerMenu self = (AbstractContainerMenu) (Object) this;
        if (MenuMixinSupport.handler() == null || !MenuMixinSupport.crafting(self)) {
            original.call(placeAll, recipe, player);
            return;
        }
        MenuMixinSupport.Scope outer = MenuMixinSupport.enter(self);
        try {
            original.call(placeAll, recipe, player);
            MenuMixinSupport.flush(self);
        } finally {
            MenuMixinSupport.leave(outer);
        }
    }
}
