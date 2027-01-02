// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

/**
 * The interface chain an entity wrapper offers (ADR-025 decision 3). {@link ErisObjects} decides
 * the shape of an entity and passes it to the CraftBukkit facade, so a facade class keeps the same
 * Bukkit interfaces ({@code Animals}, {@code Monster}, {@code Projectile}) as the plain Eris object
 * of the same entity.
 */
public enum EntityShape {
    PLAIN,
    LIVING,
    MOB,
    CREATURE,
    MONSTER,
    /** A Creature that is Ageable but not an animal (a villager, a wandering trader). */
    AGEABLE_CREATURE,
    /** A Monster that is Ageable (the zombies, the piglins, the zoglin). */
    AGEABLE_MONSTER,
    /** A Monster that is a raider of the game's kind (ADR-070 track R). */
    RAIDER,
    ANIMALS,
    TAMEABLE,
    /** A horse or a relative of it, a mod's known by its game class (ADR-057 section 7). */
    ABSTRACT_HORSE,
    PROJECTILE,
    /** A minecart, a mod's known by its game class (ADR-057 section 7). Never living. */
    MINECART,
    /** A boat without a chest, a mod's included (ADR-062). Never living, like the two below. */
    BOAT,
    CHEST_BOAT,
    /** A mod's vehicle that is neither a boat nor a cart. */
    VEHICLE
}
