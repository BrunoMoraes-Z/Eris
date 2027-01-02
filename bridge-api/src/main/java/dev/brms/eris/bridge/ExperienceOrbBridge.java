// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What an experience orb has beyond an entity (Bukkit {@code ExperienceOrb}, ADR-071 "Mob data"), a
 * mod's subclass included. Like {@link RaiderBridge} it stands for the entity. A read also answers
 * for an orb that is removed while its game object exists (the merged or picked up orb of an
 * event); after that it is 0. A write to an orb that is gone does nothing.
 *
 * <p>An orb gives {@code value} points {@code count} times, one for each pickup.
 */
public interface ExperienceOrbBridge {

    /** The points of one pickup (racy snapshot). */
    @AnyThread
    int value();

    /**
     * Sets {@link #value()}; less than 0 is taken as 0. A value above 32767 must survive a save,
     * which the game's own format would turn negative; the client only draws the orb by it.
     */
    @MainThread
    void setValue(int points);

    /** How many pickups the orb has left (racy snapshot). */
    @AnyThread
    int count();

    /**
     * Sets {@link #count()}; less than 1 is taken as 1. The game counts down and removes the orb at
     * exactly 0, so an orb below 1, which Paper accepts, would give its points for ever.
     */
    @MainThread
    void setCount(int count);
}
