// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * Fire is about to appear at {@code position}, fired on the main thread before the block changes
 * (ADR-039; Bukkit {@code BlockIgniteEvent}). A cancel leaves the block as it is.
 *
 * <p>World-driven causes fire for every source, mod fluids and mod explosions included. The two
 * items a player lights a fire with fire for real players only (ADR-016), with the player as the
 * entity: flint and steel as {@link Cause#FLINT_AND_STEEL}, a fire charge as {@link
 * Cause#FIREBALL}, as on Paper. A {@code FIREBALL} is therefore either a flying fireball or a
 * player's charge.
 *
 * <p>It is decided at the action site after every mod listener, so it is not {@link Vetoable}: when
 * a mod prevented the ignition there is nothing to deliver.
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class BlockIgnite {

    /** Why the fire appears; the names are Bukkit's {@code IgniteCause} constants. */
    public enum Cause {
        LAVA,
        FLINT_AND_STEEL,
        SPREAD,
        LIGHTNING,
        FIREBALL,
        EXPLOSION
    }

    private final String worldKey;
    private final BlockCoord position;
    private final Cause cause;
    private final Optional<BlockCoord> source;
    private final Optional<EntityBridge> entity;
    private boolean cancelled;

    /**
     * @param source the igniting block (the spreading fire, the lava), empty when an entity or an
     *     explosion ignites
     * @param entity the igniting entity: the player, the lightning bolt, the fireball's owner when
     *     it has one and otherwise the fireball, the exploding entity
     */
    public BlockIgnite(
            String worldKey,
            BlockCoord position,
            Cause cause,
            Optional<BlockCoord> source,
            Optional<EntityBridge> entity) {
        this.worldKey = worldKey;
        this.position = position;
        this.cause = cause;
        this.source = source;
        this.entity = entity;
    }

    public String worldKey() {
        return worldKey;
    }

    /** Where the fire would appear. */
    public BlockCoord position() {
        return position;
    }

    public Cause cause() {
        return cause;
    }

    public Optional<BlockCoord> source() {
        return source;
    }

    public Optional<EntityBridge> entity() {
        return entity;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
