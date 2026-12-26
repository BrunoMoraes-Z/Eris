// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * The game is about to build a nether portal or the End platform (ADR-064; Bukkit {@code
 * PortalCreateEvent}), fired before any block changes. A cancel builds nothing: a fire that would
 * have lit a frame keeps burning, and a traveller of {@link Reason#NETHER_PAIR} stays where it is.
 *
 * <p>Not {@link Vetoable}: a portal a mod refused fires nothing. Main-thread confined: a handler
 * must not retain the instance.
 */
public final class PortalCreate {

    /** Bukkit's {@code PortalCreateEvent.CreateReason}. */
    public enum Reason {
        /** Fire inside an obsidian frame. */
        FIRE,
        /** A nether portal for an entity that found none on the other side. */
        NETHER_PAIR,
        /** The obsidian platform of an entity that enters the End. */
        END_PLATFORM
    }

    private final Reason reason;
    private final String worldKey;
    private final Optional<EntityBridge> entity;
    private final BlockChanges blocks;
    private boolean cancelled;

    /**
     * @param entity the traveller; empty for {@link Reason#FIRE}, whose source is not known
     * @param blocks the blocks to be set and, for {@link Reason#FIRE}, the frame with the states it
     *     has; empty when the End platform already stands. The platform ignores edits of it
     */
    public PortalCreate(
            Reason reason, String worldKey, Optional<EntityBridge> entity, BlockChanges blocks) {
        this.reason = Objects.requireNonNull(reason, "reason");
        this.worldKey = Objects.requireNonNull(worldKey, "worldKey");
        this.entity = Objects.requireNonNull(entity, "entity");
        this.blocks = Objects.requireNonNull(blocks, "blocks");
    }

    public Reason reason() {
        return reason;
    }

    /** The world the portal is built in. */
    public String worldKey() {
        return worldKey;
    }

    public Optional<EntityBridge> entity() {
        return entity;
    }

    /** What is built; for reading only. */
    public BlockChanges blocks() {
        return blocks;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
