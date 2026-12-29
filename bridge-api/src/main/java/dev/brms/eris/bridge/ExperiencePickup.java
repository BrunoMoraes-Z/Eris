// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A player is about to pick up an experience orb. Main thread; a handler must not retain the
 * instance.
 */
public final class ExperiencePickup {

    private final PlayerBridge player;
    private final EntityBridge orb;
    private boolean cancelled;

    public ExperiencePickup(PlayerBridge player, EntityBridge orb) {
        this.player = Objects.requireNonNull(player, "player");
        this.orb = Objects.requireNonNull(orb, "orb");
    }

    public PlayerBridge player() {
        return player;
    }

    public EntityBridge orb() {
        return orb;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
