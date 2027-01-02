// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.mc1211.platform.mixin.ItemStackAccess;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * One game stack object behind the bridge (ADR-049). It holds the object, and remembers the slot it
 * was taken from only to tell the container about a write.
 *
 * <p>Where the container keeps its own stacks ({@link Mode#IN_PLACE}) the object is the game's and
 * a write changes it in place. While the slot still holds it, the object is then put back with
 * {@code setItem}, so the container clamps it and keeps its own bookkeeping; a container that
 * refuses or stores a copy has the last word, and one that throws is left as it was. Where the
 * container only adapts another storage ({@link Mode#ADAPTER}) the object is a private copy, and a
 * write goes to the slot only while the slot still equals that copy: the storage's own stack is
 * never changed, and once emptied the view lets go of the slot. A write never raises a count past
 * {@link #limit}. A {@link Mode#DETACHED} stack reaches nothing and has no limit.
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

    // Item keys as strings, so that reading a view's type allocates nothing (ADR-049 budget).
    private static final Map<Item, String> KEYS = new ConcurrentHashMap<>();

    private final ErisGameBridge bridge;
    private final McInventory home;
    private final int slot;
    // Written by the server thread, or by any thread once detached or in a plugin's container; read
    // by any thread.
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

    /**
     * The view of an empty hand, over a stack of its own: a write reaches nothing, as with Paper's
     * mirror of an empty stack.
     */
    static McLiveStack emptyHand(ErisGameBridge bridge) {
        Item air = net.minecraft.world.item.Items.AIR;
        return new McLiveStack(bridge, null, -1, new ItemStack(air, 0), air, Mode.DETACHED);
    }

    @Override
    public String typeKey() {
        return stack.getCount() <= 0 ? ItemSnapshot.EMPTY_KEY : keyOf(item);
    }

    private static String keyOf(Item item) {
        String key = KEYS.get(item);
        if (key == null) {
            key = BuiltInRegistries.ITEM.getKey(item).toString();
            KEYS.put(item, key);
        }
        return key;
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
        if (mode == Mode.DETACHED) {
            held.setCount(wanted);
            return;
        }
        // As set: what is added to a dead mob's stack was dropped or discarded with it already.
        if (wanted > held.getCount()) {
            home.refuseIfCarrierDead();
        }
        if (mode == Mode.ADAPTER) {
            Container container = homeMatching(held);
            ItemStack next = copyOf(held, Math.min(wanted, limit(container, held.getCount())));
            if (container != null) {
                next = writeThrough(container, next);
            }
            held.setCount(next.getCount());
            letGoIfEmptied();
            return;
        }
        if (home.pluginMade()) {
            // Only the object, as Paper: putting it back would undo what another thread did to the
            // slot since it was read, and so copy or destroy an item (ADR-009 Amendment E).
            held.setCount(Math.min(wanted, limit(home.container(), held.getCount())));
            return;
        }
        Container container = homeHolding(held);
        wanted = Math.min(wanted, limit(container, held.getCount()));
        if (container == null) {
            held.setCount(wanted);
        } else if (wanted == 0) {
            empty(container, held);
        } else {
            int oldCount = held.getCount();
            held.setCount(wanted);
            tell(container, held, oldCount, null);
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
        // a codec for a snapshot without origin, also when the held object is empty; it is also
        // what the object is restored from.
        ItemStack before = copyOf(held, 1);
        ItemStack next = bridge.itemCodec().toStackOnto(snapshot, before);
        Container container = null;
        if (mode != Mode.DETACHED) {
            container = mode == Mode.ADAPTER ? homeMatching(held) : homeHolding(held);
            next.setCount(Math.min(next.getCount(), limit(container, held.getCount())));
            if (next.getCount() > held.getCount()) {
                home.refuseIfCarrierDead();
            }
        }
        if (mode == Mode.ADAPTER) {
            if (container != null) {
                next = writeThrough(container, next);
            }
            container = null;
        }
        if (container != null && next.getItem() != item) {
            McInventory.refuseIfDead(container);
            home.refuseIfCarrierDead();
        }
        Item nextItem = next.getItem();
        if (nextItem == item) {
            int oldCount = held.getCount();
            ItemCodec.writeInPlace(held, next);
            if (container != null && !home.pluginMade()) {
                tell(container, held, oldCount, before);
            }
            return;
        }
        // The item of a game object cannot change: from here on this stands for another one. In a
        // plugin's container the check above and this store are two steps: a click in between
        // leaves the old object where the click put it and the new one in the slot.
        if (container != null) {
            try {
                McInventory.store(container, slot, next);
            } catch (RuntimeException | Error failure) {
                putBack(container, held, next, failure);
                throw failure;
            }
            ItemStack now = McInventory.stored(container, slot);
            if (now == held || !now.isEmpty() && ItemStack.isSameItemSameComponents(now, held)) {
                // Refused: this still stands for the old stack.
                stack = now;
                return;
            }
        }
        stack = next;
        item = nextItem;
        if (container != null) {
            follow(container, next);
        }
    }

    /**
     * The most a write may set on a stack of {@code current}: what the game can save, what the
     * stack has already, and what its home container declares ({@code null} when the slot no longer
     * holds the stack). A lower limit would destroy items in a mod's bulk storage.
     */
    static int limit(Container container, int current) {
        int limit = Math.max(Item.ABSOLUTE_MAX_STACK_SIZE, current);
        return container == null ? limit : Math.max(limit, container.getMaxStackSize());
    }

    /** The home container while its slot still equals the copy of an adapter view. */
    private Container homeMatching(ItemStack copy) {
        Container container = home.container();
        return container != null && ItemStack.matches(McInventory.stored(container, slot), copy)
                ? container
                : null;
    }

    /**
     * An emptied adapter view has nothing that could show whether the slot is still the same, and
     * refilling a slot that is merely empty could create items.
     */
    private void letGoIfEmptied() {
        if (mode == Mode.ADAPTER && stack.getCount() <= 0) {
            mode = Mode.DETACHED;
        }
    }

    /** The home container while its slot still holds {@code held}, otherwise null. */
    private Container homeHolding(ItemStack held) {
        Container container = home.container();
        return container != null && McInventory.stored(container, slot) == held ? container : null;
    }

    /**
     * Tells the container of a change made in place by putting the object back into its slot. If
     * that throws, the object gets {@code oldCount} and the data of {@code oldData} (null when only
     * the count changed) back.
     */
    private void tell(Container container, ItemStack held, int oldCount, ItemStack oldData) {
        try {
            McInventory.store(container, slot, held);
        } catch (RuntimeException | Error failure) {
            if (oldData != null) {
                ItemCodec.writeInPlace(held, oldData);
            }
            held.setCount(oldCount);
            putBack(container, held, null, failure);
            throw failure;
        }
        follow(container, held);
    }

    /**
     * Emptying, in the order ADR-049 section 3 gives: the slot is emptied while the object still
     * has its count, so that the container sees that something left it, and then gets the emptied
     * object back.
     */
    private void empty(Container container, ItemStack held) {
        if (held.isEmpty()) {
            return;
        }
        int oldCount = held.getCount();
        try {
            McInventory.store(container, slot, ItemStack.EMPTY);
            ItemStack now = McInventory.stored(container, slot);
            if (!now.isEmpty()) {
                if (now == held || ItemStack.isSameItemSameComponents(now, held)) {
                    // Refused: the stack keeps its count.
                    follow(container, held);
                } else {
                    // Refilled with something else, which is left alone.
                    held.setCount(0);
                }
                return;
            }
            held.setCount(0);
            McInventory.store(container, slot, held);
        } catch (RuntimeException | Error failure) {
            held.setCount(oldCount);
            putBack(container, held, null, failure);
            throw failure;
        }
    }

    /** Moves on to the copy a container stored instead of {@code written}. */
    private void follow(Container container, ItemStack written) {
        ItemStack now = McInventory.stored(container, slot);
        if (now != written && !now.isEmpty() && ItemStack.isSameItemSameComponents(now, written)) {
            stack = now;
        }
    }

    /**
     * After a write that threw: one attempt to put {@code held} back, if the slot lost it to
     * nothing or to {@code written}.
     */
    private void putBack(
            Container container, ItemStack held, ItemStack written, Throwable failure) {
        try {
            ItemStack now = McInventory.stored(container, slot);
            if (now != held && (now.isEmpty() || now == written)) {
                McInventory.store(container, slot, held);
            }
        } catch (RuntimeException | Error again) {
            if (again != failure) {
                failure.addSuppressed(again);
            }
        }
    }

    @Override
    public void detach() {
        if (mode == Mode.DETACHED) {
            return;
        }
        if (!home.pluginMade()) {
            bridge.requireMainThread("item write");
        }
        if (mode == Mode.IN_PLACE) {
            stack = copyOf(stack, stack.getCount());
        }
        // After the stack: whoever sees the mode may write, and must see the private copy.
        mode = Mode.DETACHED;
    }

    private void requireWrite() {
        if (mode != Mode.DETACHED && !home.pluginMade()) {
            bridge.requireMainThread("item write");
        }
    }

    /**
     * The write of an adapter view whose slot equals its copy: {@code next} goes to the slot as a
     * new stack. Returns what the view holds afterwards: {@code next} with the count the slot
     * really has, the old content when the container refused the write, or else {@code next}
     * unchanged.
     */
    private ItemStack writeThrough(Container container, ItemStack next) {
        // A copy of its own for the container; an empty one is ItemStack.EMPTY.
        container.setItem(slot, next.copy());
        ItemStack now = McInventory.stored(container, slot);
        ItemStack taken = next;
        if (ItemStack.isSameItemSameComponents(now, next)) {
            next.setCount(now.getCount());
        } else if (ItemStack.isSameItemSameComponents(now, stack)) {
            taken = copyOf(stack, now.getCount());
        }
        container.setChanged();
        return taken;
    }

    /**
     * A new object with the item and components of {@code held} and the given count, also while
     * {@code held} is empty, which {@link ItemStack#copy} would answer with {@code
     * ItemStack.EMPTY}. {@code held} is not touched: other threads may be reading it.
     */
    private static ItemStack copyOf(ItemStack held, int count) {
        ItemStackAccess parts = (ItemStackAccess) (Object) held;
        Item item = parts.eris$item();
        if (item == null) {
            return ItemStack.EMPTY;
        }
        return new ItemStack(Holder.direct(item), count, parts.eris$components().asPatch());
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
