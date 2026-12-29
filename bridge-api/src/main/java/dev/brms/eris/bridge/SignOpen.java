// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** The editor of a sign is about to open. Main thread; a handler must not retain the instance. */
public final class SignOpen {

    /** Why it opens. */
    public enum Cause {
        PLACE,
        INTERACT,
        PLUGIN,
        UNKNOWN
    }

    private final PlayerBridge player;
    private final BlockRef block;
    private final boolean front;
    private final Cause cause;
    private boolean cancelled;

    public SignOpen(PlayerBridge player, BlockRef block, boolean front, Cause cause) {
        this.player = Objects.requireNonNull(player, "player");
        this.block = Objects.requireNonNull(block, "block");
        this.front = front;
        this.cause = Objects.requireNonNull(cause, "cause");
    }

    public PlayerBridge player() {
        return player;
    }

    public BlockRef block() {
        return block;
    }

    public boolean front() {
        return front;
    }

    public Cause cause() {
        return cause;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
