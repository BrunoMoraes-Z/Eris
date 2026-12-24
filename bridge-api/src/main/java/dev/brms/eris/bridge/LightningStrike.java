// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * A lightning bolt is about to be added to a world (ADR-050), fired on the main thread; a cancel
 * keeps it out. Every source, mods included. A bolt never fires {@link EntitySpawn}. NeoForge:
 * {@code EntityJoinLevelEvent}. Bukkit: {@code LightningStrikeEvent}.
 */
public final class LightningStrike implements Vetoable {

    /** Bukkit's {@code LightningStrikeEvent.Cause} names. */
    public enum Cause {
        COMMAND,
        /** A plugin. */
        CUSTOM,
        /** Not reported yet: a spawner's bolt is {@link #UNKNOWN}. */
        SPAWNER,
        /** A channeling trident. */
        TRIDENT,
        /** A skeleton horse trap. */
        TRAP,
        /** A thunderstorm. */
        WEATHER,
        /** An enchantment effect other than a trident's. */
        ENCHANTMENT,
        /** A source Eris does not know, a mod's own bolt included. */
        UNKNOWN
    }

    private final EntityBridge bolt;
    private final Cause cause;
    private final boolean vetoed;
    private boolean cancelled;

    /** A vetoed payload (a mod cancelled first, ADR-028) starts cancelled. */
    public LightningStrike(EntityBridge bolt, Cause cause, boolean vetoed) {
        this.bolt = bolt;
        this.cause = cause;
        this.vetoed = vetoed;
        this.cancelled = vetoed;
    }

    public EntityBridge bolt() {
        return bolt;
    }

    public Cause cause() {
        return cause;
    }

    @Override
    public boolean vetoed() {
        return vetoed;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
