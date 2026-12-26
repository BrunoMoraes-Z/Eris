// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * An entity is about to change the block at {@code position}, fired on the main thread before the
 * block changes (ADR-045; Bukkit {@code EntityChangeBlockEvent}, or {@code EntityBreakDoorEvent}
 * for {@link Kind#BREAK_DOOR}). A cancel leaves the block as it is. The entity may not be in the
 * world yet: a falling block is reported before it is added.
 *
 * <p>Not {@link Vetoable}: when a mod or the mob griefing rule prevented the change there is
 * nothing to deliver. Main-thread confined: a handler must not retain the instance.
 */
public final class EntityBlockChange {

    /** Which Bukkit event it is. */
    public enum Kind {
        CHANGE,
        /** A living entity finished breaking a door. */
        BREAK_DOOR
    }

    private final Kind kind;
    private final EntityBridge entity;
    private final String worldKey;
    private final BlockCoord position;
    private final Supplier<String> original;
    private String newState;
    private boolean cancelled;

    /**
     * @param newState gives the state the block is about to have, in the command form; called at
     *     most once, on the main thread, and only when a handler reads {@link #newState()}. For a
     *     removal it is what the block's fluid leaves behind, usually {@code minecraft:air}
     */
    public EntityBlockChange(
            Kind kind,
            EntityBridge entity,
            String worldKey,
            BlockCoord position,
            Supplier<String> newState) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.entity = entity;
        this.worldKey = worldKey;
        this.position = position;
        this.original = newState;
    }

    public Kind kind() {
        return kind;
    }

    /** The mob, projectile, falling block, vehicle or real player that changes the block. */
    public EntityBridge entity() {
        return entity;
    }

    public String worldKey() {
        return worldKey;
    }

    /** The block that changes. */
    public BlockCoord position() {
        return position;
    }

    /** The state to be set, read-only: Bukkit offers no setter. */
    public String newState() {
        if (newState == null) {
            newState = original.get();
        }
        return newState;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
