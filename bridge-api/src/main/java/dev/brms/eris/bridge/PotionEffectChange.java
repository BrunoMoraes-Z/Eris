// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A potion effect of a living entity is about to change. Main thread; a handler must not retain the
 * instance.
 */
public final class PotionEffectChange {

    /** Why. */
    public enum Cause {
        AREA_EFFECT_CLOUD,
        ARROW,
        ATTACK,
        AXOLOTL,
        BEACON,
        COMMAND,
        CONDUIT,
        CONVERSION,
        DEATH,
        DOLPHIN,
        EXPIRATION,
        FOOD,
        ILLUSION,
        MILK,
        PATROL_CAPTAIN,
        PLUGIN,
        POTION_DRINK,
        POTION_SPLASH,
        SPIDER_SPAWN,
        TOTEM,
        TURTLE_HELMET,
        UNKNOWN,
        VILLAGER_TRADE,
        WARDEN,
        WITHER_ROSE
    }

    /** What happens. */
    public enum Action {
        ADDED,
        CHANGED,
        CLEARED,
        REMOVED
    }

    private final LivingEntityBridge entity;
    private final Optional<EffectInfo> previous;
    private final Optional<EffectInfo> next;
    private final Cause cause;
    private final Action action;
    private boolean override;
    private boolean cancelled;

    public PotionEffectChange(
            LivingEntityBridge entity,
            Optional<EffectInfo> previous,
            Optional<EffectInfo> next,
            Cause cause,
            Action action,
            boolean override) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.previous = Objects.requireNonNull(previous, "previous");
        this.next = Objects.requireNonNull(next, "next");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.action = Objects.requireNonNull(action, "action");
        this.override = override;
    }

    public LivingEntityBridge entity() {
        return entity;
    }

    public Optional<EffectInfo> previous() {
        return previous;
    }

    public Optional<EffectInfo> next() {
        return next;
    }

    public Cause cause() {
        return cause;
    }

    public Action action() {
        return action;
    }

    /** Whether a change replaces a stronger effect. */
    public boolean override() {
        return override;
    }

    public void override(boolean override) {
        this.override = override;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
