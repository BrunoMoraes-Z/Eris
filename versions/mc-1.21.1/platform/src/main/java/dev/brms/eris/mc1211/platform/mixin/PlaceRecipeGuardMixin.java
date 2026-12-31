// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.brms.eris.mc1211.platform.CraftGridSupport;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.crafting.RecipeHolder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code RecipeManager#byKey} of {@code handlePlaceRecipe}. Reason: the crafting grid
 * guard (ADR-069 section 2): a recipe book click must not move a grid a plugin wrote into back to
 * the player, which {@code ServerPlaceRecipe} does without asking any slot. No recipe is answered
 * and the window is sent again. Returns at once while no grid was written.
 */
@Mixin(value = ServerGamePacketListenerImpl.class, priority = 1000)
abstract class PlaceRecipeGuardMixin {

    @Shadow public ServerPlayer player;

    @ModifyExpressionValue(
            method = "handlePlaceRecipe",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/crafting/RecipeManager;byKey("
                                            + "Lnet/minecraft/resources/ResourceLocation;)"
                                            + "Ljava/util/Optional;"),
            require = 1)
    private Optional<RecipeHolder<?>> eris$guardGrid(Optional<RecipeHolder<?>> recipe) {
        if (!CraftGridSupport.armed() || !CraftGridSupport.guarded(player.containerMenu)) {
            return recipe;
        }
        player.containerMenu.sendAllDataToRemote();
        return Optional.empty();
    }
}
