// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What a zombie has beyond a monster (Bukkit {@code Zombie},
 * ADR-072 Amendment A), a mod's subclass included. Like {@link RaiderBridge} it stands for the
 * entity. A read answers from the game object, also when the entity is dead or removed, and never
 * with a made-up value; a write to one that is gone does nothing.
 * It covers husks, drowned, zombie villagers and zombified piglins. Baby and adult are {@link
 * LivingEntityBridge#age()}, raised arms are {@link MobBridge#isAggressive()}.
 */
public interface ZombieBridge {

    /** The ticks until it drowns into its other form; -1 when it does not turn (racy snapshot). */
    @AnyThread
    int drowningTicks();

    /**
     * Starts the turning with this many ticks left; less than 0 ends it. The game turns it through
     * its own code, which mods and plugins may refuse.
     */
    @MainThread
    void setDrowningTicks(int ticks);

    /** Whether it breaks doors (racy snapshot). */
    @AnyThread
    boolean breaksDoors();

    /** Sets {@link #breaksDoors()} through the game; a kind that cannot stays as it is. */
    @MainThread
    void setBreaksDoors(boolean breaks);

    /** Whether its kind can break doors at all; the game asks the mob. */
    @MainThread
    boolean canBreakDoors();

    /** Whether the sun burns it; the game asks the mob, and a plugin may have forbidden it. */
    @MainThread
    boolean burnsInDay();

    /**
     * {@code false} keeps the sun from burning it; {@code true} only withdraws that, so a husk does
     * not burn. Saved under Paper's key, only when {@code false}, and it acts only while plugins
     * run.
     */
    @MainThread
    void setBurnsInDay(boolean burns);
}
