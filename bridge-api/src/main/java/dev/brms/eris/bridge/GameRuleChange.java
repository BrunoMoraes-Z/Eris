// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** A game rule is about to change (ADR-070). */
public final class GameRuleChange {

    private final WorldBridge world;
    private final Optional<CommandSenderBridge> sender;
    private final String rule;
    private String value;
    private boolean cancelled;

    public GameRuleChange(
            WorldBridge world, Optional<CommandSenderBridge> sender, String rule, String value) {
        this.world = Objects.requireNonNull(world, "world");
        this.sender = Objects.requireNonNull(sender, "sender");
        this.rule = Objects.requireNonNull(rule, "rule");
        this.value = Objects.requireNonNull(value, "value");
    }

    public WorldBridge world() {
        return world;
    }

    public Optional<CommandSenderBridge> sender() {
        return sender;
    }

    public String rule() {
        return rule;
    }

    /** A value that does not parse changes nothing. */
    public String value() {
        return value;
    }

    public void value(String value) {
        this.value = Objects.requireNonNull(value, "value");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
