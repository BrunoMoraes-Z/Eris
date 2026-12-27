// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.HashMap;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/** The player inventory of a mod machine: copies, and writes are ignored (ADR-040). */
@SuppressWarnings({"deprecation", "rawtypes", "unchecked"}) // erased stubs
final class ErisMachineInventory extends ErisPlayerInventory {

    private final ErisServer server;
    private final ErisMachineSlots slots;

    ErisMachineInventory(ErisServer server, ErisMachineSlots slots, ErisMachinePlayer holder) {
        super(server, slots, holder);
        this.server = server;
        this.slots = slots;
    }

    @Override
    public ItemStack getItem(int index) {
        com.google.common.base.Preconditions.checkElementIndex(index, getSize(), "index");
        return slots.copy(server, index);
    }

    @Override
    public ItemStack[] getContents() {
        return slots.contents(server);
    }

    @Override
    public ItemStack getItemInMainHand() {
        return slots.hand(server, getHeldItemSlot());
    }

    @Override
    public ItemStack getItemInOffHand() {
        return slots.hand(server, OFF_HAND);
    }

    @Override
    public void setHeldItemSlot(int slot) {}

    @Override
    public HashMap<Integer, ItemStack> all(Material material) {
        return slots.all(server, material);
    }

    @Override
    public HashMap<Integer, ItemStack> all(ItemStack item) {
        return slots.all(server, item);
    }

    @Override
    public HashMap<Integer, ItemStack> addItem(ItemStack... items) {
        return ErisMachineSlots.refused(items);
    }

    @Override
    public HashMap<Integer, ItemStack> removeItem(ItemStack... items) {
        return ErisMachineSlots.refused(items);
    }

    @Override
    public HashMap<Integer, ItemStack> removeItemAnySlot(ItemStack... items) {
        return ErisMachineSlots.refused(items);
    }
}
