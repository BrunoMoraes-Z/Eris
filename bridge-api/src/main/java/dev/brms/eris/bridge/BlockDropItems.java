// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * The items a player's block break is about to spawn, fired on the main thread at the drop site
 * (ADR-031 Amendment B). Bukkit: {@code BlockDropItemEvent}. The list is a snapshot of the game's
 * drops in their order; a plugin edits it by index, never by structure, so the platform can map
 * every edit back to the live item entity without comparing stacks.
 *
 * <p>Edits: {@link #remove(int)}, {@link #replace(int, ItemSnapshot)}, {@link #add(ItemSnapshot)}
 * and {@link #cancelled(boolean)} (nothing spawns, but the break and its experience stand). Nothing
 * is allocated until the first edit. At most {@link #MAX_ITEMS} drops are shown; later ones are not
 * part of the payload and always spawn untouched. Instances are confined to the main thread and
 * must not be retained.
 */
public final class BlockDropItems implements Vetoable {

    /** Drops beyond this many are not offered to plugins (one 64-bit removal mask). */
    public static final int MAX_ITEMS = 64;

    private final PlayerBridge player;
    private final String worldKey;
    private final int x;
    private final int y;
    private final int z;
    private final String state;
    private final List<ItemSnapshot> items;
    private final boolean vetoed;
    private boolean cancelled;
    private long removed;
    private ItemSnapshot[] replaced;
    private List<ItemSnapshot> added;

    /**
     * Creates the payload. {@code items} is the platform's snapshot list (at most {@link
     * #MAX_ITEMS} entries, not modified afterwards). A vetoed payload (a mod cancelled the drops)
     * starts cancelled and the platform discards every edit.
     */
    public BlockDropItems(
            PlayerBridge player,
            String worldKey,
            int x,
            int y,
            int z,
            String state,
            List<ItemSnapshot> items,
            boolean vetoed) {
        if (items.size() > MAX_ITEMS) {
            throw new IllegalArgumentException("more than " + MAX_ITEMS + " items");
        }
        this.player = player;
        this.worldKey = worldKey;
        this.x = x;
        this.y = y;
        this.z = z;
        this.state = state;
        this.items = items;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    public PlayerBridge player() {
        return player;
    }

    public String worldKey() {
        return worldKey;
    }

    public int x() {
        return x;
    }

    public int y() {
        return y;
    }

    public int z() {
        return z;
    }

    /** The state that was broken, in the string form of {@link BlockTypeInfo}. */
    public String state() {
        return state;
    }

    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }

    /** How many drops the game produced (up to {@link #MAX_ITEMS}); fixed for the payload. */
    public int size() {
        return items.size();
    }

    /** The game's original stack at {@code index}, whatever the plugins did since. */
    public ItemSnapshot original(int index) {
        return items.get(index);
    }

    /** Whether {@link #remove(int)} was called for {@code index}. */
    public boolean isRemoved(int index) {
        checkIndex(index);
        return (removed & (1L << index)) != 0;
    }

    /** The stack now at {@code index}: the replacement, else the original. */
    public ItemSnapshot current(int index) {
        checkIndex(index);
        ItemSnapshot[] r = replaced;
        ItemSnapshot s = r == null ? null : r[index];
        return s != null ? s : items.get(index);
    }

    /** Removes the drop at {@code index}: its item entity is never spawned. */
    public void remove(int index) {
        checkIndex(index);
        removed |= 1L << index;
    }

    /** Replaces the stack of the drop at {@code index}; a removed drop stays removed. */
    public void replace(int index, ItemSnapshot stack) {
        checkIndex(index);
        if (replaced == null) {
            replaced = new ItemSnapshot[items.size()];
        }
        replaced[index] = java.util.Objects.requireNonNull(stack, "stack");
    }

    /** Adds a new drop at the broken block's position. */
    public void add(ItemSnapshot stack) {
        if (added == null) {
            added = new java.util.ArrayList<>(2);
        }
        added.add(java.util.Objects.requireNonNull(stack, "stack"));
    }

    /** Whether any edit (remove, replace, add or cancel of a non-vetoed payload) was made. */
    public boolean edited() {
        return removed != 0 || replaced != null || added != null || (cancelled && !vetoed);
    }

    /** Bit {@code i} set when drop {@code i} was removed (the platform reads it once). */
    public long removedMask() {
        return removed;
    }

    /** The replacement for {@code index} or {@code null}; the platform reads it once. */
    public ItemSnapshot replacement(int index) {
        ItemSnapshot[] r = replaced;
        return r == null ? null : r[index];
    }

    /** The stacks a plugin added, in order; empty when none. */
    public List<ItemSnapshot> addedItems() {
        return added == null ? List.of() : added;
    }

    private void checkIndex(int index) {
        if (index < 0 || index >= items.size()) {
            throw new IndexOutOfBoundsException(index);
        }
    }
}
