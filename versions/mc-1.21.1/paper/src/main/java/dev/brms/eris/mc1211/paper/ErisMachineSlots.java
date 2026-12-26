// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.InventoryBridge;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * A container of a mod machine as plugins may see it (ADR-040 section 3): reads answer copies of
 * what the machine holds, nothing writes to it and no stack object of it is handed out.
 */
final class ErisMachineSlots implements InventoryBridge {

    private final InventoryBridge real;
    private final PlayerBridge holder;

    ErisMachineSlots(InventoryBridge real, PlayerBridge holder) {
        this.real = real;
        this.holder = holder;
    }

    @Override
    public int size() {
        return real.size();
    }

    @Override
    public ItemSnapshot get(int slot) {
        return real.peek(slot);
    }

    @Override
    public ItemSnapshot peek(int slot) {
        return real.peek(slot);
    }

    @Override
    public LiveStack live(int slot) {
        return null;
    }

    @Override
    public LiveStack peekLive(int slot) {
        return null;
    }

    @Override
    public void set(int slot, ItemSnapshot stack) {}

    @Override
    public int maxStackSize() {
        return real.maxStackSize();
    }

    @Override
    public Optional<String> menuTypeKey() {
        return real.menuTypeKey();
    }

    @Override
    public Optional<EntityBridge> holderEntity() {
        return Optional.of(holder);
    }

    @Override
    public Optional<LocationRecord> holderBlock() {
        return Optional.empty();
    }

    @Override
    public List<PlayerBridge> viewers() {
        return List.of();
    }

    @Override
    public void clear() {}

    @Override
    public Object nativeHandle() {
        return null;
    }

    // --- what the two inventory views answer -------------------------------------------------

    /** A detached copy of a slot, or null when it is empty. */
    ItemStack copy(ErisServer server, int slot) {
        ItemSnapshot snapshot = real.peek(slot);
        return snapshot.isEmpty() ? null : server.items().stack(snapshot);
    }

    /** As {@link #copy}, but an air stack for an empty slot, as Paper's hand getters answer. */
    ItemStack hand(ErisServer server, int slot) {
        ItemStack stack = copy(server, slot);
        return stack != null ? stack : server.items().empty();
    }

    ItemStack[] contents(ErisServer server) {
        ItemStack[] result = new ItemStack[real.size()];
        for (int i = 0; i < result.length; i++) {
            result[i] = copy(server, i);
        }
        return result;
    }

    HashMap<Integer, ItemStack> all(ErisServer server, Material material) {
        com.google.common.base.Preconditions.checkArgument(
                material != null, "Material cannot be null");
        HashMap<Integer, ItemStack> found = new HashMap<>();
        for (int i = 0; i < real.size(); i++) {
            ItemStack stack = copy(server, i);
            if (stack != null && stack.getType() == material) {
                found.put(i, stack);
            }
        }
        return found;
    }

    HashMap<Integer, ItemStack> all(ErisServer server, ItemStack item) {
        HashMap<Integer, ItemStack> found = new HashMap<>();
        for (int i = 0; item != null && i < real.size(); i++) {
            ItemStack stack = copy(server, i);
            if (item.equals(stack)) {
                found.put(i, stack);
            }
        }
        return found;
    }

    /** What an add or a removal that changes nothing leaves over: every argument, by its index. */
    static HashMap<Integer, ItemStack> refused(ItemStack[] items) {
        com.google.common.base.Preconditions.checkArgument(items != null, "items cannot be null");
        HashMap<Integer, ItemStack> leftover = new HashMap<>();
        for (int i = 0; i < items.length; i++) {
            com.google.common.base.Preconditions.checkArgument(
                    items[i] != null, "item cannot be null");
            leftover.put(i, items[i]);
        }
        return leftover;
    }
}
