// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code AbstractContainerMenu#clicked} and the {@code quickMoveStack} calls of {@code
 * doClick}. Reason: the prepare events of the stations (ADR-070) are asked when the game is done
 * with the items of a click, not from the middle of a take. With no handler both return at once.
 */
@Mixin(value = AbstractContainerMenu.class, priority = 1100)
abstract class MenuClickScopeMixin {

    @WrapMethod(method = "clicked")
    private void eris$scope(
            int slot, int button, ClickType type, Player player, Operation<Void> original) {
        if (MenuMixinSupport.handler() == null || !(player instanceof ServerPlayer)) {
            original.call(slot, button, type, player);
            return;
        }
        AbstractContainerMenu self = (AbstractContainerMenu) (Object) this;
        MenuMixinSupport.Scope outer = MenuMixinSupport.enter(self);
        try {
            original.call(slot, button, type, player);
            MenuMixinSupport.flush(self);
        } finally {
            MenuMixinSupport.leave(outer);
        }
    }

    @WrapOperation(
            method = "doClick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/AbstractContainerMenu;"
                                            + "quickMoveStack("
                                            + "Lnet/minecraft/world/entity/player/Player;I)"
                                            + "Lnet/minecraft/world/item/ItemStack;"),
            require = 1)
    private ItemStack eris$afterQuickMove(
            AbstractContainerMenu menu, Player player, int slot, Operation<ItemStack> original) {
        ItemStack moved = original.call(menu, player, slot);
        // A window a handler closed ends the shift-click: a repeat would move into a dead menu.
        if (MenuMixinSupport.flush(menu) && player.containerMenu != menu) {
            return ItemStack.EMPTY;
        }
        return moved;
    }
}
