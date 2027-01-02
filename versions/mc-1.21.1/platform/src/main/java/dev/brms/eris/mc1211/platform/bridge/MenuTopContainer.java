// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.mc1211.platform.CraftGridSupport;
import dev.brms.eris.mc1211.platform.MenuMixinSupport;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.CartographyTableMenu;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.EnchantmentMenu;
import net.minecraft.world.inventory.GrindstoneMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmithingMenu;
import net.minecraft.world.inventory.StonecutterMenu;
import net.minecraft.world.item.ItemStack;

/**
 * The slots of a vanilla station menu above the player's own, in menu order, as the one inventory
 * Bukkit shows for it (workbench: result, then the grid). Most station menus keep their inputs and
 * their result in separate containers, so no single one of them is the window's top. Every access
 * goes to the slot's own container, so that the menu recomputes its result as after a click.
 */
final class MenuTopContainer implements Container {

    private final AbstractContainerMenu menu;
    private final List<Slot> slots;

    private MenuTopContainer(AbstractContainerMenu menu, List<Slot> slots) {
        this.menu = menu;
        this.slots = slots;
    }

    /** The menu these slots belong to. */
    AbstractContainerMenu menu() {
        return menu;
    }

    /**
     * The top of {@code menu}, or null for any other menu. The exact classes: a mod's subclass has
     * its own slots.
     */
    static MenuTopContainer of(AbstractContainerMenu menu) {
        Class<?> type = menu.getClass();
        if (type != CraftingMenu.class
                && type != AnvilMenu.class
                && type != GrindstoneMenu.class
                && type != SmithingMenu.class
                && type != StonecutterMenu.class
                && type != LoomMenu.class
                && type != CartographyTableMenu.class
                && type != EnchantmentMenu.class
                && type != MerchantMenu.class) {
            return null;
        }
        List<Slot> top = new ArrayList<>();
        for (Slot slot : menu.slots) {
            if (slot.container instanceof Inventory) {
                break;
            }
            top.add(slot);
        }
        return new MenuTopContainer(menu, List.copyOf(top));
    }

    /**
     * The result and the 2x2 grid of a player's own menu (ADR-070, P2). Not part of {@link #of}:
     * the own screen is no open container, and no station event belongs to it.
     */
    static MenuTopContainer ofOwnGrid(InventoryMenu menu) {
        return new MenuTopContainer(
                menu, List.copyOf(menu.slots.subList(0, InventoryMenu.ARMOR_SLOT_START)));
    }

    /** The container that identifies this menu's top: the one of its first slot. */
    Container key() {
        return slots.get(0).container;
    }

    private Slot at(int index) {
        return index >= 0 && index < slots.size() ? slots.get(index) : null;
    }

    @Override
    public int getContainerSize() {
        return slots.size();
    }

    @Override
    public boolean isEmpty() {
        return slots.stream().allMatch(slot -> slot.getItem().isEmpty());
    }

    @Override
    public ItemStack getItem(int index) {
        Slot slot = at(index);
        return slot == null ? ItemStack.EMPTY : slot.container.getItem(slot.getContainerSlot());
    }

    @Override
    public ItemStack removeItem(int index, int count) {
        Slot slot = at(index);
        return slot == null
                ? ItemStack.EMPTY
                : slot.container.removeItem(slot.getContainerSlot(), count);
    }

    @Override
    public ItemStack removeItemNoUpdate(int index) {
        Slot slot = at(index);
        return slot == null
                ? ItemStack.EMPTY
                : slot.container.removeItemNoUpdate(slot.getContainerSlot());
    }

    @Override
    public void setItem(int index, ItemStack stack) {
        Slot slot = at(index);
        if (slot != null) {
            // Every write of the plugin API comes here: a written crafting grid is guarded from
            // then on (ADR-069 section 2).
            if (!stack.isEmpty()) {
                CraftGridSupport.written(slot.container);
            }
            MenuMixinSupport.beginPluginWrite();
            try {
                slot.container.setItem(slot.getContainerSlot(), stack);
            } finally {
                MenuMixinSupport.endPluginWrite();
            }
        }
    }

    @Override
    public int getMaxStackSize() {
        return key().getMaxStackSize();
    }

    /**
     * Nothing: every station container tells its menu of a change from {@code setItem} already. The
     * inputs' {@code setChanged} recomputes the result, so calling it after a write of the result
     * slot would take that write back.
     */
    @Override
    public void setChanged() {}

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    @Override
    public void clearContent() {
        for (int index = 0; index < slots.size(); index++) {
            setItem(index, ItemStack.EMPTY);
        }
    }
}
