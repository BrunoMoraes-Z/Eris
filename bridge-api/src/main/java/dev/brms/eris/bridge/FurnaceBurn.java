// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A furnace is about to burn a fuel (ADR-070). A cancel, or 0 ticks, consumes nothing. */
public final class FurnaceBurn {

    private final BlockRef block;
    private final LiveStack fuel;
    private int ticks;
    private boolean burning;
    private boolean consume;
    private boolean cancelled;

    public FurnaceBurn(
            BlockRef block, LiveStack fuel, int ticks, boolean burning, boolean consume) {
        this.block = Objects.requireNonNull(block, "block");
        this.fuel = Objects.requireNonNull(fuel, "fuel");
        this.ticks = ticks;
        this.burning = burning;
        this.consume = consume;
    }

    public BlockRef block() {
        return block;
    }

    public LiveStack fuel() {
        return fuel;
    }

    /** The burn time, never below 0. */
    public int ticks() {
        return ticks;
    }

    /** Setting the current value changes nothing; any other is kept in range. */
    public void ticks(int ticks) {
        if (ticks != this.ticks) {
            this.ticks = Math.max(0, ticks);
        }
    }

    /** Whether the furnace lights. */
    public boolean burning() {
        return burning;
    }

    public void burning(boolean burning) {
        this.burning = burning;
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
