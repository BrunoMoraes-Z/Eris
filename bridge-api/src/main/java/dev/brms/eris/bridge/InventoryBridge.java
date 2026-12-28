// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;

/**
 * A container: a player's inventory, an ender chest, a block's container or a plugin-made one
 * (ADR-020). Slot access only; Bukkit's higher-level operations ({@code addItem}, {@code
 * removeItem}, {@code contains}) are built over it in the binding with Paper's algorithms, so
 * stacking rules live in one place.
 *
 * <p>Identity: two {@code InventoryBridge} objects are {@code equals} exactly when they wrap the
 * same container, so the binding can key wrappers by it. Slot layout of a player inventory is
 * Bukkit's and the game's, which agree: 0 to 8 hotbar, 9 to 35 main, 36 to 39 boots, leggings,
 * chestplate, helmet, 40 off hand.
 *
 * <p>Threads: a container of the game (a player's, a block's, an entity's, a mod's) belongs to the
 * main thread. Reads are {@link MainThread} too, because such a container is mutated by the tick,
 * and the platform throws {@code Asynchronous inventory ...!} elsewhere.
 *
 * <p>Exception (ADR-009 Amendment E): the methods of a container made by {@link
 * ItemBridge#createContainer}, and the {@link LiveStack} writes into it, may be called from any
 * thread, as on Paper, which guards none of them. {@link #nativeHandle} is not part of the
 * exception. While a player has such a container open, an off-thread write races with the player's
 * clicks and with the server thread reading the stacks. A click can also move a stack object out of
 * the container (a hotbar swap), and a {@link LiveStack} taken before still writes to that object,
 * wherever it is now, as on Paper. One race is Eris's own: {@link LiveStack#set} with another item
 * type replaces the slot in two steps (see there). A plugin that hands the container to the server
 * thread through the scheduler gets the usual visibility of what it wrote.
 */
public interface InventoryBridge {

    /** Number of slots. */
    @MainThread
    int size();

    /**
     * The stack in a slot; an empty snapshot for an empty slot, never {@code null}. The snapshot is
     * a copy: changing the container later does not change it.
     */
    @MainThread
    ItemSnapshot get(int slot);

    /**
     * The slot as stored, without generating a pending loot table where the platform can read it
     * that way; otherwise the same as {@link #get}. A copy, never {@code null}. For reads only:
     * never base a write on it.
     */
    @MainThread
    default ItemSnapshot peek(int slot) {
        return get(slot);
    }

    /**
     * The stack object in a slot (ADR-049), or {@code null} for an empty slot. It stays the same
     * object when the slot later holds another stack. For a container that only adapts another
     * storage, the platform decides what a write through it reaches. Pairs with {@link #get}.
     */
    @MainThread
    LiveStack live(int slot);

    /**
     * Like {@link #live}, but pairs with {@link #peek}: it does not generate a pending loot table
     * where the platform can read the slot that way. Unlike {@link #peek}, the result is the stored
     * stack and may be written.
     */
    @MainThread
    LiveStack peekLive(int slot);

    /**
     * Replaces the stack in a slot (an empty snapshot clears it) and marks the container changed so
     * the game syncs it to viewers. The write uses the lossless rule of {@link ItemSnapshot}.
     */
    @MainThread
    void set(int slot, ItemSnapshot stack);

    /** The largest stack the container accepts in a slot, 64 by default. */
    @MainThread
    int maxStackSize();

    /** The menu type key, such as {@code minecraft:generic_9x3}, or empty when it has none. */
    @MainThread
    Optional<String> menuTypeKey();

    /**
     * The entity that owns the container: a player for a player inventory or ender chest, a
     * villager or minecart for theirs; empty for a block container or a plugin-made one.
     */
    @MainThread
    Optional<EntityBridge> holderEntity();

    /** The block that owns the container, or empty. */
    @MainThread
    Optional<LocationRecord> holderBlock();

    /** Players that currently have this container open, in open order. */
    @MainThread
    List<PlayerBridge> viewers();

    /** Empties every slot. */
    @MainThread
    void clear();

    /**
     * The live game container, opaque. {@code null} when it no longer exists. Only the platform and
     * the CraftBukkit layer may call it (ADR-012, G3).
     */
    @MainThread
    Object nativeHandle();

    /** The anvil side when this is the container of an anvil view (ADR-070), else empty. */
    @MainThread
    default Optional<AnvilState> anvil() {
        return Optional.empty();
    }

    /** The merchant side when this is the container of a trading view (ADR-070), else empty. */
    @MainThread
    default Optional<MerchantBridge> merchant() {
        return Optional.empty();
    }

    /**
     * The enchanting side when this is the container of an enchanting view (ADR-070), else empty.
     */
    @MainThread
    default Optional<EnchantState> enchanting() {
        return Optional.empty();
    }

    /**
     * For a crafting or smithing container, the key of the recipe that matches the inputs
     * <b>now</b>, never the one used last (ADR-070); empty otherwise. It may name a recipe that
     * {@link RecipeDirectory#byKey} does not know.
     */
    @MainThread
    default Optional<String> recipeKey() {
        return Optional.empty();
    }
}
