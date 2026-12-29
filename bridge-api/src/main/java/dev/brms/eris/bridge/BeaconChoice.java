// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A player is about to set the effects of a beacon. Main thread; a handler must not retain the
 * instance.
 */
public final class BeaconChoice {

    private final PlayerBridge player;
    private final BlockRef block;
    private Optional<String> primary;
    private Optional<String> secondary;
    private boolean consume;
    private boolean cancelled;

    public BeaconChoice(
            PlayerBridge player,
            BlockRef block,
            Optional<String> primary,
            Optional<String> secondary,
            boolean consume) {
        this.player = Objects.requireNonNull(player, "player");
        this.block = Objects.requireNonNull(block, "block");
        this.primary = Objects.requireNonNull(primary, "primary");
        this.secondary = Objects.requireNonNull(secondary, "secondary");
        this.consume = consume;
    }

    public PlayerBridge player() {
        return player;
    }

    public BlockRef block() {
        return block;
    }

    public Optional<String> primary() {
        return primary;
    }

    public void primary(Optional<String> primary) {
        this.primary = Objects.requireNonNull(primary, "primary");
    }

    public Optional<String> secondary() {
        return secondary;
    }

    public void secondary(Optional<String> secondary) {
        this.secondary = Objects.requireNonNull(secondary, "secondary");
    }

    /** Whether the payment is taken. */
    public boolean consume() {
        return consume;
    }

    public void consume(boolean consume) {
        this.consume = consume;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
