// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A real player is about to place a painting or an item frame, fired on the main thread before the
 * entity joins the world (ADR-039; Bukkit {@code HangingPlaceEvent}). A cancel places nothing and
 * keeps the item, which the platform resends to the client.
 *
 * <p>Not {@link Vetoable}: no NeoForge event exists before the placement. Main-thread confined: a
 * handler must not retain the instance.
 */
public final class HangingPlace {

    private final PlayerBridge player;
    private final EntityBridge entity;
    private final String worldKey;
    private final BlockCoord support;
    private final BlockSide face;
    private final boolean offHand;
    private boolean cancelled;

    public HangingPlace(
            PlayerBridge player,
            EntityBridge entity,
            String worldKey,
            BlockCoord support,
            BlockSide face,
            boolean offHand) {
        this.player = player;
        this.entity = entity;
        this.worldKey = worldKey;
        this.support = support;
        this.face = face;
        this.offHand = offHand;
    }

    public PlayerBridge player() {
        return player;
    }

    /** The hanging entity; it is not in the world yet. */
    public EntityBridge entity() {
        return entity;
    }

    public String worldKey() {
        return worldKey;
    }

    /** The block it hangs on. */
    public BlockCoord support() {
        return support;
    }

    /** The clicked side of that block. */
    public BlockSide face() {
        return face;
    }

    public boolean offHand() {
        return offHand;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
