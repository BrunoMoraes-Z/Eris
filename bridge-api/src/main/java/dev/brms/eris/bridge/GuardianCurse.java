// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An elder guardian is about to curse a player. Main thread; a handler must not retain the
 * instance.
 */
public final class GuardianCurse {

    private final EntityBridge guardian;
    private final PlayerBridge player;
    private boolean cancelled;

    public GuardianCurse(EntityBridge guardian, PlayerBridge player) {
        this.guardian = Objects.requireNonNull(guardian, "guardian");
        this.player = Objects.requireNonNull(player, "player");
    }

    public EntityBridge guardian() {
        return guardian;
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
