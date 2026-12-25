// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * A real player's food level is about to change by eating, by the saturation effect or by
 * exhaustion, fired on the main thread before it changes (ADR-043; Bukkit {@code
 * FoodLevelChangeEvent}). A cancel leaves food and saturation alone; an item being eaten is still
 * used up, as on Paper.
 *
 * <p>Peaceful difficulty, {@link PlayerBridge#setFoodLevel(int)} and mods that write the food data
 * themselves do not come through here. Not {@link Vetoable}: no NeoForge event exists. Main-thread
 * confined: a handler must not retain the instance.
 */
public final class FoodChange {

    private final PlayerBridge player;
    private final Supplier<ItemSnapshot> itemReader;
    private Optional<ItemSnapshot> item;
    private int foodLevel;
    private boolean cancelled;

    /**
     * @param foodLevel the level the game would set, before the game's own limit of 20
     * @param item gives the eaten stack, called at most once, on the main thread, during the event;
     *     null when no item is eaten (exhaustion, cake, effect)
     */
    public FoodChange(PlayerBridge player, int foodLevel, Supplier<ItemSnapshot> item) {
        this.player = Objects.requireNonNull(player, "player");
        this.foodLevel = foodLevel;
        this.itemReader = item;
        this.item = item == null ? Optional.empty() : null;
    }

    /** The player; {@link PlayerBridge#foodLevel()} still answers the old level. */
    public PlayerBridge player() {
        return player;
    }

    /**
     * The new food level. It may be above 20 for a player who eats when nearly full: Paper reports
     * it that way, and the platform applies the limit afterwards.
     */
    public int foodLevel() {
        return foodLevel;
    }

    /** Replaces the new level; the platform limits it to 0 to 20 when it applies it. */
    public void foodLevel(int foodLevel) {
        this.foodLevel = foodLevel;
    }

    /** The eaten stack before it is used up, read-only; empty when no item is eaten. */
    @SuppressWarnings("OptionalAssignedToNull") // null means "not read yet"
    public Optional<ItemSnapshot> item() {
        if (item == null) {
            item = Optional.of(itemReader.get());
        }
        return item;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
