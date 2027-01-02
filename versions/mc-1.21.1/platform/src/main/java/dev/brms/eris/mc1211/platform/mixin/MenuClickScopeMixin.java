// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.CraftGridSupport;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Target: {@code AbstractContainerMenu#clicked}, its call of {@code doClick}, and the {@code
 * quickMoveStack} and {@code canTakeItemForPickAll} calls of {@code doClick}. Reason: the prepare
 * events of the stations and the enchanting table (ADR-070) are asked when the game is done with
 * the items of a click, not from the middle of a take. With no handler both return at once. The
 * scope also tells the crafting grid guard (ADR-069) that a take comes from a click.
 */
@Mixin(value = AbstractContainerMenu.class, priority = 1100)
abstract class MenuClickScopeMixin {

    @WrapMethod(method = "clicked")
    private void eris$scope(
            int slot, int button, ClickType type, Player player, Operation<Void> original) {
        if (!(player instanceof ServerPlayer)) {
            original.call(slot, button, type, player);
            return;
        }
        // Counted even before any grid is guarded: a click handler may write the first one.
        CraftGridSupport.enterClick();
        try {
            eris$follow(slot, button, type, player, original);
        } finally {
            CraftGridSupport.leaveClick();
        }
    }

    private void eris$follow(
            int slot, int button, ClickType type, Player player, Operation<Void> original) {
        if (!MenuMixinSupport.followsClicks()) {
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

    /**
     * A handler of the click event, which runs at the head of {@code clicked}, may have changed an
     * input: the plugins are asked before the game acts. A window closed by that answer ends the
     * click.
     */
    @WrapWithCondition(
            method = "clicked",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/AbstractContainerMenu;"
                                            + "doClick(IILnet/minecraft/world/inventory/ClickType;"
                                            + "Lnet/minecraft/world/entity/player/Player;)V"),
            require = 1)
    private boolean eris$beforeClick(
            AbstractContainerMenu menu, int slot, int button, ClickType type, Player player) {
        if (!MenuMixinSupport.followsClicks()) {
            return true;
        }
        AbstractContainerMenu open = player.containerMenu;
        if (!MenuMixinSupport.flush(menu) || player.containerMenu == open && player.isAlive()) {
            return true;
        }
        // The client may have predicted the click into the window it no longer has.
        player.containerMenu.sendAllDataToRemote();
        return false;
    }

    /**
     * A double-click may take from an input and then reach the result in the same loop: the result
     * stays until the plugins were asked, at the end of the click.
     */
    @WrapOperation(
            method = "doClick",
            at =
                    @At(
                            value = "INVOKE",
                            target =
                                    "Lnet/minecraft/world/inventory/AbstractContainerMenu;"
                                            + "canTakeItemForPickAll("
                                            + "Lnet/minecraft/world/item/ItemStack;"
                                            + "Lnet/minecraft/world/inventory/Slot;)Z"),
            require = 1)
    private boolean eris$holdUnaskedResult(
            AbstractContainerMenu menu, ItemStack carried, Slot slot, Operation<Boolean> original) {
        return !MenuMixinSupport.unasked(menu, slot) && original.call(menu, carried, slot);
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
        MenuMixinSupport.Unspent before = MenuMixinSupport.unspent(menu, slot);
        // Not menu: a mod's window may forward its clicks to a menu that is never the open one.
        AbstractContainerMenu open = player.containerMenu;
        ItemStack moved = original.call(menu, player, slot);
        // A dead player takes nothing more: what a repeat moved would stay with him past the
        // death drops. The game's death does not close the window.
        if (MenuMixinSupport.followsClicks() && !player.isAlive()) {
            MenuMixinSupport.flush(menu);
            return ItemStack.EMPTY;
        }
        // A window a handler closed ends the shift-click: a repeat would move into a dead menu.
        // So does a handler that put back what the move took: the game would move it again and ask
        // again, without end.
        if (MenuMixinSupport.flush(menu)
                && (player.containerMenu != open
                        || !player.isAlive()
                        || before != null && MenuMixinSupport.nothingUsed(before, menu, slot))) {
            return ItemStack.EMPTY;
        }
        return moved;
    }
}
