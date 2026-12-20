// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.entity.HumanEntity;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;

/**
 * What a plugin class that extended the pre-1.21 {@code InventoryView} class gets as its superclass
 * after {@link LegacyApiRewriter} ran (ADR-024). {@code InventoryView} became an interface in 1.21;
 * a subclass written against the class supplies the top and bottom inventory, the player, the type
 * and the title, and relied on the base class for everything else. This class provides that rest on
 * top of the three accessors, using the game's raw slot order (the top container first, then the 27
 * main slots, then the hotbar).
 *
 * <p>Known difference from Paper: the slot type of a raw slot is {@code CONTAINER} in the top
 * inventory, {@code QUICKBAR} on the hotbar and {@code CONTAINER} in the main slots; Paper refines
 * it per inventory type (result, crafting, armor, fuel).
 */
@SuppressWarnings({"deprecation", "removal"})
public abstract class ErisAbstractInventoryView implements InventoryView {

    protected ErisAbstractInventoryView() {}

    @Override
    public void setItem(int slot, ItemStack item) {
        Inventory inventory = getInventory(slot);
        if (inventory != null) {
            inventory.setItem(convertSlot(slot), item);
        } else if (item != null) {
            getPlayer().getWorld().dropItemNaturally(getPlayer().getLocation(), item);
        }
    }

    @Override
    public ItemStack getItem(int slot) {
        Inventory inventory = getInventory(slot);
        return inventory == null ? null : inventory.getItem(convertSlot(slot));
    }

    @Override
    public void setCursor(ItemStack item) {
        getPlayer().setItemOnCursor(item);
    }

    @Override
    public ItemStack getCursor() {
        return getPlayer().getItemOnCursor();
    }

    @Override
    public Inventory getInventory(int rawSlot) {
        if (rawSlot == OUTSIDE) {
            return null;
        }
        if (rawSlot < 0) {
            return null;
        }
        return rawSlot < getTopInventory().getSize() ? getTopInventory() : getBottomInventory();
    }

    @Override
    public int convertSlot(int rawSlot) {
        int topSize = getTopInventory().getSize();
        if (rawSlot < topSize) {
            return rawSlot;
        }
        int offset = rawSlot - topSize;
        return offset < 27 ? offset + 9 : offset - 27;
    }

    @Override
    public InventoryType.SlotType getSlotType(int slot) {
        if (slot == OUTSIDE) {
            return InventoryType.SlotType.OUTSIDE;
        }
        if (slot < 0) {
            return InventoryType.SlotType.OUTSIDE;
        }
        if (slot < getTopInventory().getSize()) {
            return InventoryType.SlotType.CONTAINER;
        }
        int converted = convertSlot(slot);
        return converted < 9 ? InventoryType.SlotType.QUICKBAR : InventoryType.SlotType.CONTAINER;
    }

    @Override
    public void close() {
        HumanEntity player = getPlayer();
        player.closeInventory();
    }

    @Override
    public int countSlots() {
        return getTopInventory().getSize() + getBottomInventory().getSize();
    }

    @Override
    public boolean setProperty(Property prop, int value) {
        return false;
    }
}
