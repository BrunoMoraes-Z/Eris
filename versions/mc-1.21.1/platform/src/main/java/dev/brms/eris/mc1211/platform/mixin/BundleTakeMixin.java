// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.brms.eris.mc1211.platform.StationMixinSupport;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.BundleContents;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: the {@code tryTransfer} call of {@code BundleItem#overrideStackedOnOther}. Reason: {@code
 * AnvilDamagedEvent} is raised while the bundle takes the anvil's result (ADR-071 track I6). A
 * handler that closes or replaces the window moves a copy of the bundle into the inventory and
 * empties the one the game then puts the result into, so the result goes to the player instead. With
 * no listener the call is the game's own.
 */
@Mixin(value = BundleItem.class, priority = 1100)
abstract class BundleTakeMixin {

    @WrapOperation(
            method = "overrideStackedOnOther",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/item/component/BundleContents$Mutable;"
                                            + "tryTransfer("
                                            + "Lnet/minecraft/world/inventory/Slot;"
                                            + "Lnet/minecraft/world/entity/player/Player;)I"),
            require = 1)
    private int eris$keepResult(
            BundleContents.Mutable contents,
            Slot slot,
            Player player,
            Operation<Integer> original,
            @Local(argsOnly = true) ItemStack bundle) {
        if (StationMixinSupport.anvil() == null
                || !(player.containerMenu instanceof AnvilMenu menu)
                || menu.getSlot(2) != slot) {
            return original.call(contents, slot, player);
        }
        ItemStack result = slot.getItem().copy();
        int moved = original.call(contents, slot, player);
        if (moved > 0 && bundle.isEmpty()) {
            ItemStack lost = result.copyWithCount(moved);
            if (player.isAlive()) {
                player.getInventory().placeItemBackInInventory(lost);
            } else {
                player.drop(lost, false);
            }
        }
        return moved;
    }
}
