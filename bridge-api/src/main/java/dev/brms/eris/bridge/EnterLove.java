// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** An animal is about to enter love mode. Main thread; a handler must not retain the instance. */
public final class EnterLove {

    private final LivingEntityBridge animal;
    private final Optional<PlayerBridge> player;
    private int ticks;
    private boolean cancelled;

    public EnterLove(LivingEntityBridge animal, Optional<PlayerBridge> player, int ticks) {
        this.animal = Objects.requireNonNull(animal, "animal");
        this.player = Objects.requireNonNull(player, "player");
        this.ticks = ticks;
    }

    public LivingEntityBridge animal() {
        return animal;
    }

    public Optional<PlayerBridge> player() {
        return player;
    }

    public int ticks() {
        return ticks;
    }

    /** Setting the current value changes nothing. Kept at 0 or more. */
    public void ticks(int ticks) {
        if (ticks != this.ticks) {
            this.ticks = Math.max(0, ticks);
        }
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
