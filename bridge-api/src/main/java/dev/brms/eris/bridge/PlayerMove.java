// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player's position or look changed by a movement packet, fired on the main thread before the
 * move is committed (ADR-030). The binding may rewrite the destination or cancel; the platform
 * honours both after the hook returns.
 *
 * <p>Fired only when {@link MoveThreshold#exceeds} holds against the last position the hook
 * reported, so {@link #from()} is that last position, not the position of the previous packet. A
 * cancel puts the player back at {@link #from()}; a changed {@link #to()} makes the platform
 * teleport the player there with cause {@code PLUGIN}. There is no mod veto to relay (NeoForge has
 * no movement event), so this payload is not {@link Vetoable}.
 *
 * <p>Confined to the main thread: the platform creates one per event, reads the outcome back before
 * returning, and nobody may keep or share it.
 */
public final class PlayerMove {

    private final PlayerBridge player;
    private final LocationRecord from;
    private LocationRecord to;
    private boolean cancelled;

    public PlayerMove(PlayerBridge player, LocationRecord from, LocationRecord to) {
        this.player = Objects.requireNonNull(player, "player");
        this.from = Objects.requireNonNull(from, "from");
        this.to = Objects.requireNonNull(to, "to");
    }

    public PlayerBridge player() {
        return player;
    }

    /** The last position the hook reported for this player. */
    public LocationRecord from() {
        return from;
    }

    /** The packet position. */
    public LocationRecord to() {
        return to;
    }

    /**
     * Changes the destination; a value that differs from the original makes the platform teleport.
     */
    public void to(LocationRecord to) {
        this.to = Objects.requireNonNull(to, "to must not be null; cancel the move instead");
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** True puts the player back at {@link #from()}. */
    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
