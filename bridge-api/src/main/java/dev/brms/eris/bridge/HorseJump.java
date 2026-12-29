// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A ridden horse is about to jump. Main thread; a handler must not retain the instance. */
public final class HorseJump {

    private final EntityBridge horse;
    private float power;
    private boolean cancelled;

    public HorseJump(EntityBridge horse, float power) {
        this.horse = Objects.requireNonNull(horse, "horse");
        this.power = power;
    }

    public EntityBridge horse() {
        return horse;
    }

    public float power() {
        return power;
    }

    /** Setting the current value changes nothing. Kept within 0 and 1. */
    public void power(float power) {
        if (power != this.power) {
            this.power = Math.min(1f, Math.max(0f, power));
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
