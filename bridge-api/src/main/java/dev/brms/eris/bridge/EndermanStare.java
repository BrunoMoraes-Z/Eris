// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An enderman is about to take a look as a challenge. It starts cancelled when the game would not.
 * The platform does not ask at all when a mod already refused ({@code
 * CommonHooks#shouldSuppressEnderManAnger} answered true). Main thread; a handler must not retain
 * the instance.
 */
public final class EndermanStare {

    private final EntityBridge enderman;
    private final PlayerBridge player;
    private boolean cancelled;

    public EndermanStare(EntityBridge enderman, PlayerBridge player, boolean cancelled) {
        this.enderman = Objects.requireNonNull(enderman, "enderman");
        this.player = Objects.requireNonNull(player, "player");
        this.cancelled = cancelled;
    }

    public EntityBridge enderman() {
        return enderman;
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
