// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.GameMode;
import org.bukkit.entity.HumanEntity;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

/**
 * The view of a player's own screen (ADR-070, P2): the five slots of the own crafting inventory on
 * top (result, then the grid) and the player's inventory below. Raw slots are those of the game's
 * menu: 0 result, 1-4 grid, 5-8 helmet to boots, 9-35 main, 36-44 hotbar, 45 off hand. The slot
 * conversion, the slot types and the type follow Paper 1.21.1 ({@code CraftAbstractInventoryView},
 * {@code CraftInventoryView}).
 *
 * <p>Known difference from Paper: a slot a mod appended to the menu (raw slot 46 and above) has no
 * place in the Bukkit view; it reads null, belongs to no inventory and cannot be written.
 */
@SuppressWarnings({"cast", "deprecation", "removal"})
final class ErisOwnView extends ErisInventoryView {

    private static final int GRID_SLOTS = 5;
    private static final int ARMOR_END = 9;
    private static final int MENU_SLOTS = 46;

    private final ErisServer server;

    ErisOwnView(ErisServer server, HumanEntity player, ErisInventory grid, ErisInventory bottom) {
        super(server, player, grid, bottom, false, "Crafting");
        this.server = server;
    }

    @Override
    public InventoryType getType() {
        return getPlayer().getGameMode() == GameMode.CREATIVE
                ? InventoryType.CREATIVE
                : InventoryType.CRAFTING;
    }

    @Override
    public int convertSlot(int rawSlot) {
        if (rawSlot < GRID_SLOTS) {
            return rawSlot;
        }
        int slot = rawSlot - GRID_SLOTS;
        if (slot < 4) {
            return 39 - slot; // armour: helmet first in the menu, boots first in the inventory
        }
        if (slot > 39) {
            return slot; // the off hand, 40
        }
        slot -= 4;
        return slot >= 27 ? slot - 27 : slot + 9;
    }

    @Override
    public Inventory getInventory(int rawSlot) {
        if (rawSlot < 0 || rawSlot >= MENU_SLOTS) {
            return null;
        }
        return rawSlot < GRID_SLOTS ? getTopInventory() : getBottomInventory();
    }

    /** As Paper's view, which reads the menu slot: air for an empty one, not null. */
    @Override
    public ItemStack getItem(int slot) {
        Inventory inventory = getInventory(slot);
        if (inventory == null) {
            return null;
        }
        ItemStack item = inventory.getItem(convertSlot(slot));
        return item != null
                ? item
                : server.items()
                        .stack(
                                dev.brms.eris.bridge.ItemSnapshot.of(
                                        dev.brms.eris.bridge.ItemSnapshot.EMPTY_KEY, 0));
    }

    @Override
    public void setItem(int slot, ItemStack item) {
        Inventory inventory = getInventory(slot);
        if (inventory == null) {
            if (slot == OUTSIDE) {
                throw Unsupported.method("InventoryView#setItem(OUTSIDE, ItemStack)");
            }
            throw new IndexOutOfBoundsException("Slot " + slot + " is not in the view");
        }
        inventory.setItem(convertSlot(slot), item);
    }

    @Override
    public int countSlots() {
        return MENU_SLOTS;
    }

    @Override
    public InventoryType.SlotType getSlotType(int slot) {
        if (slot < 0) {
            return InventoryType.SlotType.OUTSIDE;
        }
        // As Paper: in creative mode the type is CREATIVE, which has no slot types of its own.
        if (getType() == InventoryType.CREATIVE) {
            return slot >= MENU_SLOTS - 14
                    ? InventoryType.SlotType.QUICKBAR
                    : InventoryType.SlotType.CONTAINER;
        }
        if (slot < GRID_SLOTS) {
            return slot == 0 ? InventoryType.SlotType.RESULT : InventoryType.SlotType.CRAFTING;
        }
        if (slot < ARMOR_END) {
            return InventoryType.SlotType.ARMOR;
        }
        return slot > 35 ? InventoryType.SlotType.QUICKBAR : InventoryType.SlotType.CONTAINER;
    }
}
