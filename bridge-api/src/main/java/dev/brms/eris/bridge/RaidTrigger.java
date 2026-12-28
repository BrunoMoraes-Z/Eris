// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A player is about to start a raid, or to add omen to one (ADR-070). */
public final class RaidTrigger {

    private final RaidBridge raid;
    private final PlayerBridge player;
    private boolean cancelled;

    public RaidTrigger(RaidBridge raid, PlayerBridge player) {
        this.raid = Objects.requireNonNull(raid, "raid");
        this.player = Objects.requireNonNull(player, "player");
    }

    public RaidBridge raid() {
        return raid;
    }

    public PlayerBridge player() {
        return player;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
