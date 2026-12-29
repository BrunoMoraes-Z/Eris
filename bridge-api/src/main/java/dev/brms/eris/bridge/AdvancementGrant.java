// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A player is about to get a criterion, or has finished an advancement (ADR-069). Main thread; a
 * handler must not retain the instance.
 */
public final class AdvancementGrant {

    private final PlayerBridge player;
    private final AdvancementView advancement;
    private final Optional<String> criterion;
    private Optional<String> messageJson;
    private final boolean cancellable;
    private boolean cancelled;

    public AdvancementGrant(
            PlayerBridge player,
            AdvancementView advancement,
            Optional<String> criterion,
            Optional<String> messageJson) {
        this.player = Objects.requireNonNull(player, "player");
        this.advancement = Objects.requireNonNull(advancement, "advancement");
        this.criterion = Objects.requireNonNull(criterion, "criterion");
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
        this.cancellable = criterion.isPresent();
    }

    public PlayerBridge player() {
        return player;
    }

    public AdvancementView advancement() {
        return advancement;
    }

    /** Empty when the advancement is done. */
    public Optional<String> criterion() {
        return criterion;
    }

    /** The chat line of a done advancement. */
    public Optional<String> messageJson() {
        return messageJson;
    }

    public void messageJson(Optional<String> messageJson) {
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
    }

    /** Whether this is a criterion; a done advancement cannot be refused. */
    public boolean cancellable() {
        return cancellable;
    }

    public boolean cancelled() {
        return cancelled;
    }

    /** Changes nothing when the event is not {@link #cancellable()}. */
    public void cancelled(boolean cancelled) {
        if (cancellable) {
            this.cancelled = cancelled;
        }
    }
}
