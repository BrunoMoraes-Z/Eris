// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** A player could not sleep in a bed. Main thread; a handler must not retain the instance. */
public final class BedFail {

    /** Why. */
    public enum Reason {
        NOT_POSSIBLE_HERE,
        NOT_POSSIBLE_NOW,
        TOO_FAR_AWAY,
        OBSTRUCTED,
        OTHER_PROBLEM,
        NOT_SAFE
    }

    private final PlayerBridge player;
    private final Reason reason;
    private final BlockRef block;
    private boolean explode;
    private Optional<String> messageJson;
    private boolean cancelled;

    public BedFail(
            PlayerBridge player,
            Reason reason,
            BlockRef block,
            boolean explode,
            Optional<String> messageJson) {
        this.player = Objects.requireNonNull(player, "player");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.block = Objects.requireNonNull(block, "block");
        this.explode = explode;
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
    }

    public PlayerBridge player() {
        return player;
    }

    public Reason reason() {
        return reason;
    }

    public BlockRef block() {
        return block;
    }

    /** Whether the bed explodes. */
    public boolean explode() {
        return explode;
    }

    public void explode(boolean explode) {
        this.explode = explode;
    }

    public Optional<String> messageJson() {
        return messageJson;
    }

    public void messageJson(Optional<String> messageJson) {
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
