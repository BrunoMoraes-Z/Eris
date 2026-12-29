// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.mixin;

import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.brms.eris.mc1211.platform.DropSupport;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Target: the {@code Player#drop} calls of {@code AbstractContainerMenu#doClick}, and the two ways
 * {@code removed} gets rid of the cursor, each with the {@code setCarried} that follows. Reason:
 * the game empties the cursor after the drop, so a plugin's drop handler that closes the window
 * returns the same stack and copies it. As Paper 1.21.1 does, the cursor is emptied first; what the
 * handler or a cancelled drop then puts on it stays. With no drop listener nothing changes.
 */
@Mixin(value = AbstractContainerMenu.class, priority = 1100)
abstract class MenuDropMixin {

    /**
     * Set between a drop for which the cursor was emptied early and the game's own write of the
     * cursor, which follows at once. A field, not a shared local: that one costs an object on every
     * click, with or without plugins.
     */
    @Unique private boolean eris$cursorEmptied;

    // A click that threw between an emptied cursor and the write it skips must not skip this one's.
    @Inject(method = "clicked", at = @At("HEAD"), require = 1)
    private void eris$forget(CallbackInfo ci) {
        eris$cursorEmptied = false;
    }

    @WrapOperation(
            method = "doClick",
            at = @At(value = "INVOKE", target = DropTargets.DROP),
            require = 1)
    private ItemEntity eris$clickDrop(
            Player player, ItemStack stack, boolean includeName, Operation<ItemEntity> original) {
        if (!DropSupport.active()) {
            return original.call(player, stack, includeName);
        }
        AbstractContainerMenu self = (AbstractContainerMenu) (Object) this;
        boolean whole = stack == self.getCarried() && !stack.isEmpty();
        if (whole) {
            self.setCarried(ItemStack.EMPTY);
        }
        AbstractContainerMenu outer = DropSupport.swapClick(self);
        ItemEntity dropped;
        try {
            dropped = original.call(player, stack, includeName);
        } finally {
            DropSupport.swapClick(outer);
        }
        eris$cursorEmptied = whole;
        return dropped;
    }

    @WrapWithCondition(
            method = "doClick",
            at = @At(value = "INVOKE", target = DropTargets.SET_CARRIED),
            require = 1)
    private boolean eris$keepCursor(AbstractContainerMenu menu, ItemStack stack) {
        return eris$takeWrite();
    }

    @WrapOperation(
            method = "removed",
            at = @At(value = "INVOKE", target = DropTargets.PLACE),
            require = 1)
    private void eris$closePlace(Inventory inventory, ItemStack stack, Operation<Void> original) {
        boolean emptied = eris$emptyFirst();
        original.call(inventory, stack);
        eris$cursorEmptied = emptied;
    }

    @WrapOperation(
            method = "removed",
            at = @At(value = "INVOKE", target = DropTargets.DROP),
            require = 1)
    private ItemEntity eris$closeDrop(
            Player player, ItemStack stack, boolean includeName, Operation<ItemEntity> original) {
        boolean emptied = eris$emptyFirst();
        ItemEntity dropped = original.call(player, stack, includeName);
        eris$cursorEmptied = emptied;
        return dropped;
    }

    @WrapWithCondition(
            method = "removed",
            at = @At(value = "INVOKE", target = DropTargets.SET_CARRIED),
            require = 1)
    private boolean eris$keepClosedCursor(AbstractContainerMenu menu, ItemStack stack) {
        return eris$takeWrite();
    }

    @Unique
    private boolean eris$emptyFirst() {
        if (!DropSupport.active()) {
            return false;
        }
        ((AbstractContainerMenu) (Object) this).setCarried(ItemStack.EMPTY);
        return true;
    }

    /** Whether the game's write of the cursor still has to happen. */
    @Unique
    private boolean eris$takeWrite() {
        if (!eris$cursorEmptied) {
            return true;
        }
        eris$cursorEmptied = false;
        return false;
    }
}
