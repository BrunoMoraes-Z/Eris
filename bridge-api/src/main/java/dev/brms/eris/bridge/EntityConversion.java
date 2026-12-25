// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A mob is about to become another one (ADR-050). Bukkit: {@code EntityTransformEvent}. For {@link
 * Reason#LIGHTNING} the bolt is present, and Bukkit fires {@code PigZapEvent} alone when the
 * replacement is a zombified piglin, else {@code EntityZapEvent} then {@code EntityTransformEvent}.
 * A cancel keeps the original, with its equipment. The replacement is not in the world yet.
 */
public final class EntityConversion {

    /** Bukkit's {@code EntityTransformEvent.TransformReason} names. */
    public enum Reason {
        CURED,
        FROZEN,
        INFECTION,
        DROWNED,
        LIGHTNING,
        PIGLIN_ZOMBIFIED,
        UNKNOWN
    }

    private final EntityBridge original;
    private final EntityBridge replacement;
    private final Reason reason;
    private final Optional<EntityBridge> bolt;
    private boolean cancelled;

    public EntityConversion(
            EntityBridge original,
            EntityBridge replacement,
            Reason reason,
            Optional<EntityBridge> bolt) {
        this.original = Objects.requireNonNull(original, "original");
        this.replacement = Objects.requireNonNull(replacement, "replacement");
        this.reason = Objects.requireNonNull(reason, "reason");
        this.bolt = Objects.requireNonNull(bolt, "bolt");
    }

    public EntityBridge original() {
        return original;
    }

    public EntityBridge replacement() {
        return replacement;
    }

    public Reason reason() {
        return reason;
    }

    public Optional<EntityBridge> bolt() {
        return bolt;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
