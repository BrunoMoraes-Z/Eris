// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The rain or thunder of a world is about to change (ADR-050), fired on the main thread before the
 * value is written; a cancel keeps the old value. Only a real change is reported, and never for a
 * world whose level data is derived from another world's (its weather cannot change). Bukkit:
 * {@code WeatherChangeEvent} for {@link Kind#RAIN} and {@code ThunderChangeEvent} for {@link
 * Kind#THUNDER}. Every source that writes through the game's weather methods is decided here, so
 * there is no mod veto to describe.
 */
public final class WeatherChange {

    /** Which half of the weather changes. */
    public enum Kind {
        RAIN,
        THUNDER
    }

    /** Bukkit's {@code WeatherChangeEvent.Cause} and {@code ThunderChangeEvent.Cause} names. */
    public enum Cause {
        /** {@code /weather}, and a mod that calls the same game method. */
        COMMAND,
        /** The weather cycle. */
        NATURAL,
        /** Everybody slept. */
        SLEEP,
        /** A plugin, through {@code World#setStorm} or {@code setThundering}. */
        PLUGIN,
        UNKNOWN
    }

    private final String worldKey;
    private final Kind kind;
    private final boolean state;
    private final Cause cause;
    private boolean cancelled;

    public WeatherChange(String worldKey, Kind kind, boolean state, Cause cause) {
        this.worldKey = worldKey;
        this.kind = kind;
        this.state = state;
        this.cause = cause;
    }

    /** The dimension key of the world. */
    public String worldKey() {
        return worldKey;
    }

    public Kind kind() {
        return kind;
    }

    /** The new state: {@code true} when it starts to rain or thunder. */
    public boolean state() {
        return state;
    }

    public Cause cause() {
        return cause;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
