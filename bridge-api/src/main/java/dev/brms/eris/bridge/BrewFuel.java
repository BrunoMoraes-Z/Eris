// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A brewing stand is about to take a fuel (ADR-070). */
public final class BrewFuel {

    private final BlockRef block;
    private final LiveStack fuel;
    private int power;
    private boolean consume;
    private boolean cancelled;

    public BrewFuel(BlockRef block, LiveStack fuel, int power, boolean consume) {
        this.block = Objects.requireNonNull(block, "block");
        this.fuel = Objects.requireNonNull(fuel, "fuel");
        this.power = power;
        this.consume = consume;
    }

    public BlockRef block() {
        return block;
    }

    public LiveStack fuel() {
        return fuel;
    }

    /** 0 to 127, as the game saves it in a byte. 0 consumes nothing. */
    public int power() {
        return power;
    }

    /** Setting the current value changes nothing; any other is kept in range. */
    public void power(int power) {
        if (power != this.power) {
            this.power = Math.max(0, Math.min(127, power));
        }
    }

    /** Whether the fuel is used up. */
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
