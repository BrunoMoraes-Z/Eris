// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Whether an entity's game class makes it a horse, a minecart (ADR-057 section 7), a boat or
 * another vehicle (ADR-062). A mod's entity type has no name to tell this by, so the class of a
 * living instance does.
 */
public enum EntityKind {
    /** An {@code AbstractHorse} that is neither an {@code AbstractChestedHorse} nor a camel. */
    HORSE,
    /** Any other {@code AbstractHorse}: donkey, mule, llama, camel and their subclasses. */
    HORSE_RELATIVE,
    /** An {@code AbstractMinecart}. */
    MINECART,
    /** A {@code Boat} that is not a {@code ChestBoat}. */
    BOAT,
    /** A {@code ChestBoat}. */
    CHEST_BOAT,
    /** Any other {@code VehicleEntity}; only mods have one, a flying carpet for example. */
    VEHICLE,
    /** Anything else. */
    OTHER
}
