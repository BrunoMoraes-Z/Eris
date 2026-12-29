// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * An entity is about to move because of the game (a command, an ender pearl, a chorus fruit), fired
 * on the main thread before the move. The binding may change the destination or cancel; the
 * platform honours both.
 *
 * <p>Never fired for a move the binding requested through {@link EntityBridge#teleport}: those
 * already went through the Bukkit event, and firing again would show plugins the same teleport
 * twice. Confined to the main thread like {@link PlayerChat}.
 *
 * <p>NeoForge mapping (verified in 21.1.268): the cancellable {@code EntityTeleportEvent}
 * subclasses; after the hook returns, a changed {@link #to()} becomes the event's target and {@link
 * #cancelled()} becomes {@code setCanceled(true)}. Travel through a portal is {@link PortalTravel}
 * first.
 */
public final class EntityTeleport implements Vetoable {

    private final EntityBridge entity;
    private final LocationRecord from;
    private final TeleportReason reason;
    private LocationRecord to;
    private final boolean vetoed;
    private final BlockRef gateway;
    private boolean cancelled;

    /**
     * Creates the payload for an event a mod cancelled when {@code vetoed} is true (ADR-028). A
     * vetoed payload starts cancelled; the platform discards whatever the plugins do to it.
     */
    public EntityTeleport(
            EntityBridge entity,
            LocationRecord from,
            LocationRecord to,
            TeleportReason reason,
            boolean vetoed) {
        this(entity, from, to, reason, vetoed, null);
    }

    /** As above; {@code gateway} is the End gateway that moves the entity, else {@code null}. */
    public EntityTeleport(
            EntityBridge entity,
            LocationRecord from,
            LocationRecord to,
            TeleportReason reason,
            boolean vetoed,
            BlockRef gateway) {
        this.gateway = gateway;
        this.entity = entity;
        this.from = from;
        this.to = java.util.Objects.requireNonNull(to, "to must not be null");
        this.reason = reason;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    /** Creates the payload for an event no mod cancelled ({@code vetoed = false}). */
    public EntityTeleport(
            EntityBridge entity, LocationRecord from, LocationRecord to, TeleportReason reason) {
        this(entity, from, to, reason, false);
    }

    public EntityBridge entity() {
        return entity;
    }

    public LocationRecord from() {
        return from;
    }

    public LocationRecord to() {
        return to;
    }

    public void to(LocationRecord to) {
        this.to =
                java.util.Objects.requireNonNull(
                        to, "to must not be null; cancel the teleport instead");
    }

    public TeleportReason reason() {
        return reason;
    }

    /** The End gateway block that moves the entity (ADR-071). */
    public java.util.Optional<BlockRef> gateway() {
        return java.util.Optional.ofNullable(gateway);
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
