// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * An immutable, version-neutral copy of an item stack (ADR-020). It is the only way the content of
 * a stack crosses the bridge, in both directions; {@code net.minecraft} types never do. A {@link
 * LiveStack} stands for one game object and exchanges its content as snapshots (ADR-049).
 *
 * <p>Lossless rule. The data components of a stack are a <em>patch</em> over the item's defaults:
 * components that were set, and default components that were removed. {@link #set()} holds each set
 * component as {@code key -> SNBT}, encoded by the platform with the game's own codecs under a
 * registry-aware NBT context, so every numeric tag type and every mod component that has a codec
 * survives. {@link #removed()} holds the keys of removed defaults. Components that have no codec
 * (transient, in-memory only) are never in {@code set}; they travel in {@link #origin()}.
 *
 * <p>{@code origin} is an opaque copy of the game stack the snapshot was read from, owned by the
 * snapshot and never mutated. When the platform turns a snapshot back into a game stack it starts
 * from {@code origin} and applies only the differences: a different type, a different count, a
 * component whose SNBT differs from the origin's, a component removed or added. A plugin that never
 * changes a stack therefore gets the original back bit for bit, including components the binding
 * cannot read. A snapshot built by a plugin (a new stack) has a {@code null} origin.
 *
 * <p>Immutable and safe to share between threads ({@code AnyThread}): every field is immutable and
 * {@link OpaqueOrigin} is never mutated. Equality and {@link #hashCode} ignore {@code origin} (the
 * identity of the data, not of the game object); the hash covers type and count only, so it stays
 * consistent with {@code equals} and with the game's own comparison, which can find two snapshots
 * equal whose component text differs. A clone keeps {@code origin}.
 *
 * <p>Writing back a snapshot whose {@code origin} is {@code null} onto a live game stack starts
 * from that live stack: components with no codec are never erased by it.
 *
 * @param typeKey the item's registry key, for example {@code minecraft:stone} or {@code
 *     create:andesite_alloy}; the empty stack is {@link #EMPTY_KEY}
 * @param count the stack size, 0 or more (0 only for the empty stack)
 * @param set component key to SNBT value, for components that differ from the item's defaults
 * @param removed keys of default components the stack removed
 * @param origin opaque platform copy or {@code null}, never printed
 */
public record ItemSnapshot(
        String typeKey,
        int count,
        Map<String, String> set,
        Set<String> removed,
        OpaqueOrigin origin) {

    /** The key of the empty stack, {@code minecraft:air}. */
    public static final String EMPTY_KEY = "minecraft:air";

    public ItemSnapshot {
        Objects.requireNonNull(typeKey, "typeKey");
        set = Map.copyOf(set);
        removed = Set.copyOf(removed);
        if (count < 0) {
            throw new IllegalArgumentException("count < 0: " + count);
        }
    }

    /** A snapshot of a new stack of {@code typeKey} with default components. */
    public static ItemSnapshot of(String typeKey, int count) {
        return new ItemSnapshot(typeKey, count, Map.of(), Set.of(), null);
    }

    /** Whether this is the empty stack (air or a count of zero). */
    public boolean isEmpty() {
        return count <= 0 || EMPTY_KEY.equals(typeKey);
    }

    /** The same data with another count; keeps the origin. */
    public ItemSnapshot withCount(int newCount) {
        return new ItemSnapshot(typeKey, newCount, set, removed, origin);
    }

    /** The same data without an origin: a copy that stands for a different game stack. */
    public ItemSnapshot withoutOrigin() {
        return new ItemSnapshot(typeKey, count, set, removed, null);
    }

    /** The same stack with one component set; keeps the origin. */
    public ItemSnapshot withComponent(String componentKey, String snbt) {
        var copy = new java.util.HashMap<>(set);
        copy.put(componentKey, snbt);
        var gone = new java.util.HashSet<>(removed);
        gone.remove(componentKey);
        return new ItemSnapshot(typeKey, count, copy, gone, origin);
    }

    /** The same stack with one component removed (or reset to the default); keeps the origin. */
    public ItemSnapshot withoutComponent(String componentKey, boolean removeDefault) {
        var copy = new java.util.HashMap<>(set);
        copy.remove(componentKey);
        var gone = new java.util.HashSet<>(removed);
        if (removeDefault) {
            gone.add(componentKey);
        }
        return new ItemSnapshot(typeKey, count, copy, gone, origin);
    }

    /** The same data with another type key; keeps the origin. */
    public ItemSnapshot withType(String newTypeKey) {
        return new ItemSnapshot(newTypeKey, count, set, removed, origin);
    }

    /** Whether type and components are equal, ignoring the count (Bukkit's {@code isSimilar}). */
    public boolean similarTo(ItemSnapshot other) {
        return typeKey.equals(other.typeKey)
                && set.equals(other.set)
                && removed.equals(other.removed);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ItemSnapshot other && count == other.count && similarTo(other);
    }

    @Override
    public int hashCode() {
        return Objects.hash(typeKey, count);
    }

    @Override
    public String toString() {
        return count
                + "x "
                + typeKey
                + (set.isEmpty() && removed.isEmpty() ? "" : set + "-" + removed);
    }
}
