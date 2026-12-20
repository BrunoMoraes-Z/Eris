// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * A player right-clicked an entity, fired on the main thread before the entity reacts. Cancelling
 * leaves the entity untouched. {@code at} is the click position relative to the entity for the "at
 * entity" interaction (armor stands and any entity the client targets precisely), {@code null} for
 * the plain one. Real players only (ADR-016's safe default).
 *
 * <p>Main-thread confined: a handler must not retain the instance.
 */
public final class EntityInteract implements Vetoable {

    private final PlayerBridge player;
    private final EntityBridge target;
    private final boolean offHand;
    private final Optional<Vec3d> at;
    private final ItemSnapshot item;
    private final boolean vetoed;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public EntityInteract(
            PlayerBridge player,
            EntityBridge target,
            boolean offHand,
            Optional<Vec3d> at,
            ItemSnapshot item,
            boolean vetoed) {
        this.player = player;
        this.target = target;
        this.offHand = offHand;
        this.at = at;
        this.item = item;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public EntityInteract(
            PlayerBridge player,
            EntityBridge target,
            boolean offHand,
            Optional<Vec3d> at,
            ItemSnapshot item) {
        this(player, target, offHand, at, item, false);
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge target() {
        return target;
    }

    public boolean offHand() {
        return offHand;
    }

    /** The click position relative to the entity; empty for the plain interaction. */
    public Optional<Vec3d> at() {
        return at;
    }

    public ItemSnapshot item() {
        return item;
    }

    /**
     * Whether a mod cancelled the NeoForge event before the bridge ran (ADR-028). When true the
     * game action stays cancelled whatever a plugin writes to this payload: the platform applies
     * nothing. Set at construction, so it is safe to read from the main thread only like the rest
     * of the payload.
     */
    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
