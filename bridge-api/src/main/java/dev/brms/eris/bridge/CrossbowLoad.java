// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** An entity is about to load a crossbow. Main thread; a handler must not retain the instance. */
public final class CrossbowLoad {

    private final LivingEntityBridge entity;
    private final ItemSnapshot crossbow;
    private final boolean offHand;
    private boolean consume;
    private boolean cancelled;

    public CrossbowLoad(
            LivingEntityBridge entity, ItemSnapshot crossbow, boolean offHand, boolean consume) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.crossbow = Objects.requireNonNull(crossbow, "crossbow");
        this.offHand = offHand;
        this.consume = consume;
    }

    public LivingEntityBridge entity() {
        return entity;
    }

    public ItemSnapshot crossbow() {
        return crossbow;
    }

    public boolean offHand() {
        return offHand;
    }

    /** Whether the arrow is used up. */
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
