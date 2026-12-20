// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The most specific level of the Bukkit {@code Mob} chain an entity's game class reaches (ADR-025
 * decision 3). The Bukkit hierarchy is a chain ({@code Monster} and {@code Animals} extend {@code
 * Creature}, which extends {@code Mob}), so one value names the deepest level and the binding adds
 * every interface above it. Players are not categorised.
 */
public enum EntityCategory {
    /** An {@code Animals} (the game's {@code Animal}). */
    ANIMAL,
    /** A {@code Monster} (the game's {@code Monster} class, never the {@code Enemy} marker). */
    MONSTER,
    /** A {@code Creature} that is neither of the above (the game's {@code PathfinderMob}). */
    CREATURE,
    /** A {@code Mob} that is not a {@code Creature}. */
    MOB,
    /** A {@code Projectile}. */
    PROJECTILE,
    /** Anything else. */
    OTHER
}
