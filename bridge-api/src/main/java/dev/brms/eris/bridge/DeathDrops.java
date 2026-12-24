// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.IntFunction;

/**
 * The items a death is about to drop, with the edits of the plugins (ADR-044; Bukkit {@code
 * EntityDeathEvent#getDrops}). A plugin edits it by index, never by structure, so the platform maps
 * every edit back to the live item entity without comparing stacks. There is no limit on the size:
 * a modded player can drop more than {@link BlockDropItems#MAX_ITEMS} stacks.
 *
 * <p>A stack is copied when it is first read, so a listener that ignores the drops costs no copy.
 * Main-thread confined; valid only while the hook runs, and must not be retained.
 */
public final class DeathDrops {

    private final int size;
    private final IntFunction<ItemSnapshot> reader;
    private final IntFunction<LiveStack> liveStacks;
    private LiveStack[] lives;
    private ItemSnapshot[] originals;
    private boolean[] removed;
    private ItemSnapshot[] replaced;
    private List<ItemSnapshot> added;

    /**
     * @param size how many drops there are
     * @param reader copies the stack at an index; asked at most once for each index
     */
    public DeathDrops(int size, IntFunction<ItemSnapshot> reader) {
        this(size, reader, null);
    }

    /**
     * The drops of a real player's death, whose stacks a plugin can hold (ADR-049).
     *
     * @param size how many drops there are
     * @param reader copies the stack at an index; asked at most once for each index
     * @param liveStacks gives the stack object at an index, never {@code null}; asked at most once
     *     for each index. {@code null} for any other death
     */
    public DeathDrops(
            int size, IntFunction<ItemSnapshot> reader, IntFunction<LiveStack> liveStacks) {
        if (size < 0) {
            throw new IllegalArgumentException("size < 0: " + size);
        }
        this.size = size;
        this.reader = Objects.requireNonNull(reader, "reader");
        this.liveStacks = liveStacks;
    }

    /** A list without drops, for a death that drops nothing. */
    public static DeathDrops none() {
        return new DeathDrops(
                0,
                index -> {
                    throw new IndexOutOfBoundsException(index);
                });
    }

    /** How many drops the game produced; fixed whatever the plugins do. */
    public int size() {
        return size;
    }

    /** The game's stack at {@code index}, whatever the plugins did since. */
    public ItemSnapshot original(int index) {
        Objects.checkIndex(index, size);
        if (originals == null) {
            originals = new ItemSnapshot[size];
        }
        ItemSnapshot known = originals[index];
        if (known == null) {
            known = Objects.requireNonNull(reader.apply(index), "reader result");
            originals[index] = known;
        }
        return known;
    }

    /**
     * The stack object listed at {@code index}, the same instance on every call; {@code null} for a
     * death that is not a real player's. It does not count as an edit: a write through it changes
     * the object, not this list.
     */
    public LiveStack live(int index) {
        Objects.checkIndex(index, size);
        if (liveStacks == null) {
            return null;
        }
        if (lives == null) {
            lives = new LiveStack[size];
        }
        LiveStack known = lives[index];
        if (known == null) {
            known = Objects.requireNonNull(liveStacks.apply(index), "liveStacks result");
            lives[index] = known;
        }
        return known;
    }

    /** Removes the drop at {@code index}: its item entity is never spawned. */
    public void remove(int index) {
        Objects.checkIndex(index, size);
        if (removed == null) {
            removed = new boolean[size];
        }
        removed[index] = true;
    }

    /** Replaces the stack of the drop at {@code index}; a removed drop stays removed. */
    public void replace(int index, ItemSnapshot stack) {
        Objects.checkIndex(index, size);
        Objects.requireNonNull(stack, "stack");
        if (replaced == null) {
            replaced = new ItemSnapshot[size];
        }
        replaced[index] = stack;
    }

    /** Adds a drop at the position of the entity. */
    public void add(ItemSnapshot stack) {
        Objects.requireNonNull(stack, "stack");
        if (added == null) {
            added = new ArrayList<>(2);
        }
        added.add(stack);
    }

    /** Whether any edit was made; the platform touches the game's list only then. */
    public boolean edited() {
        return removed != null || replaced != null || added != null;
    }

    public boolean isRemoved(int index) {
        Objects.checkIndex(index, size);
        return removed != null && removed[index];
    }

    /** The replacement for {@code index}, or {@code null} when the stack was not replaced. */
    public ItemSnapshot replacement(int index) {
        Objects.checkIndex(index, size);
        return replaced == null ? null : replaced[index];
    }

    /** The stacks the plugins added, in order. */
    public List<ItemSnapshot> addedItems() {
        return added == null ? List.of() : List.copyOf(added);
    }
}
