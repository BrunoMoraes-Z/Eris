// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/**
 * A skeleton horse trap is about to spring. Main thread; a handler must not retain the instance.
 */
public final class HorseTrap {

    private final EntityBridge horse;
    private final List<PlayerBridge> players;
    private boolean cancelled;

    public HorseTrap(EntityBridge horse, List<PlayerBridge> players) {
        this.horse = Objects.requireNonNull(horse, "horse");
        this.players = List.copyOf(players);
    }

    public EntityBridge horse() {
        return horse;
    }

    public List<PlayerBridge> players() {
        return players;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
