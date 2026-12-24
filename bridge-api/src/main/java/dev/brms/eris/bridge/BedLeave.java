// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A real, sleeping player is about to leave the bed, for whatever reason: the button, the morning,
 * damage, a teleport or a disconnect (ADR-043; Bukkit {@code PlayerBedLeaveEvent}). Fired on the
 * main thread before anything changes. A cancel keeps the player asleep.
 *
 * <p>Not {@link Vetoable}: NeoForge's event cannot be cancelled. Main-thread confined: a handler
 * must not retain the instance.
 */
public final class BedLeave {

    private final PlayerBridge player;
    private final BlockRef bed;
    private boolean cancelled;

    public BedLeave(PlayerBridge player, BlockRef bed) {
        this.player = Objects.requireNonNull(player, "player");
        this.bed = Objects.requireNonNull(bed, "bed");
    }

    public PlayerBridge player() {
        return player;
    }

    /** The bed, or the player's own block when the game no longer knows the bed. */
    public BlockRef bed() {
        return bed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
