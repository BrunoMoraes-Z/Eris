// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * A horse's slots in Paper's layout (ADR-057 section 8): 0 the saddle, 1 the body armour, 2 and up
 * the chest (slot 1 and up of the game's container).
 *
 * <p>It lives for one operation. The game replaces the container of a living horse and copies the
 * stacks, so {@link McInventory} builds a new one from the live horse each time; nothing may keep
 * it.
 */
final class HorseContainer implements Container {

    static final int ARMOR_SLOT = 1;

    private final AbstractHorse horse;
    private final Container chest;
    private final Container armor;

    HorseContainer(AbstractHorse horse) {
        this.horse = horse;
        this.chest = horse.getInventory();
        this.armor = horse.getBodyArmorAccess();
    }

    /** The game's own container: the saddle and the chest, without the armour. */
    Container game() {
        return chest;
    }

    /** Whether the horse is dead: its contents were dropped, and nothing drops later ones. */
    boolean dead() {
        return !horse.isAlive();
    }

    private int gameSlot(int slot) {
        if (slot < 0 || slot >= getContainerSize()) {
            throw new IndexOutOfBoundsException(
                    "Slot " + slot + " of a horse inventory of size " + getContainerSize());
        }
        return slot == 0 ? 0 : slot - 1;
    }

    @Override
    public int getContainerSize() {
        return chest.getContainerSize() + 1;
    }

    @Override
    public boolean isEmpty() {
        return chest.isEmpty() && armor.isEmpty();
    }

    @Override
    public ItemStack getItem(int slot) {
        if (slot < 0 || slot >= getContainerSize()) {
            return ItemStack.EMPTY;
        }
        return slot == ARMOR_SLOT ? armor.getItem(0) : chest.getItem(gameSlot(slot));
    }

    @Override
    public ItemStack removeItem(int slot, int count) {
        int mapped = gameSlot(slot);
        return slot == ARMOR_SLOT ? armor.removeItem(0, count) : chest.removeItem(mapped, count);
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        int mapped = gameSlot(slot);
        return slot == ARMOR_SLOT ? armor.removeItemNoUpdate(0) : chest.removeItemNoUpdate(mapped);
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        int mapped = gameSlot(slot);
        if (slot == ARMOR_SLOT) {
            armor.setItem(0, stack);
        } else {
            chest.setItem(mapped, stack);
        }
    }

    @Override
    public int getMaxStackSize() {
        return chest.getMaxStackSize();
    }

    @Override
    public void setChanged() {
        chest.setChanged();
    }

    @Override
    public boolean stillValid(Player player) {
        return chest.stillValid(player);
    }

    @Override
    public void clearContent() {
        chest.clearContent();
        // Not the armour container's clear, which splits the stack object itself: a plugin that
        // saves, clears and restores would lose the armour (ADR-049). The setter also marks the
        // horse persistent, so only when there is something to take off.
        if (!horse.getBodyArmorItem().isEmpty()) {
            horse.setBodyArmorItem(ItemStack.EMPTY);
        }
    }
}
