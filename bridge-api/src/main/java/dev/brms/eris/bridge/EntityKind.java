// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * Whether an entity's game class makes it a horse or a minecart (ADR-057 section 7). A mod's entity
 * type has no name to tell this by, so the class of a living instance does.
 */
public enum EntityKind {
    /** An {@code AbstractHorse} that is neither an {@code AbstractChestedHorse} nor a camel. */
    HORSE,
    /** Any other {@code AbstractHorse}: donkey, mule, llama, camel and their subclasses. */
    HORSE_RELATIVE,
    /** An {@code AbstractMinecart}. */
    MINECART,
    /** Anything else. */
    OTHER
}
