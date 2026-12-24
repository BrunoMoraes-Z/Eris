// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A real player died (ADR-044; Bukkit {@code PlayerDeathEvent}), fired on the main thread right
 * after the last mod had the chance to prevent the death and before the game does anything about
 * it: the inventory is still full and the death message is not sent.
 *
 * <p>{@link #drops()} lists what the game is going to drop from the inventory. It is empty when the
 * game keeps the inventory. What mods add or take while the game drops the items comes later and is
 * not in it.
 *
 * <p>After the handlers returned the platform gives every item exactly one place, as Paper does:
 * unless the inventory is kept, the list decides and not what the plugins left in the inventory. A
 * listed stack falls even if a plugin emptied its slot, and one taken out of the list is gone from
 * the inventory too. Keeping items the game would drop is not supported: they fall, once.
 *
 * <p>Not {@link Vetoable}: a death a mod prevented does not come here. Main-thread confined: a
 * handler must not retain the instance.
 */
public final class PlayerDeath {

    private final PlayerBridge player;
    private final String damageTypeKey;
    private final Optional<EntityBridge> killer;
    private final DeathDrops drops;
    private final boolean gameKeepsInventory;
    private boolean keepInventory;
    private List<ItemSnapshot> itemsToKeep = List.of();
    private boolean cancelled;

    public PlayerDeath(
            PlayerBridge player,
            String damageTypeKey,
            Optional<EntityBridge> killer,
            DeathDrops drops,
            boolean gameKeepsInventory) {
        this.player = player;
        this.damageTypeKey = damageTypeKey;
        this.killer = killer;
        this.drops = Objects.requireNonNull(drops, "drops");
        this.gameKeepsInventory = gameKeepsInventory;
        this.keepInventory = gameKeepsInventory;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The damage type key, for example {@code minecraft:fall}. */
    public String damageTypeKey() {
        return damageTypeKey;
    }

    /** The entity that dealt the final blow, if any. */
    public Optional<EntityBridge> killer() {
        return killer;
    }

    /** The items about to leave the inventory, editable while the hook runs. */
    public DeathDrops drops() {
        return drops;
    }

    /** Whether the game keeps the inventory: the {@code keepInventory} rule, or a spectator. */
    public boolean gameKeepsInventory() {
        return gameKeepsInventory;
    }

    /** What the plugins ask for; starts as {@link #gameKeepsInventory()}. */
    public boolean keepInventory() {
        return keepInventory;
    }

    /**
     * False under the game's rule empties the inventory, as on Paper. True against it is not
     * supported: what is in the inventory falls.
     */
    public void keepInventory(boolean keep) {
        this.keepInventory = keep;
    }

    /** Single stacks a plugin asks to keep; read only when the inventory is not kept. */
    public List<ItemSnapshot> itemsToKeep() {
        return itemsToKeep;
    }

    public void itemsToKeep(List<ItemSnapshot> stacks) {
        this.itemsToKeep = List.copyOf(stacks);
    }

    public boolean cancelled() {
        return cancelled;
    }

    /**
     * Reviving the player is not supported: the death goes on, every edit is discarded and what is
     * in the inventory falls.
     */
    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
