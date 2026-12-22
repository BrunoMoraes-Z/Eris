// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * A painting, item frame or other block-attached entity is about to break, fired on the main thread
 * before it is removed (ADR-039; Bukkit {@code HangingBreakEvent}, or {@code
 * HangingBreakByEntityEvent} when {@link #remover()} is present). A cancel keeps the entity. Fires
 * for every source. Knocking the item out of a frame is {@link ObjectDamage}, not this.
 *
 * <p>Not {@link Vetoable}: when a mod made the entity invulnerable there is nothing to deliver.
 * Main-thread confined: a handler must not retain the instance.
 */
public final class HangingBreak {

    /** Why it breaks; the names are Bukkit's {@code RemoveCause} constants. */
    public enum Cause {
        ENTITY,
        EXPLOSION,
        OBSTRUCTION,
        PHYSICS,
        DEFAULT
    }

    private final EntityBridge entity;
    private final Cause cause;
    private final Optional<EntityBridge> remover;
    private boolean cancelled;

    /**
     * @param remover the responsible entity: the shooter of an arrow when known, otherwise the
     *     direct one
     */
    public HangingBreak(EntityBridge entity, Cause cause, Optional<EntityBridge> remover) {
        this.entity = entity;
        this.cause = cause;
        this.remover = remover;
    }

    public EntityBridge entity() {
        return entity;
    }

    public Cause cause() {
        return cause;
    }

    public Optional<EntityBridge> remover() {
        return remover;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
