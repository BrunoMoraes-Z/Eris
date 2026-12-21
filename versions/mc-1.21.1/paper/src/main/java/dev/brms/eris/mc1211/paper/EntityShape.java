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
    ANIMALS,
    TAMEABLE,
    PROJECTILE
}
