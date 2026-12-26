// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * An entity is about to act on the block at {@code position} by touching it, fired on the main
 * thread before anything changes (ADR-045). Bukkit has two events for it: {@code
 * PlayerInteractEvent} with the action {@code PHYSICAL} when {@link #entity()} is a player, {@code
 * EntityInteractEvent} otherwise; the binding chooses. A cancel leaves the block as it is. When the
 * same act also changes the block and both are reported, {@link EntityBlockChange} follows, only if
 * this was allowed.
 *
 * <p>A player's click on a block is {@link PlayerInteract} and on an entity {@link EntityInteract},
 * not this. Not {@link Vetoable}. Main-thread confined: a handler must not retain the instance.
 */
public final class EntityBlockUse {

    private final EntityBridge entity;
    private final String worldKey;
    private final BlockCoord position;
    private boolean cancelled;

    public EntityBlockUse(EntityBridge entity, String worldKey, BlockCoord position) {
        this.entity = entity;
        this.worldKey = worldKey;
        this.position = position;
    }

    /** The entity; a {@link PlayerBridge} for a real player. */
    public EntityBridge entity() {
        return entity;
    }

    public String worldKey() {
        return worldKey;
    }

    /** The block that is touched. */
    public BlockCoord position() {
        return position;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
