// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * What a view shows of a container entity that has been removed (ADR-062): the same slot count,
 * every slot empty, and no item accepted. The old object's items are already saved (unload, logout)
 * or dropped (destroyed), or were copied to a new object (dimension change): reading them would let
 * a plugin copy them, and a write would be lost. The old object is never read, so a pending loot
 * table is not rolled either.
 */
final class RemovedContainer implements Container {

    private final Container removed;

    RemovedContainer(Container removed) {
        this.removed = removed;
    }

    /** The removed game object, which an open menu's slots still point at. */
    Container game() {
        return removed;
    }

    @Override
    public int getContainerSize() {
        return removed.getContainerSize();
    }

    @Override
    public boolean isEmpty() {
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int count) {
        return ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (!stack.isEmpty()) {
            throw refusal();
        }
    }

    static IllegalStateException refusal() {
        return new IllegalStateException("The container entity is gone: the item would be lost");
    }

    @Override
    public int getMaxStackSize() {
        return removed.getMaxStackSize();
    }

    @Override
    public void setChanged() {}

    @Override
    public boolean stillValid(Player player) {
        return false;
    }

    @Override
    public void clearContent() {}
}
