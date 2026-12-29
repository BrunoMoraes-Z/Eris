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
 * game's menus. The player's own screen is {@link ErisOwnView}. A view made with {@code
 * craftingOnly} has no container above: a menu without one, or an actor without a crafting grid (a
 * machine, ADR-040). Its top inventory is the player's own.
 */
@SuppressWarnings({"cast", "deprecation", "removal"})
class ErisInventoryView implements InventoryView {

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

    /**
     * The slots the menu has above the player's inventory. It differs from {@link #topSize} only
     * for another player's inventory, whose menu shows 36 of its 41 slots. As in Paper (build 133),
     * {@code getItem} and {@code setItem} follow the menu ({@code CraftInventoryView} asks the menu
     * slot), while {@code convertSlot} and {@code getInventory} count the top inventory's size
     * ({@code CraftAbstractInventoryView}).
     */
    private final int menuTopSlots;

    private static final int PLAYER_MENU_SLOTS = 36;

    /** The view class Paper gives what is on top. */
    static ErisInventoryView of(
            ErisServer server,
            HumanEntity player,
            ErisInventory top,
            ErisInventory bottom,
            boolean craftingOnly,
            String title) {
        if (!craftingOnly) {
            if (top instanceof org.bukkit.inventory.AnvilInventory) {
                return new ErisAnvilView(server, player, top, bottom, title);
            }
            if (top instanceof org.bukkit.inventory.EnchantingInventory) {
                return new ErisEnchantmentView(server, player, top, bottom, title);
            }
            if (top instanceof org.bukkit.inventory.MerchantInventory) {
                return new ErisMerchantView(server, player, top, bottom, title);
            }
            if (top instanceof org.bukkit.inventory.StonecutterInventory) {
                return new ErisStonecutterView(server, player, top, bottom, title);
            }
            if (top instanceof org.bukkit.inventory.LoomInventory) {
                return new ErisLoomView(server, player, top, bottom, title);
            }
        }
        return new ErisInventoryView(server, player, top, bottom, craftingOnly, title);
    }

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
        this.menuTopSlots =
                !craftingOnly && top instanceof org.bukkit.inventory.PlayerInventory
                        ? PLAYER_MENU_SLOTS
                        : topSize;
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
        return convert(rawSlot, topSize());
    }

    private static int convert(int rawSlot, int above) {
        if (rawSlot < above) {
            return rawSlot;
        }
        int offset = rawSlot - above;
        return offset < 27 ? offset + 9 : offset - 27;
    }

    /** The menu's slots end here; past it Paper's menu has no slot to answer. */
    private void checkMenuSlot(int slot) {
        if (menuTopSlots != topSize && slot >= menuTopSlots + 36) {
            throw new IndexOutOfBoundsException("Slot " + slot + " is not in the menu");
        }
    }

    @Override
    public ItemStack getItem(int slot) {
        if (slot == OUTSIDE) {
            return null;
        }
        checkMenuSlot(slot);
        return slot < menuTopSlots
                ? top.getItem(slot)
                : bottom.getItem(convert(slot, menuTopSlots));
    }

    @Override
    public void setItem(int slot, ItemStack item) {
        if (slot == OUTSIDE) {
            throw Unsupported.method("InventoryView#setItem(OUTSIDE, ItemStack)");
        }
        checkMenuSlot(slot);
        if (slot < menuTopSlots) {
            top.setItem(slot, item);
        } else {
            bottom.setItem(convert(slot, menuTopSlots), item);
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
