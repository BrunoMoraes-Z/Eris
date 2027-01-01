// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.PlayerMomentMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerRecipeBook;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code isSpecial} test of {@code ServerRecipeBook#addRecipes}. Reason (ADR-071 B5):
 * {@code PlayerRecipeDiscoverEvent}, for a recipe the player does not know. A refused one is passed
 * over like a special recipe: not added, highlighted, counted or told to the advancements.
 */
@Mixin(value = ServerRecipeBook.class, priority = ProtectionMixinPriority.VALUE)
abstract class RecipeDiscoverMixin {

    @ModifyExpressionValue(
            method = "addRecipes(Ljava/util/Collection;Lnet/minecraft/server/level/ServerPlayer;)I",
            at =
                    @At(
                            value = "INVOKE",
                            target = "Lnet/minecraft/world/item/crafting/Recipe;isSpecial()Z"),
            require = 1)
    private boolean eris$discover(
            boolean special,
            @Local RecipeHolder<?> recipe,
            @Local(argsOnly = true) ServerPlayer player) {
        PlayerMomentMixinSupport.Handler hook = PlayerMomentMixinSupport.handler();
        if (special || hook == null) {
            return special;
        }
        return PlayerMomentMixinSupport.refuseRecipe(hook, player, recipe.id());
    }
}
