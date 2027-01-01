// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.LoomMenu;
import net.minecraft.world.inventory.MerchantResultSlot;
import net.minecraft.world.inventory.ResultContainer;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * How many items of each kind (item and components) a menu holds outside the player's inventory,
 * the cursor included (ADR-071). Counted before and after a close heard past the death, the
 * difference is what left the window, and no more than that may fall. A result slot is not counted:
 * what it shows is not paid for yet. Server thread only.
 */
final class WindowContents {

    private static final class Kind {
        private final ItemStack like;
        private int count;

        private Kind(ItemStack like) {
            this.like = like;
        }
    }

    private final List<Kind> kinds = new ArrayList<>();
    // A read failed: whatever is compared with this, nothing falls.
    private boolean unreadable;

    static WindowContents unreadable() {
        WindowContents contents = new WindowContents();
        contents.unreadable = true;
        return contents;
    }

    static WindowContents of(ServerPlayer player, AbstractContainerMenu menu) {
        WindowContents contents = new WindowContents();
        // Each stack object once: two slots may show one, and a mod's menu may show the player's
        // own inventory through a container of its own.
        Set<ItemStack> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        var inventory = player.getInventory();
        for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
            seen.add(inventory.getItem(slot));
        }
        for (Slot slot : menu.slots) {
            // The loom keeps its result in a plain container.
            if (slot.container == inventory
                    || slot.container instanceof ResultContainer
                    || slot instanceof MerchantResultSlot
                    || menu instanceof LoomMenu loom && slot == loom.getResultSlot()) {
                continue;
            }
            ItemStack stack = slot.getItem();
            if (!stack.isEmpty() && seen.add(stack)) {
                contents.add(stack, stack.getCount());
            }
        }
        ItemStack carried = menu.getCarried();
        if (!carried.isEmpty() && seen.add(carried)) {
            contents.add(carried, carried.getCount());
        }
        return contents;
    }

    /** Adds what {@code after} holds over {@code before}, a negative number for what it lost. */
    void shift(WindowContents before, WindowContents after) {
        unreadable |= before.unreadable || after.unreadable;
        for (Kind kind : after.kinds) {
            add(kind.like, kind.count);
        }
        for (Kind kind : before.kinds) {
            add(kind.like, -kind.count);
        }
    }

    /** What this holds that {@code after} no longer does. */
    WindowContents minus(WindowContents after) {
        WindowContents left = new WindowContents();
        left.shift(after, this);
        return left;
    }

    /** Takes up to {@code wanted} items like {@code stack}; returns how many there were. */
    int take(ItemStack stack, int wanted) {
        if (unreadable) {
            return 0;
        }
        for (Kind kind : kinds) {
            if (ItemStack.isSameItemSameComponents(kind.like, stack)) {
                int taken = Math.max(0, Math.min(kind.count, wanted));
                kind.count -= taken;
                return taken;
            }
        }
        return 0;
    }

    private void add(ItemStack stack, int count) {
        for (Kind kind : kinds) {
            if (ItemStack.isSameItemSameComponents(kind.like, stack)) {
                kind.count += count;
                return;
            }
        }
        Kind kind = new Kind(stack.copyWithCount(1));
        kind.count = count;
        kinds.add(kind);
    }
}
