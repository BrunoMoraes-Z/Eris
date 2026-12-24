// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * One game stack object behind the bridge (ADR-049). It holds the object, and remembers the slot it
 * was taken from only to tell the container about a write.
 *
 * <p>Where the container keeps its own stacks ({@link Mode#IN_PLACE}) the object is the game's and
 * a write changes it in place. Where it only adapts another storage ({@link Mode#ADAPTER}) the
 * object is a private copy, and a write goes to the slot only while the slot still equals that
 * copy: the storage's own stack is never changed. A {@link Mode#DETACHED} stack reaches nothing.
 *
 * <p>The game answers air and no components for a stack of count 0, so the item is remembered and a
 * copy of a held object is always taken with {@link #copyOf}. {@code ItemStack.EMPTY} is never
 * held.
 */
final class McLiveStack implements LiveStack {

    private enum Mode {
        IN_PLACE,
        ADAPTER,
        DETACHED
    }

    private final ErisGameBridge bridge;
    private final McInventory home;
    private final int slot;
    // Written by the server thread (by any thread once detached), read by any thread.
    private volatile ItemStack stack;
    private volatile Item item;
    private volatile Mode mode;

    private McLiveStack(
            ErisGameBridge bridge,
            McInventory home,
            int slot,
            ItemStack stack,
            Item item,
            Mode mode) {
        this.bridge = bridge;
        this.home = home;
        this.slot = slot;
        this.stack = stack;
        this.item = item;
        this.mode = mode;
    }

    /**
     * The game's own object. {@code item} is its item as recorded while it was not empty: the
     * object may have been emptied since.
     */
    static McLiveStack inPlace(
            ErisGameBridge bridge, McInventory home, int slot, ItemStack stack, Item item) {
        return new McLiveStack(bridge, home, slot, stack, item, Mode.IN_PLACE);
    }

    /** A copy of the non-empty stack an adapting container answered. */
    static McLiveStack adapter(
            ErisGameBridge bridge, McInventory home, int slot, ItemStack stored) {
        return new McLiveStack(bridge, home, slot, stored.copy(), stored.getItem(), Mode.ADAPTER);
    }

    @Override
    public String typeKey() {
        return stack.getCount() <= 0
                ? ItemSnapshot.EMPTY_KEY
                : BuiltInRegistries.ITEM.getKey(item).toString();
    }

    @Override
    public int count() {
        return Math.max(0, stack.getCount());
    }

    @Override
    public ItemSnapshot get() {
        return bridge.itemCodec().snapshot(stack);
    }

    @Override
    public void setCount(int count) {
        requireWrite();
        int wanted = Math.max(0, count);
        ItemStack held = stack;
        if (mode == Mode.ADAPTER) {
            ItemStack next = copyOf(held, wanted);
            writeThrough(next);
            held.setCount(next.getCount());
        } else {
            held.setCount(wanted);
            changed();
        }
    }

    @Override
    public void set(ItemSnapshot snapshot) {
        requireWrite();
        if (snapshot.isEmpty()) {
            setCount(0);
            return;
        }
        ItemStack held = stack;
        // Built completely before anything changes. The revived copy keeps the components without
        // a codec for a snapshot without origin, also when the held object is empty.
        ItemStack next = bridge.itemCodec().toStackOnto(snapshot, copyOf(held, 1));
        Item nextItem = next.getItem();
        if (mode == Mode.ADAPTER) {
            writeThrough(next);
        }
        if (nextItem == item) {
            ItemCodec.writeInPlace(held, next);
            if (mode == Mode.IN_PLACE) {
                changed();
            }
            return;
        }
        // The item of a game object cannot change: from here on this stands for another one.
        if (mode == Mode.IN_PLACE) {
            Container container = home.container();
            if (container != null && McInventory.stored(container, slot) == held) {
                McInventory.store(container, slot, next);
            }
        }
        stack = next;
        item = nextItem;
    }

    @Override
    public void detach() {
        if (mode == Mode.DETACHED) {
            return;
        }
        bridge.requireMainThread("item write");
        if (mode == Mode.IN_PLACE) {
            stack = copyOf(stack, stack.getCount());
        }
        // After the stack: whoever sees the mode may write, and must see the private copy.
        mode = Mode.DETACHED;
    }

    private void requireWrite() {
        if (mode != Mode.DETACHED) {
            bridge.requireMainThread("item write");
        }
    }

    /** Tells the home container of a change in place, while its slot still holds the object. */
    private void changed() {
        if (mode != Mode.IN_PLACE) {
            return;
        }
        Container container = home.container();
        if (container != null && McInventory.stored(container, slot) == stack) {
            container.setChanged();
        }
    }

    /**
     * The write of an adapter view: {@code next} goes to the slot as a new stack, only while the
     * slot's content equals this view's copy. A container that stores a smaller amount lowers the
     * count of {@code next}, so that the view keeps matching the slot.
     */
    private void writeThrough(ItemStack next) {
        Container container = home.container();
        if (container == null || !ItemStack.matches(McInventory.stored(container, slot), stack)) {
            return;
        }
        // A copy of its own for the container; an empty one is ItemStack.EMPTY.
        container.setItem(slot, next.copy());
        ItemStack now = McInventory.stored(container, slot);
        if (!now.isEmpty()
                && !next.isEmpty()
                && now.getCount() < next.getCount()
                && ItemStack.isSameItemSameComponents(now, next)) {
            next.setCount(now.getCount());
        }
        container.setChanged();
    }

    /**
     * A new object with the item and components of {@code held} and the given count, also while
     * {@code held} is empty, which {@link ItemStack#copy} would answer with {@code
     * ItemStack.EMPTY}.
     */
    private static ItemStack copyOf(ItemStack held, int count) {
        // Only an emptied object is touched, so that other threads never read a count it never had
        // while it holds items.
        boolean emptied = held.isEmpty();
        if (emptied) {
            held.setCount(1);
        }
        try {
            ItemStack copy = held.copy();
            copy.setCount(count);
            return copy;
        } finally {
            if (emptied) {
                held.setCount(0);
            }
        }
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof McLiveStack other && stack == other.stack;
    }

    @Override
    public int hashCode() {
        return System.identityHashCode(stack);
    }

    @Override
    public String toString() {
        return "McLiveStack[" + mode + " " + count() + "x " + typeKey() + "]";
    }
}
