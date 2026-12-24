// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A real player is about to finish eating, drinking or otherwise using up an item, fired on the
 * main thread before the item acts (ADR-043; Bukkit {@code PlayerItemConsumeEvent}). A cancel ends
 * the use with the item and the player untouched, and the platform resends the inventory, health
 * and food to the client, which predicted the use.
 *
 * <p>Not {@link Vetoable}: NeoForge's own event comes after the item acted. Main-thread confined: a
 * handler must not retain the instance.
 */
public final class ItemConsume {

    private final PlayerBridge player;
    private final boolean offHand;
    private final Supplier<ItemSnapshot> itemReader;
    private ItemSnapshot item;
    private boolean itemEdited;
    private Optional<ItemSnapshot> replacement = Optional.empty();
    private boolean cancelled;

    /**
     * @param item gives the used stack; called at most once, on the main thread, during the event
     */
    public ItemConsume(PlayerBridge player, boolean offHand, Supplier<ItemSnapshot> item) {
        this.player = Objects.requireNonNull(player, "player");
        this.offHand = offHand;
        this.itemReader = Objects.requireNonNull(item, "item");
    }

    public PlayerBridge player() {
        return player;
    }

    public boolean offHand() {
        return offHand;
    }

    /** The used stack, or the one a handler put in its place. */
    public ItemSnapshot item() {
        if (item == null) {
            item = itemReader.get();
        }
        return item;
    }

    /**
     * Uses another stack instead: its effects apply and what is left of <em>it</em> goes to the
     * hand, over the stack that was there, as on Paper. Call it only for a real change.
     */
    public void item(ItemSnapshot item) {
        this.item = Objects.requireNonNull(item, "item");
        this.itemEdited = true;
    }

    /** Whether {@link #item(ItemSnapshot)} was called. */
    public boolean itemEdited() {
        return itemEdited;
    }

    /** What the hand holds afterwards instead of the game's result; empty for the game's own. */
    public Optional<ItemSnapshot> replacement() {
        return replacement;
    }

    /** Sets or clears the replacement; it covers the whole stack in the hand, as on Paper. */
    public void replacement(Optional<ItemSnapshot> replacement) {
        this.replacement = Objects.requireNonNull(replacement, "replacement");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
