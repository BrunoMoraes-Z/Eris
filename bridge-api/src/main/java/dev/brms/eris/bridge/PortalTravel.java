// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real player or an entity is about to travel through a portal of the game or of a mod (ADR-064).
 * Bukkit: {@code PlayerPortalEvent} when {@link #entity()} is a {@link PlayerBridge}, else {@code
 * EntityPortalEvent}. Fired before a portal is searched or built on the other side. A cancel leaves
 * the entity where it is; its portal cooldown has already started, as on Paper. A player's {@link
 * EntityTeleport} with the same reason follows once the arrival place is known.
 *
 * <p>For {@link TeleportReason#NETHER_PORTAL} {@link #to()} is the centre of the search, not the
 * place of arrival, and its rotation is not used. For {@link TeleportReason#END_PORTAL} it is the
 * place of arrival, and the radii are 0 and not used. The End platform has been built by then.
 *
 * <p>{@link TeleportReason#END_GATEWAY} is an End gateway: {@link #to()} is the place of arrival,
 * {@link #gateway()} the block, the radii are 0 and {@link #canCreatePortal()} is false.
 *
 * <p>{@link TeleportReason#UNKNOWN} is a mod's portal that leads to another dimension. {@link
 * #to()} is the place of arrival the mod computed, and whatever the mod built there exists already.
 * The radii are 0, {@link #canCreatePortal()} is false, and edits of the three do nothing.
 *
 * <p>Not {@link Vetoable}: NeoForge posts its travel event later, and a mod may still refuse there.
 * Main-thread confined: a handler must not retain the instance.
 */
public final class PortalTravel {

    private final EntityBridge entity;
    private final LocationRecord from;
    private final TeleportReason reason;
    private LocationRecord to;
    private int searchRadius;
    private int creationRadius;
    private boolean canCreatePortal = true;
    private BlockRef gateway;
    private boolean cancelled;

    /**
     * Creates the payload of a portal of the game.
     *
     * @param reason {@link TeleportReason#NETHER_PORTAL} or {@link TeleportReason#END_PORTAL}
     * @param searchRadius the game's own radius for an existing portal, in blocks
     * @param creationRadius the game's own radius for the place of a new portal, in blocks
     */
    public PortalTravel(
            EntityBridge entity,
            LocationRecord from,
            LocationRecord to,
            TeleportReason reason,
            int searchRadius,
            int creationRadius) {
        if (reason != TeleportReason.NETHER_PORTAL && reason != TeleportReason.END_PORTAL) {
            throw new IllegalArgumentException("not a portal of the game: " + reason);
        }
        this.entity = Objects.requireNonNull(entity, "entity");
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
        this.reason = reason;
        searchRadius(searchRadius);
        creationRadius(creationRadius);
    }

    private PortalTravel(
            EntityBridge entity, LocationRecord from, LocationRecord to, TeleportReason reason) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
        this.reason = reason;
        this.canCreatePortal = false;
    }

    /**
     * Creates the payload of a mod's portal, with {@link TeleportReason#UNKNOWN}.
     *
     * @param to the place of arrival the mod computed, in another dimension
     */
    public static PortalTravel throughModPortal(
            EntityBridge entity, LocationRecord from, LocationRecord to) {
        return new PortalTravel(entity, from, to, TeleportReason.UNKNOWN);
    }

    /**
     * Creates the payload of a travel through an End gateway (ADR-071), with {@link
     * TeleportReason#END_GATEWAY}. No portal is searched or built, as for a mod's portal.
     */
    public static PortalTravel throughEndGateway(
            EntityBridge entity, LocationRecord from, LocationRecord to, BlockRef gateway) {
        PortalTravel travel = new PortalTravel(entity, from, to, TeleportReason.END_GATEWAY);
        travel.gateway = Objects.requireNonNull(gateway, "gateway");
        return travel;
    }

    /** The End gateway block, for {@link TeleportReason#END_GATEWAY} only. */
    public java.util.Optional<BlockRef> gateway() {
        return java.util.Optional.ofNullable(gateway);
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

    /** Changes the destination, possibly to another world. A world that is gone changes nothing. */
    public void to(LocationRecord to) {
        this.to = Objects.requireNonNull(to, "to must not be null; cancel the travel instead");
    }

    /** Nether portal, End portal, End gateway, or {@link TeleportReason#UNKNOWN} for a mod's. */
    public TeleportReason reason() {
        return reason;
    }

    /** How far from {@link #to()} an existing portal is accepted. */
    public int searchRadius() {
        return searchRadius;
    }

    /** A negative radius counts as 0. */
    public void searchRadius(int blocks) {
        this.searchRadius = Math.max(0, blocks);
    }

    /** How far from {@link #to()} a new portal may be placed. */
    public int creationRadius() {
        return creationRadius;
    }

    /** A negative radius counts as 0. */
    public void creationRadius(int blocks) {
        this.creationRadius = Math.max(0, blocks);
    }

    /** Whether a portal is built when none is found; if not, the entity stays where it is. */
    public boolean canCreatePortal() {
        return canCreatePortal;
    }

    public void canCreatePortal(boolean canCreatePortal) {
        this.canCreatePortal = canCreatePortal;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
