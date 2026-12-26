// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.entity.HumanEntity;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;

/**
 * What a player has open (ADR-020): the container above and the player's own inventory below. Raw
 * slots count the top container first, then the 27 main slots, then the hotbar, the order of the
 * game's menus. Known difference from Paper: with no container open the top inventory is the
 * player's own inventory (Paper has a crafting inventory there) and the type is {@code CRAFTING}.
 */
@SuppressWarnings({"cast", "deprecation", "removal"})
final class ErisInventoryView implements InventoryView {

    private final ErisServer server;
    private final HumanEntity player;
    private final ErisInventory top;
    private final ErisInventory bottom;
    private final boolean craftingOnly;
    private final String title;

    /**
     * Fixed when the view is made, as the slots of a menu are: a container entity removed by a
     * handler answers size 0 (ADR-062), and raw slots must not shift into the bottom inventory.
     */
    private final int topSize;

    ErisInventoryView(
            ErisServer server,
            HumanEntity player,
            ErisInventory top,
            ErisInventory bottom,
            boolean craftingOnly,
            String title) {
        this.server = server;
        this.player = player;
        this.top = top;
        this.bottom = bottom;
        this.craftingOnly = craftingOnly;
        this.title = title;
        this.topSize = craftingOnly ? 0 : top.getSize();
    }

    @Override
    public Inventory getTopInventory() {
        return top;
    }

    @Override
    public Inventory getBottomInventory() {
        return bottom;
    }

    @Override
    public HumanEntity getPlayer() {
        return player;
    }

    @Override
    public InventoryType getType() {
        return craftingOnly ? InventoryType.CRAFTING : top.getType();
    }

    private int topSize() {
        return topSize;
    }

    /** The slot of the bottom inventory a raw slot stands for. */
    @Override
    public int convertSlot(int rawSlot) {
        int topSize = topSize();
        if (rawSlot < topSize) {
            return rawSlot;
        }
        int offset = rawSlot - topSize;
        return offset < 27 ? offset + 9 : offset - 27;
    }

    @Override
    public ItemStack getItem(int slot) {
        if (slot == OUTSIDE) {
            return null;
        }
        return slot < topSize() ? top.getItem(slot) : bottom.getItem(convertSlot(slot));
    }

    @Override
    public void setItem(int slot, ItemStack item) {
        if (slot == OUTSIDE) {
            throw Unsupported.method("InventoryView#setItem(OUTSIDE, ItemStack)");
        }
        if (slot < topSize()) {
            top.setItem(slot, item);
        } else {
            bottom.setItem(convertSlot(slot), item);
        }
    }

    @Override
    public Inventory getInventory(int rawSlot) {
        if (rawSlot == OUTSIDE) {
            return null;
        }
        return rawSlot < topSize() ? top : bottom;
    }

    @Override
    public void setCursor(ItemStack item) {
        player.setItemOnCursor(item);
    }

    @Override
    public ItemStack getCursor() {
        return player.getItemOnCursor();
    }

    @Override
    public void close() {
        player.closeInventory();
    }

    @Override
    public int countSlots() {
        return topSize() + 36;
    }

    @Override
    public org.bukkit.event.inventory.InventoryType.SlotType getSlotType(int slot) {
        throw Unsupported.method("InventoryView#getSlotType(int)");
    }

    @Override
    public boolean setProperty(Property prop, int value) {
        return false;
    }

    @Override
    public String getTitle() {
        return title;
    }

    @Override
    public String getOriginalTitle() {
        return title;
    }

    @Override
    public void setTitle(String title) {
        throw Unsupported.method("InventoryView#setTitle(String)");
    }
}
