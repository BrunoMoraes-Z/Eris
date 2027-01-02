// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What an enderman has beyond a monster (Bukkit {@code Enderman}, ADR-072 Amendment A), a mod's
 * subclass included. Like {@link RaiderBridge} it stands for the entity. A read answers from the
 * game object, also when the entity is dead or removed, and never with a made-up value; a write to
 * one that is gone does nothing.
 */
public interface EndermanBridge {

    /** The block it carries, in the form of {@link WorldBridge#blockState} (racy snapshot). */
    @AnyThread
    Optional<String> carriedBlock();

    /**
     * Sets {@link #carriedBlock()}; empty takes it away. An enderman that carries one does not
     * despawn, as in the game.
     *
     * @throws IllegalArgumentException when the state is unknown
     */
    @MainThread
    void setCarriedBlock(Optional<String> state);

    /** Whether its mouth is open (racy snapshot). */
    @AnyThread
    boolean screaming();

    @MainThread
    void setScreaming(boolean screaming);

    /** Whether a player looked at it (racy snapshot). */
    @AnyThread
    boolean staredAt();

    @MainThread
    void setStaredAt(boolean staredAt);

    /**
     * Lets it teleport to a place the game picks, which mods and plugins may refuse.
     *
     * @return whether it did
     */
    @MainThread
    boolean teleportRandomly();

    /** As {@link #teleportRandomly()}, towards an entity. */
    @MainThread
    boolean teleportTowards(EntityBridge entity);
}
